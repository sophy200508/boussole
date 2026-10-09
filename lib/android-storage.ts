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
// Keep the references until object removal succeeds, so a failed deletion can be retried.
export async function removeAndroidObjects(db: D1Database, ownerId: string, childId: string) {
  const rows = await db.prepare('SELECT data FROM reports WHERE owner_id = ? AND child_id = ?').bind(ownerId, childId).all<{ data: string }>();
  const keys = rows.results.map(row => JSON.parse(row.data) as unknown).filter(isAndroidIndex).map(row => row.objectKey);
  if (keys.length) await reportBucket().delete(keys);
}
