import { getChatGPTUser } from '@/app/chatgpt-auth';
import { database } from '@/lib/database';
import { defaultDevicePolicy, devicePolicySchema, devicePolicyV1Schema, POLICY_V1, readDevicePolicy } from '@/lib/device-model';
import { boundedBody, connectionConfig, deviceReply as reply, digest, publicDevice, rateLimit, type DeviceRow } from '@/lib/device-server';
import { z } from 'zod';
export const dynamic = 'force-dynamic';
export async function GET(request: Request) {
  const user = await getChatGPTUser(); if (!user) return reply({ error: 'Reconnectez-vous à votre compte parent.' }, 401);
  const childId = new URL(request.url).searchParams.get('childId'); if (!z.string().uuid().safeParse(childId).success) return reply({ error: 'Choisissez un enfant.' }, 400);
  try {
    const rows = await database().prepare('SELECT * FROM linked_devices WHERE owner_id = ? AND child_id = ? ORDER BY created_at DESC').bind(user.userId, childId).all<DeviceRow>();
    const { url, enabled } = connectionConfig(); return reply({ devices: rows.results.map(publicDevice), connection: { url, enabled } });
  } catch { return reply({ error: 'La liste des appareils est indisponible. Réessayez.' }, 503); }
}
const mutation = z.discriminatedUnion('action', [
  z.object({ action: z.literal('pairCode'), childId: z.string().uuid() }).strict(),
  z.object({ action: z.literal('policy'), id: z.string().uuid(), expectedRevision: z.number().int().min(1).max(2147483646), policy: z.union([devicePolicySchema, devicePolicyV1Schema]) }).strict(),
  z.object({ action: z.literal('revoke'), id: z.string().uuid() }).strict(),
]);
export async function POST(request: Request) {
  const user = await getChatGPTUser(); if (!user) return reply({ error: 'Reconnectez-vous à votre compte parent.' }, 401);
  const origin = request.headers.get('origin'); if (request.headers.get('sec-fetch-site') === 'cross-site' || (origin && origin !== new URL(request.url).origin)) return reply({ error: 'Requête non autorisée.' }, 403);
  if (!request.headers.get('content-type')?.includes('application/json')) return reply({ error: 'Format JSON requis.' }, 415);
  let input; try { input = mutation.parse(await boundedBody(request, 48000)); } catch { return reply({ error: 'Les réglages transmis sont invalides.' }, 400); }
  try {
    const db = database();
    if (input.action === 'pairCode') {
      const { enabled, url } = connectionConfig(); if (!enabled) return reply({ error: 'Le service de connexion des Samsung n’est pas encore activé.' }, 503);
      const child = await db.prepare('SELECT data FROM children WHERE id = ? AND owner_id = ?').bind(input.childId, user.userId).first<{ data: string }>(); if (!child) return reply({ error: 'Profil introuvable.' }, 404);
      // Les limites horaires partent du fuseau du profil enfant ; le parent peut le changer appareil par appareil.
      let timezone: unknown; try { timezone = (JSON.parse(child.data) as { timezone?: unknown }).timezone; } catch { timezone = undefined; }
      if (!await rateLimit('parent:' + await digest(user.userId), 10)) return reply({ error: 'Trop de codes demandés. Réessayez dans dix minutes.' }, 429);
      const count = await db.prepare('SELECT COUNT(*) AS n FROM linked_devices WHERE owner_id = ? AND revoked_at IS NULL AND (token_hash IS NOT NULL OR pair_expires_at > ?)').bind(user.userId, Date.now()).first<{ n: number }>();
      if ((count?.n ?? 0) >= 20) return reply({ error: 'Vous pouvez associer jusqu’à 20 appareils. Retirez un ancien appareil.' }, 400);
      const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789', bytes = crypto.getRandomValues(new Uint8Array(20));
      const code = Array.from(bytes, n => alphabet[n % alphabet.length]).join('');
      const id = crypto.randomUUID(), now = Date.now(), expiresAt = now + 600000;
      await db.batch([
        db.prepare('DELETE FROM linked_devices WHERE owner_id = ? AND token_hash IS NULL AND pair_expires_at < ?').bind(user.userId, now),
        db.prepare('INSERT INTO linked_devices (id, owner_id, child_id, pair_hash, pair_expires_at, created_at, policy) VALUES (?, ?, ?, ?, ?, ?, ?)').bind(id, user.userId, input.childId, await digest(code), expiresAt, now, JSON.stringify(defaultDevicePolicy(timezone))),
      ]);
      return reply({ id, code: code.match(/.{1,4}/g)!.join('-'), expiresAt, url });
    }
    const row = await db.prepare('SELECT * FROM linked_devices WHERE id = ? AND owner_id = ?').bind(input.id, user.userId).first<DeviceRow>();
    if (!row) return reply({ error: 'Appareil introuvable.' }, 404);
    if (input.action === 'revoke') { await db.prepare('UPDATE linked_devices SET revoked_at = ?, token_hash = NULL, pair_hash = NULL WHERE id = ? AND owner_id = ?').bind(Date.now(), row.id, user.userId).run(); return reply({ ok: true }); }
    if (row.revoked_at !== null) return reply({ error: 'Cet appareil a été retiré du compte.' }, 409);
    // Une page parent restée ouverte depuis la version 0.2 envoie encore le format v1 : les limites horaires déjà enregistrées sont alors conservées.
    const submitted = input.policy.format === POLICY_V1 ? { ...readDevicePolicy(JSON.parse(row.policy)), calls: input.policy.calls, apps: input.policy.apps } : input.policy;
    const policy = { ...submitted, revision: input.expectedRevision + 1 };
    const result = await db.prepare('UPDATE linked_devices SET policy = ?, policy_revision = ? WHERE id = ? AND owner_id = ? AND policy_revision = ? AND revoked_at IS NULL').bind(JSON.stringify(policy), policy.revision, row.id, user.userId, input.expectedRevision).run();
    if (!result.meta.changes) return reply({ error: 'Les règles ont changé dans une autre fenêtre. Actualisez la page.' }, 409);
    return reply({ policy });
  } catch { console.error('Parent device operation failed'); return reply({ error: 'Impossible d’enregistrer. Réessayez.' }, 503); }
}
