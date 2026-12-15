import { env } from 'cloudflare:workers';
import { readDevicePolicy, visibleStatus, type LinkedDevice } from './device-model';
import { database } from './database';
export type DeviceRow = { id: string; owner_id: string; child_id: string; device_id: string | null; device_label: string; token_hash: string | null; pair_hash: string | null; pair_expires_at: number; created_at: number; last_seen_at: number | null; last_report_at: number | null; applied_revision: number; policy_revision: number; policy: string; status: string; apps: string; revoked_at: number | null };
export const deviceReply = (body: unknown, status = 200) => Response.json(body, { status, headers: { 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' } });
export async function digest(value: string) { return Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(value))), b => b.toString(16).padStart(2, '0')).join(''); }
export function connectionConfig() {
  const settings = env as unknown as { BOUSSOLE_DEVICE_URL?: string; BOUSSOLE_GATEWAY_KEY?: string; BOUSSOLE_DEVICE_ENABLED?: string };
  return { url: settings.BOUSSOLE_DEVICE_URL ?? '', enabled: settings.BOUSSOLE_DEVICE_ENABLED === 'true' && !!settings.BOUSSOLE_DEVICE_URL, key: settings.BOUSSOLE_GATEWAY_KEY ?? '' };
}
export async function validGateway(request: Request) {
  const config = connectionConfig(), supplied = request.headers.get('x-boussole-gateway-key') ?? '';
  return config.enabled && config.key.length >= 32 && supplied.length <= 200 && await digest(supplied) === await digest(config.key);
}
export async function boundedBody(request: Request, max: number) {
  if (Number(request.headers.get('content-length')) > max) throw new RangeError('Too large');
  const reader = request.body?.getReader(); if (!reader) throw new Error('Empty body');
  const chunks: Uint8Array[] = []; let length = 0;
  try { while (true) { const { done, value } = await reader.read(); if (done) break; length += value.byteLength; if (length > max) { await reader.cancel(); throw new RangeError('Too large'); } chunks.push(value); } } finally { reader.releaseLock(); }
  const bytes = new Uint8Array(length); let offset = 0; for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.length; }
  return JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(bytes));
}
export async function rateLimit(key: string, limit: number, interval = 600000) {
  const db = database(), now = Date.now(), start = Math.floor(now / interval) * interval;
  const result = await db.prepare('INSERT INTO device_rate_limits (key, window_start, hits) VALUES (?, ?, 1) ON CONFLICT(key) DO UPDATE SET window_start = excluded.window_start, hits = CASE WHEN device_rate_limits.window_start = excluded.window_start THEN device_rate_limits.hits + 1 ELSE 1 END RETURNING hits').bind(key, start).first<{ hits: number }>();
  await db.prepare('DELETE FROM device_rate_limits WHERE window_start < ?').bind(now - 86400000).run();
  return (result?.hits ?? limit + 1) <= limit;
}
export function publicDevice(row: DeviceRow): LinkedDevice {
  const policy = readDevicePolicy(JSON.parse(row.policy));
  return { id: row.id, childId: row.child_id, deviceId: row.device_id, deviceLabel: row.device_label, createdAt: row.created_at, lastSeenAt: row.last_seen_at, lastReportAt: row.last_report_at, appliedRevision: row.applied_revision, policyRevision: row.policy_revision, policy, status: visibleStatus(policy, JSON.parse(row.status)), apps: JSON.parse(row.apps), paired: !!row.token_hash, revoked: row.revoked_at !== null, pairExpiresAt: row.token_hash ? null : row.pair_expires_at };
}
