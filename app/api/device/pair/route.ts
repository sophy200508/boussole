import { database } from '@/lib/database';
import { boundedBody, deviceReply as reply, digest, rateLimit, validGateway, type DeviceRow } from '@/lib/device-server';
import { readDevicePolicy, toLegacyPolicy } from '@/lib/device-model';
import { z } from 'zod';
export const dynamic = 'force-dynamic';
const schema = z.object({ code: z.string().min(20).max(40), deviceId: z.string().uuid().regex(/^[0-9a-f-]+$/), deviceToken: z.string().regex(/^[A-Za-z0-9_-]{43}$/) }).strict();
export async function POST(request: Request) {
  if (!await validGateway(request)) return reply({ error: 'Service de connexion indisponible.' }, 503);
  try {
    const address = (request.headers.get('x-boussole-client-address') ?? 'unknown').slice(0, 128);
    if (!await rateLimit('pair:' + await digest(address), 20)) return reply({ error: 'Trop d’essais. Attendez dix minutes.' }, 429);
    const input = schema.parse(await boundedBody(request, 4096));
    const code = input.code.toUpperCase().replace(/[\s-]/g, '');
    if (!/^[A-HJ-NP-Z2-9]{20}$/.test(code)) return reply({ error: 'Code incorrect ou expiré.' }, 400);
    const db = database(), now = Date.now(), pairHash = await digest(code), tokenHash = await digest(input.deviceToken);
    const row = await db.prepare('SELECT * FROM linked_devices WHERE pair_hash = ? AND pair_expires_at > ? AND revoked_at IS NULL').bind(pairHash, now).first<DeviceRow>();
    if (!row) return reply({ error: 'Code incorrect ou expiré. Créez un nouveau code sur le compte parent.' }, 400);
    if (row.token_hash && (row.token_hash !== tokenHash || row.device_id !== input.deviceId)) return reply({ error: 'Ce code a déjà été utilisé.' }, 409);
    if (!row.token_hash) {
      const other = await db.prepare('SELECT id FROM linked_devices WHERE token_hash = ? AND id != ?').bind(tokenHash, row.id).first();
      if (other) return reply({ error: 'Une association précédente a déjà été créée. Réinitialisez la connexion incomplète sur le Samsung, puis utilisez ce nouveau code.' }, 409);
      const updated = await db.prepare('UPDATE linked_devices SET token_hash = ?, device_id = ?, last_seen_at = ? WHERE id = ? AND token_hash IS NULL AND revoked_at IS NULL AND pair_expires_at > ?').bind(tokenHash, input.deviceId, now, row.id, now).run();
      if (!updated.meta.changes) return reply({ error: 'Ce code a déjà été utilisé. Réessayez avec un nouveau code.' }, 409);
    }
    const child = await db.prepare('SELECT data FROM children WHERE id = ? AND owner_id = ?').bind(row.child_id, row.owner_id).first<{ data: string }>();
    if (!child) return reply({ error: 'Le profil a été supprimé.' }, 410);
    return reply({ childId: row.child_id, childName: (JSON.parse(child.data) as { name: string }).name, policy: toLegacyPolicy(readDevicePolicy(JSON.parse(row.policy))), serverTime: now });
  } catch (error) { if (error instanceof z.ZodError || error instanceof SyntaxError || error instanceof RangeError) return reply({ error: 'Les informations d’association sont invalides.' }, 400); console.error('Device pairing failed'); return reply({ error: 'Association momentanément indisponible. Réessayez.' }, 503); }
}
