import { getChatGPTUser } from '@/app/chatgpt-auth';
import { database } from '@/lib/database';
import { deliver } from '@/lib/parent-alerts';
import { boundedBody, deviceReply as reply, digest, rateLimit } from '@/lib/device-server';
import { pushSubject, vapidKey } from '@/lib/push-server';
import { allowedPushEndpoint, sendPush, validPushKeys } from '@/lib/web-push';
import { z } from 'zod';
export const dynamic = 'force-dynamic';

// Notifications du parent (0.8) : abonnement de ce navigateur (iPhone, ordinateur…) aux alertes de demande de temps en plus.
const MAX_SUBSCRIPTIONS = 10;
const endpoint = z.string().min(1).max(2048).refine(allowedPushEndpoint);
const mutation = z.discriminatedUnion('action', [
  z.object({ action: z.literal('subscribe'), endpoint, keys: z.object({ p256dh: z.string().max(200), auth: z.string().max(100) }).strict().refine(validPushKeys), label: z.string().trim().min(1).max(60) }).strict(),
  z.object({ action: z.literal('unsubscribe'), endpoint }).strict(),
  z.object({ action: z.literal('status'), endpoint }).strict(),
  z.object({ action: z.literal('test'), endpoint }).strict(),
]);

export async function GET() {
  const user = await getChatGPTUser(); if (!user) return reply({ error: 'Reconnectez-vous à votre compte parent.' }, 401);
  const key = await vapidKey();
  return reply({ enabled: !!key, publicKey: key?.publicKey ?? null });
}

export async function POST(request: Request) {
  const user = await getChatGPTUser(); if (!user) return reply({ error: 'Reconnectez-vous à votre compte parent.' }, 401);
  const origin = request.headers.get('origin'); if (request.headers.get('sec-fetch-site') === 'cross-site' || (origin && origin !== new URL(request.url).origin)) return reply({ error: 'Requête non autorisée.' }, 403);
  if (!request.headers.get('content-type')?.includes('application/json')) return reply({ error: 'Format JSON requis.' }, 415);
  let input; try { input = mutation.parse(await boundedBody(request, 8000)); } catch { return reply({ error: 'Abonnement invalide. Réessayez depuis ce navigateur.' }, 400); }
  try {
    const db = database(), key = await vapidKey();
    if (input.action === 'status') {
      const row = await db.prepare('SELECT label FROM push_subscriptions WHERE owner_id = ? AND endpoint = ?').bind(user.userId, input.endpoint).first<{ label: string }>();
      return reply({ subscribed: !!row, label: row?.label ?? null });
    }
    if (input.action === 'unsubscribe') {
      await db.prepare('DELETE FROM push_subscriptions WHERE owner_id = ? AND endpoint = ?').bind(user.userId, input.endpoint).run();
      return reply({ ok: true });
    }
    if (!key) return reply({ error: 'Les notifications ne sont pas encore activées sur le serveur.' }, 503);
    if (!await rateLimit('push:' + await digest(user.userId), 20)) return reply({ error: 'Trop d’essais. Réessayez dans dix minutes.' }, 429);
    if (input.action === 'subscribe') {
      // Une adresse d’abonnement appartient à un seul navigateur : si elle existait pour un autre compte, elle passe à celui-ci.
      const count = await db.prepare('SELECT COUNT(*) AS n FROM push_subscriptions WHERE owner_id = ? AND endpoint <> ?').bind(user.userId, input.endpoint).first<{ n: number }>();
      if ((count?.n ?? 0) >= MAX_SUBSCRIPTIONS) return reply({ error: 'Jusqu’à 10 appareils peuvent être prévenus. Désactivez-en un depuis cet appareil.' }, 400);
      await db.prepare('INSERT INTO push_subscriptions (id, owner_id, endpoint, p256dh, auth, label, created_at) VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT(endpoint) DO UPDATE SET owner_id = excluded.owner_id, p256dh = excluded.p256dh, auth = excluded.auth, label = excluded.label, last_failure_at = NULL')
        .bind(crypto.randomUUID(), user.userId, input.endpoint, input.keys.p256dh, input.keys.auth, input.label, Date.now()).run();
      return reply({ ok: true });
    }
    const row = await db.prepare('SELECT id, endpoint, p256dh, auth FROM push_subscriptions WHERE owner_id = ? AND endpoint = ?').bind(user.userId, input.endpoint).first<{ id: string; endpoint: string; p256dh: string; auth: string }>();
    if (!row) return reply({ error: 'Cet appareil n’est pas abonné. Réactivez les notifications.' }, 404);
    const result = await deliver(db, [row], { title: 'Boussole · Essai', body: 'Les demandes de temps en plus s’afficheront ainsi sur cet appareil.', tag: 'boussole-essai', url: '/#mobile' }, { key, subject: pushSubject(request), send: sendPush }, 600);
    if (result.removed) return reply({ error: 'Cet abonnement n’est plus valable. Réactivez les notifications.' }, 410);
    if (!result.sent) return reply({ error: 'Le service de notification n’a pas répondu. Réessayez dans un instant.' }, 502);
    return reply({ ok: true });
  } catch { console.error('Push settings failed'); return reply({ error: 'Notifications momentanément indisponibles. Réessayez.' }, 503); }
}
