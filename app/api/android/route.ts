import { getChatGPTUser } from '@/app/chatgpt-auth';
import { database } from '@/lib/database';
import { androidReportSchema, MAX_ANDROID_BYTES, parseAndroidJSON } from '@/lib/android-report';
import { isAndroidIndex, publicAndroidSummary, reportBucket, type AndroidIndex } from '@/lib/android-storage';
import { z } from 'zod';

export const dynamic = 'force-dynamic';
const reply = (body: unknown, status = 200) => Response.json(body, { status, headers: { 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' } });
const uuid = z.string().uuid();
export async function GET(request: Request) {
  const user = await getChatGPTUser();
  if (!user) return reply({ error: 'Reconnectez-vous pour ouvrir vos rapports.' }, 401);
  const params = new URL(request.url).searchParams;
  try {
    const db = database();
    const id = params.get('report');
    if (id) {
      if (!/^android:[0-9a-f]{64}$/.test(id)) return reply({ error: 'Rapport introuvable.' }, 404);
      const row = await db.prepare('SELECT data FROM reports WHERE id = ? AND owner_id = ?').bind(id, user.userId).first<{ data: string }>();
      const index: unknown = row ? JSON.parse(row.data) : null;
      if (!isAndroidIndex(index)) return reply({ error: 'Rapport introuvable.' }, 404);
      const object = await reportBucket().get(index.objectKey);
      if (!object) return reply({ error: 'Ce rapport a été supprimé. Actualisez la liste.' }, 404);
      if (object.size > MAX_ANDROID_BYTES) throw new Error('Invalid stored size');
      return reply({ report: parseAndroidJSON(await object.text()) });
    }
    const childId = params.get('childId');
    if (!uuid.safeParse(childId).success) return reply({ error: 'Choisissez un enfant.' }, 400);
    const owned = await db.prepare('SELECT id FROM children WHERE id = ? AND owner_id = ?').bind(childId, user.userId).first();
    if (!owned) return reply({ error: 'Profil introuvable.' }, 404);
    const rows = await db.prepare('SELECT data FROM reports WHERE child_id = ? AND owner_id = ? ORDER BY generated_at DESC LIMIT 100').bind(childId, user.userId).all<{ data: string }>();
    return reply({ reports: rows.results.map(row => JSON.parse(row.data) as unknown).filter(isAndroidIndex).map(publicAndroidSummary) });
  } catch { console.error('Android report read failed'); return reply({ error: 'Impossible de charger ces rapports. Réessayez.' }, 503); }
}

async function readBounded(request: Request) {
  const max = MAX_ANDROID_BYTES + 1024;
  if (Number(request.headers.get('content-length')) > max) throw new RangeError();
  const reader = request.body?.getReader();
  if (!reader) throw new Error();
  const chunks: Uint8Array[] = []; let size = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      size += value.length;
      if (size > max) { await reader.cancel(); throw new RangeError(); }
      chunks.push(value);
    }
  } finally { reader.releaseLock(); }
  const bytes = new Uint8Array(size); let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.length; }
  return new TextDecoder('utf-8', { fatal: true }).decode(bytes);
}
export async function POST(request: Request) {
  const user = await getChatGPTUser();
  if (!user) return reply({ error: 'Reconnectez-vous avant d’enregistrer.' }, 401);
  const origin = request.headers.get('origin');
  if (request.headers.get('sec-fetch-site') === 'cross-site' || (origin && origin !== new URL(request.url).origin)) return reply({ error: 'Requête non autorisée.' }, 403);
  if (!request.headers.get('content-type')?.includes('application/json')) return reply({ error: 'Format JSON requis.' }, 415);
  let input;
  try {
    input = z.object({ childId: uuid, report: androidReportSchema }).strict().parse(JSON.parse(await readBounded(request)));
  } catch (error) { return reply({ error: error instanceof RangeError ? 'Fichier trop volumineux (4 Mo maximum).' : 'Le rapport Android est invalide ou incomplet.' }, error instanceof RangeError ? 413 : 400); }
  if (input.report.generatedAt > Date.now() + 86400000) return reply({ error: 'La date du rapport est dans le futur. Vérifiez l’heure du Samsung.' }, 400);
  try {
    const db = database();
    const owned = await db.prepare('SELECT data FROM children WHERE id = ? AND owner_id = ?').bind(input.childId, user.userId).first<{ data: string }>();
    if (!owned) return reply({ error: 'Ce profil ne fait pas partie de votre famille.' }, 404);
    const hash = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(JSON.stringify([user.userId, input.childId, input.report.deviceId])));
    const id = 'android:' + Array.from(new Uint8Array(hash), byte => byte.toString(16).padStart(2, '0')).join('');
    const previous = await db.prepare('SELECT data, generated_at FROM reports WHERE id = ? AND owner_id = ?').bind(id, user.userId).first<{ data: string; generated_at: string }>();
    const generatedAt = new Date(input.report.generatedAt).toISOString();
    if (previous && previous.generated_at >= generatedAt) return reply({ duplicate: true });
    if (!previous) {
      const count = await db.prepare('SELECT COUNT(*) AS n FROM reports WHERE owner_id = ?').bind(user.userId).first<{ n: number }>();
      if ((count?.n ?? 0) >= 100) return reply({ error: 'La limite de 100 appareils est atteinte. Effacez les anciens rapports dans Réglages.' }, 400);
    }
    const associated = androidReportSchema.safeParse({ ...input.report, childId: input.childId, childName: (JSON.parse(owned.data) as { name: string }).name });
    if (!associated.success) return reply({ error: 'Le prénom de ce profil contient des caractères incompatibles avec le rapport. Corrigez-le dans Réglages, puis réessayez.' }, 400);
    const report = associated.data;
    const serialized = JSON.stringify(report);
    if (new TextEncoder().encode(serialized).byteLength > MAX_ANDROID_BYTES) return reply({ error: 'Rapport trop volumineux.' }, 413);
    const objectKey = 'android-reports/' + crypto.randomUUID() + '.json';
    const index: AndroidIndex = { format: 'boussole-android-index-v1', id, childId: input.childId, deviceId: report.deviceId, deviceLabel: report.deviceLabel, generatedAt, callCount: report.calls.length, smsCount: report.sms.length, objectKey };
    const bucket = reportBucket();
    await bucket.put(objectKey, serialized, { httpMetadata: { contentType: 'application/json' } });
    let changed = false;
    try {
      const result = await db.prepare('INSERT INTO reports (id, owner_id, child_id, device_id, generated_at, data) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT(id) DO UPDATE SET generated_at = excluded.generated_at, data = excluded.data WHERE reports.owner_id = excluded.owner_id AND reports.generated_at < excluded.generated_at').bind(id, user.userId, input.childId, 'android:' + report.deviceId, generatedAt, JSON.stringify(index)).run();
      changed = !!result.meta.changes;
    } catch (error) { await bucket.delete(objectKey); throw error; }
    if (!changed) { await bucket.delete(objectKey); return reply({ duplicate: true }); }
    if (previous) {
      const old: unknown = JSON.parse(previous.data);
      if (isAndroidIndex(old)) await bucket.delete(old.objectKey);
    }
    return reply({ report: publicAndroidSummary(index) });
  } catch { console.error('Android report import failed'); return reply({ error: 'L’enregistrement a échoué. Gardez le fichier et réessayez.' }, 503); }
}
