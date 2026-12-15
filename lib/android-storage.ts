import { env } from 'cloudflare:workers';
import type { AndroidSummary } from './android-report';

export type AndroidIndex = AndroidSummary & { objectKey: string };
export function reportBucket(): R2Bucket {
  const bucket = (env as unknown as { BUCKET?: R2Bucket }).BUCKET;
  if (!bucket) throw new Error('Android report storage unavailable');
  return bucket;
}
export function isAndroidIndex(value: unknown): value is AndroidIndex {
  if (!value || typeof value !== 'object') return false;
  const row = value as Partial<AndroidIndex>;
  return row.format === 'boussole-android-index-v1' && typeof row.objectKey === 'string' && /^android-reports\/[0-9a-f-]{36}\.json$/.test(row.objectKey);
}
export function publicAndroidSummary(index: AndroidIndex): AndroidSummary {
  return { format: index.format, id: index.id, childId: index.childId, deviceId: index.deviceId, deviceLabel: index.deviceLabel, generatedAt: index.generatedAt, callCount: index.callCount, smsCount: index.smsCount };
}
export async function cleanRetiredAndroidObjects(db: D1Database, ownerId: string, childId?: string) {
  const condition = childId === undefined ? '' : ' AND child_id = ?';
  const values: (string | number)[] = childId === undefined ? [ownerId] : [ownerId, childId];
  values.push(Date.now() - 86400000);
  const rows = await db.prepare('SELECT object_key FROM android_cleanup WHERE owner_id = ?' + condition + ' AND (retired = 1 OR created_at < ?) LIMIT 100').bind(...values).all<{ object_key: string }>();
  for (const row of rows.results) {
    await reportBucket().delete(row.object_key);
    await db.prepare('DELETE FROM android_cleanup WHERE object_key = ? AND owner_id = ?').bind(row.object_key, ownerId).run();
  }
}
// Retire the current pointers and preserve every object key in one transaction.
export async function removeAndroidObjects(db: D1Database, ownerId: string, childId: string, childRevision?: number) {
  const guard = childRevision === undefined ? '' : ' AND EXISTS (SELECT 1 FROM children WHERE id = ? AND owner_id = ? AND revision = ?)';
  const args: (string | number)[] = [Date.now(), ownerId, childId];
  if (childRevision !== undefined) args.push(childId, ownerId, childRevision);
  const queue = db.prepare("INSERT OR IGNORE INTO android_cleanup (object_key, owner_id, child_id, created_at, retired) SELECT json_extract(data, '$.objectKey'), owner_id, child_id, ?, 1 FROM reports WHERE owner_id = ? AND child_id = ? AND json_extract(data, '$.format') = 'boussole-android-index-v1'" + guard).bind(...args);
  const remove = childRevision === undefined
    ? db.prepare('DELETE FROM reports WHERE owner_id = ? AND child_id = ?').bind(ownerId, childId)
    : db.prepare('DELETE FROM children WHERE id = ? AND owner_id = ? AND revision = ?').bind(childId, ownerId, childRevision);
  const result = await db.batch([queue, remove]);
  await cleanRetiredAndroidObjects(db, ownerId, childId);
  return childRevision === undefined || !!result[1].meta.changes;
}
// Supprime une association du parent (appareil associé ou code en attente) et, dans la même transaction,
// l'activité reçue automatiquement de cet appareil. Un envoi en cours échoue ensuite : il exige une association active.
export async function removeLinkedDevice(db: D1Database, ownerId: string, device: { id: string; child_id: string; device_id: string | null }) {
  const statements: D1PreparedStatement[] = [];
  if (device.device_id) {
    const reportDevice = 'android:' + device.device_id;
    statements.push(db.prepare("INSERT OR IGNORE INTO android_cleanup (object_key, owner_id, child_id, created_at, retired) SELECT json_extract(data, '$.objectKey'), owner_id, child_id, ?, 1 FROM reports WHERE owner_id = ? AND child_id = ? AND device_id = ? AND json_extract(data, '$.format') = 'boussole-android-index-v1'").bind(Date.now(), ownerId, device.child_id, reportDevice));
    statements.push(db.prepare('DELETE FROM reports WHERE owner_id = ? AND child_id = ? AND device_id = ?').bind(ownerId, device.child_id, reportDevice));
  }
  statements.push(db.prepare('DELETE FROM linked_devices WHERE id = ? AND owner_id = ?').bind(device.id, ownerId));
  await db.batch(statements);
  // Les fichiers restent notés dans android_cleanup si le stockage ne répond pas : ils seront effacés au prochain nettoyage.
  if (device.device_id) { try { await cleanRetiredAndroidObjects(db, ownerId, device.child_id); } catch { console.error('Android object cleanup deferred'); } }
}
