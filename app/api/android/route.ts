import { getChatGPTUser } from '@/app/chatgpt-auth';
import { database } from '@/lib/database';
import { androidReportSchema, MAX_ANDROID_BYTES, parseAndroidJSON } from '@/lib/android-report';
import { isAndroidIndex, publicAndroidSummary, reportBucket } from '@/lib/android-storage';
import { z } from 'zod';
import { persistAndroidReport } from '@/lib/android-persist';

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
    const associated = androidReportSchema.safeParse({ ...input.report, childId: input.childId, childName: (JSON.parse(owned.data) as { name: string }).name });
    if (!associated.success) return reply({ error: 'Le prénom de ce profil contient des caractères incompatibles. Corrigez-le dans Réglages.' }, 400);
    return reply(await persistAndroidReport(db, user.userId, input.childId, associated.data.childName, associated.data));
  } catch { console.error('Android report import failed'); return reply({ error: 'L’enregistrement a échoué. Gardez le fichier et réessayez.' }, 503); }
}
