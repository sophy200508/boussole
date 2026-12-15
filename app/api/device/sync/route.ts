import { database } from '@/lib/database';
import { androidReportSchema, MAX_ANDROID_BYTES } from '@/lib/android-report';
import { persistAndroidReport } from '@/lib/android-persist';
import { deviceStatusSchema, installedAppsSchema, pendingTimeRequest, policyForApp, readDevicePolicy } from '@/lib/device-model';
import { alertParentLater } from '@/lib/push-server';
import { boundedBody, deviceReply as reply, digest, rateLimit, validGateway, type DeviceRow } from '@/lib/device-server';
import { z } from 'zod';
export const dynamic = 'force-dynamic';
const schema = z.object({ deviceId: z.string().uuid(), report: androidReportSchema, status: deviceStatusSchema, apps: installedAppsSchema.optional() }).strict();
export async function POST(request: Request) {
  if (!await validGateway(request)) return reply({ error: 'Service de connexion indisponible.' }, 503);
  const authorization = request.headers.get('authorization') ?? '';
  if (!/^Bearer [A-Za-z0-9_-]{43}$/.test(authorization)) return reply({ error: 'Appareil non associé.' }, 401);
  try {
    const address = (request.headers.get('x-boussole-client-address') ?? 'unknown').slice(0, 128);
    if (!await rateLimit('sync-address:' + await digest(address), 60, 60000)) return reply({ error: 'Attendez avant de réessayer.' }, 429);
    const db = database(), tokenHash = await digest(authorization.slice(7));
    const row = await db.prepare('SELECT * FROM linked_devices WHERE token_hash = ? AND revoked_at IS NULL').bind(tokenHash).first<DeviceRow>();
    if (!row) return reply({ error: 'Cette association a été retirée. Reconnectez cet appareil depuis le compte parent.' }, 401);
    if (!await rateLimit('device:' + row.id, 30, 60000)) return reply({ error: 'Attendez avant de réessayer.' }, 429);
    const input = schema.parse(await boundedBody(request, MAX_ANDROID_BYTES + 256 * 1024));
    if (input.deviceId !== row.device_id || input.report.deviceId !== row.device_id || input.report.childId !== row.child_id) return reply({ error: 'Les données ne correspondent pas à cet appareil.' }, 403);
    if (input.report.generatedAt > Date.now() + 86400000) return reply({ error: 'Vérifiez la date et l’heure du Samsung.' }, 400);
    const child = await db.prepare('SELECT data FROM children WHERE id = ? AND owner_id = ?').bind(row.child_id, row.owner_id).first<{ data: string }>();
    if (!child) return reply({ error: 'Le profil a été supprimé.' }, 401);
    const childName = (JSON.parse(child.data) as { name: string }).name;
    await persistAndroidReport(db, row.owner_id, row.child_id, childName, input.report, { id: row.id, tokenHash });
    const now = Date.now();
    await db.prepare('UPDATE linked_devices SET last_seen_at = ?, last_report_at = MAX(COALESCE(last_report_at, 0), ?), device_label = CASE WHEN ? >= COALESCE(last_report_at, 0) THEN ? ELSE device_label END, applied_revision = MAX(applied_revision, ?), status = CASE WHEN ? >= COALESCE(last_report_at, 0) AND ? >= applied_revision THEN ? ELSE status END, apps = CASE WHEN ? >= COALESCE(last_report_at, 0) THEN COALESCE(?, apps) ELSE apps END WHERE id = ? AND token_hash = ? AND revoked_at IS NULL').bind(now, input.report.generatedAt, input.report.generatedAt, input.report.deviceLabel, input.status.lastPolicyRevision, input.report.generatedAt, input.status.lastPolicyRevision, JSON.stringify(input.status), input.report.generatedAt, input.apps === undefined ? null : JSON.stringify(input.apps), row.id, tokenHash).run();
    const current = await db.prepare('SELECT policy FROM linked_devices WHERE id = ? AND token_hash = ? AND revoked_at IS NULL').bind(row.id, tokenHash).first<{ policy: string }>();
    if (!current) return reply({ error: 'Cette association a été retirée.' }, 401);
    // Chaque application refuse tout format inconnu : 0.2.x reçoit le sous-ensemble v1, 0.3 à 0.5 la v2 sans localisation, 0.6 et suivantes la v3.
    const policy = readDevicePolicy(JSON.parse(current.policy));
    // 0.8 : demande de temps en plus encore sans réponse → notification au parent (une seule par demande, en tâche de fond).
    const timeRequest = pendingTimeRequest({ status: input.status, policy }, now);
    if (timeRequest) alertParentLater(db, { ownerId: row.owner_id, childName, deviceLabel: input.report.deviceLabel, request: timeRequest }, request);
    return reply({ ok: true, policy: policyForApp(policy, input.status.appVersion), serverTime: now });
  } catch (error) { if (error instanceof z.ZodError || error instanceof SyntaxError || error instanceof RangeError) return reply({ error: 'Données de synchronisation invalides.' }, 400); console.error('Device sync failed'); return reply({ error: 'Synchronisation momentanément indisponible. Les données seront renvoyées.' }, 503); }
}
