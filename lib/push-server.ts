import { env, waitUntil } from 'cloudflare:workers';
import { connectionConfig } from '@/lib/device-server';
import { notifyTimeRequest, publicPushSubject, type AlertContext } from '@/lib/parent-alerts';
import { readVapidKey, sendPush, type VapidKey } from '@/lib/web-push';

// Clé VAPID lue une fois par instance : secret Cloudflare BOUSSOLE_VAPID_PRIVATE_KEY (JWK P-256),
// posé par « node scripts/cloudflare.mjs vapid-key ». Sans lui, les notifications sont désactivées.
let cached: { secret: unknown; key: Promise<VapidKey | null> } | null = null;
export function vapidKey(): Promise<VapidKey | null> {
  const secret = (env as unknown as { BOUSSOLE_VAPID_PRIVATE_KEY?: unknown }).BOUSSOLE_VAPID_PRIVATE_KEY;
  if (!cached || cached.secret !== secret) cached = { secret, key: readVapidKey(secret) };
  return cached.key;
}

/** Identité VAPID : l’adresse publique du service de connexion (aucune adresse e-mail transmise aux services de notification). */
export function pushSubject(request: Request) { return publicPushSubject(connectionConfig().url, request.url); }

/** Prévient le parent en tâche de fond : la réponse à l’appareil n’attend pas, une erreur n’a aucun effet sur lui. */
export function alertParentLater(db: D1Database, context: AlertContext, request: Request) {
  waitUntil((async () => {
    const key = await vapidKey(); if (!key) return;
    await notifyTimeRequest(db, context, { key, subject: pushSubject(request), send: sendPush });
  })().catch(() => console.error('Parent alert failed')));
}
