import { androidReportSchema, MAX_ANDROID_BYTES, type AndroidReport } from './android-report';
import { cleanRetiredAndroidObjects, isAndroidIndex, publicAndroidSummary, reportBucket, type AndroidIndex } from './android-storage';
export async function persistAndroidReport(db: D1Database, ownerId: string, childId: string, childName: string, incoming: AndroidReport, association?: { id: string; tokenHash: string }) {
  const report = androidReportSchema.parse({ ...incoming, childId, childName });
  const hash = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(JSON.stringify([ownerId, childId, report.deviceId])));
  const id = 'android:' + Array.from(new Uint8Array(hash), b => b.toString(16).padStart(2, '0')).join('');
  await cleanRetiredAndroidObjects(db, ownerId, childId);
  const previous = await db.prepare('SELECT data, generated_at FROM reports WHERE id = ? AND owner_id = ?').bind(id, ownerId).first<{ data: string; generated_at: string }>();
  const generatedAt = new Date(report.generatedAt).toISOString();
  if (previous && previous.generated_at >= generatedAt) return { duplicate: true };
  if (!previous) {
    const count = await db.prepare('SELECT COUNT(*) AS n FROM reports WHERE owner_id = ?').bind(ownerId).first<{ n: number }>();
    if ((count?.n ?? 0) >= 100) throw new RangeError('Too many devices');
  }
  const serialized = JSON.stringify(report); if (new TextEncoder().encode(serialized).byteLength > MAX_ANDROID_BYTES) throw new RangeError('Report too large');
  const objectKey = 'android-reports/' + crypto.randomUUID() + '.json';
  const index: AndroidIndex = { format: 'boussole-android-index-v1', id, childId, deviceId: report.deviceId, deviceLabel: report.deviceLabel, generatedAt, callCount: report.calls.length, smsCount: report.sms.length, objectKey };
  const data = JSON.stringify(index), bucket = reportBucket();
  // This reference survives an interrupted upload and is removed atomically on publication.
  await db.prepare('INSERT INTO android_cleanup (object_key, owner_id, child_id, created_at, retired) VALUES (?, ?, ?, ?, 0)').bind(objectKey, ownerId, childId, Date.now()).run();
  try {
    await bucket.put(objectKey, serialized, { httpMetadata: { contentType: 'application/json' } });
    const guard = association ? ' AND EXISTS (SELECT 1 FROM linked_devices WHERE id = ? AND token_hash = ? AND owner_id = ? AND child_id = ? AND device_id = ? AND revoked_at IS NULL)' : '';
    const values: (string | number | null)[] = [id, ownerId, childId, 'android:' + report.deviceId, generatedAt, data, id, previous?.data ?? null];
    if (association) values.push(association.id, association.tokenHash, ownerId, childId, report.deviceId);
    // Compare the exact previous index so concurrent snapshots cannot orphan one another.
    const statements = [db.prepare('INSERT INTO reports (id, owner_id, child_id, device_id, generated_at, data) SELECT ?, ?, ?, ?, ?, ? WHERE (SELECT data FROM reports WHERE id = ?) IS ?' + guard + ' ON CONFLICT(id) DO UPDATE SET generated_at = excluded.generated_at, data = excluded.data WHERE reports.owner_id = excluded.owner_id AND reports.generated_at < excluded.generated_at').bind(...values)];
    const old: unknown = previous ? JSON.parse(previous.data) : null;
    if (isAndroidIndex(old)) statements.push(db.prepare('INSERT OR IGNORE INTO android_cleanup (object_key, owner_id, child_id, created_at, retired) SELECT ?, ?, ?, ?, 1 WHERE EXISTS (SELECT 1 FROM reports WHERE id = ? AND data = ?)').bind(old.objectKey, ownerId, childId, Date.now(), id, data));
    statements.push(db.prepare('DELETE FROM android_cleanup WHERE object_key = ? AND EXISTS (SELECT 1 FROM reports WHERE id = ? AND data = ?)').bind(objectKey, id, data));
    const result = await db.batch(statements);
    if (!result[0].meta.changes) {
      await db.prepare('UPDATE android_cleanup SET retired = 1 WHERE object_key = ?').bind(objectKey).run();
      await cleanRetiredAndroidObjects(db, ownerId, childId);
      const current = await db.prepare('SELECT generated_at FROM reports WHERE id = ? AND owner_id = ?').bind(id, ownerId).first<{ generated_at: string }>();
      if (current && current.generated_at >= generatedAt) return { duplicate: true };
      if (association && !await db.prepare('SELECT id FROM linked_devices WHERE id = ? AND token_hash = ? AND revoked_at IS NULL').bind(association.id, association.tokenHash).first()) return { revoked: true };
      throw new Error('Concurrent report update; retry');
    }
  } catch (error) {
    await db.prepare('UPDATE android_cleanup SET retired = 1 WHERE object_key = ?').bind(objectKey).run();
    try { await cleanRetiredAndroidObjects(db, ownerId, childId); } catch { /* The cleanup reference remains for retry. */ }
    throw error;
  }
  await cleanRetiredAndroidObjects(db, ownerId, childId);
  return { report: publicAndroidSummary(index) };
}
