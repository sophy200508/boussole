// Prévient le parent (notification Web Push) quand un enfant demande du temps en plus.
//
// Appelé après chaque synchronisation d’un appareil, en tâche de fond : la réponse à
// l’appareil n’attend jamais l’envoi. Une demande ne donne qu’une notification, même si
// l’appareil la renvoie à chaque synchronisation (table push_sent).
//
// Module autonome (imports de types seulement) pour être testé tel quel avec une fausse base :
// node --experimental-strip-types --test tests/parent-alerts.test.mjs
import type { PushOutcome, PushTarget, VapidKey } from './web-push';

export type AlertRequest = { id: string; minutes: number; reason: 'schedule' | 'daily' | 'app'; appLabel?: string; requestedAt: number };
export type AlertContext = { ownerId: string; childName: string; deviceLabel: string; request: AlertRequest };
export type AlertSender = (target: PushTarget, message: unknown, key: VapidKey, subject: string, ttlSeconds: number) => Promise<PushOutcome>;
export type AlertOptions = { key: VapidKey; subject: string; send: AlertSender; now?: number };
export type AlertResult = { sent: number; removed: number; failed: number; skipped?: 'no-subscription' | 'already-sent' | 'expired' };
type SubscriptionRow = { id: string; endpoint: string; p256dh: string; auth: string };

/** Durée de validité d’une demande côté appareil (EXTRA_TIME_EXPIRY_MS de lib/device-model.ts). */
export const REQUEST_LIFETIME_MS = 3 * 3600_000;
const SENT_RETENTION_MS = 2 * 86400_000;
const REASONS: Record<AlertRequest['reason'], string> = {
  daily: 'durée du jour atteinte',
  schedule: 'hors des horaires permis',
  app: 'limite de l’application atteinte',
};

/**
 * Identité VAPID transmise aux services de notification : une adresse publique de Boussole.
 * La synchronisation d’un appareil arrive par la liaison interne (https://parent.boussole.internal) :
 * l’adresse de la requête n’existe alors pas sur Internet et ne doit pas servir d’identité.
 */
export function publicPushSubject(publicUrl: string, requestUrl: string): string {
  try { const url = new URL(publicUrl); if (url.protocol === 'https:') return url.origin; } catch { /* adresse publique non posée */ }
  return new URL(requestUrl).origin;
}

/** Texte de la notification : prénom, durée demandée, application ou appareil, motif. */
export function timeRequestMessage(context: Pick<AlertContext, 'childName' | 'deviceLabel' | 'request'>) {
  const { request } = context, where = request.appLabel ? request.appLabel + ' · ' + context.deviceLabel : context.deviceLabel;
  return {
    title: 'Boussole · Temps en plus',
    body: clip(context.childName, 60) + ' demande ' + request.minutes + ' min en plus (' + REASONS[request.reason] + ').\n' + clip(where, 120),
    tag: 'boussole-demande-' + request.id,
    url: '/#mobile',
  };
}

export async function notifyTimeRequest(db: D1Database, context: AlertContext, options: AlertOptions): Promise<AlertResult> {
  const now = options.now ?? Date.now(), remaining = context.request.requestedAt + REQUEST_LIFETIME_MS - now;
  if (remaining <= 0) return { sent: 0, removed: 0, failed: 0, skipped: 'expired' };
  const subscriptions = (await db.prepare('SELECT id, endpoint, p256dh, auth FROM push_subscriptions WHERE owner_id = ?').bind(context.ownerId).all<SubscriptionRow>()).results;
  if (!subscriptions.length) return { sent: 0, removed: 0, failed: 0, skipped: 'no-subscription' };
  // Réservation atomique : seule la première synchronisation qui porte la demande envoie la notification.
  const claim = await db.prepare('INSERT INTO push_sent (request_id, sent_at) VALUES (?, ?) ON CONFLICT(request_id) DO NOTHING').bind(context.request.id, now).run();
  if (claim.meta.changes !== 1) return { sent: 0, removed: 0, failed: 0, skipped: 'already-sent' };
  const result = await deliver(db, subscriptions, timeRequestMessage(context), options, Math.min(REQUEST_LIFETIME_MS, remaining) / 1000, now);
  // Aucun appareil joint pour une raison passagère (service saturé, réseau) : la synchronisation suivante réessaiera.
  if (result.sent === 0 && result.failed > 0) await db.prepare('DELETE FROM push_sent WHERE request_id = ?').bind(context.request.id).run();
  await db.prepare('DELETE FROM push_sent WHERE sent_at < ?').bind(now - SENT_RETENTION_MS).run();
  return result;
}

/** Envoie un message à des abonnements ; oublie ceux que le service déclare disparus. */
export async function deliver(db: D1Database, subscriptions: SubscriptionRow[], message: unknown, options: AlertOptions, ttlSeconds: number, now = options.now ?? Date.now()): Promise<AlertResult> {
  const result: AlertResult = { sent: 0, removed: 0, failed: 0 };
  await Promise.all(subscriptions.map(async subscription => {
    let outcome: PushOutcome;
    try { outcome = await options.send({ endpoint: subscription.endpoint, keys: { p256dh: subscription.p256dh, auth: subscription.auth } }, message, options.key, options.subject, ttlSeconds); }
    catch { outcome = { ok: false, gone: false, status: 0 }; }
    if (outcome.ok) { result.sent++; await db.prepare('UPDATE push_subscriptions SET last_success_at = ? WHERE id = ?').bind(now, subscription.id).run(); }
    else if (outcome.gone) { result.removed++; await db.prepare('DELETE FROM push_subscriptions WHERE id = ?').bind(subscription.id).run(); }
    else { result.failed++; console.error('Push refused', new URL(subscription.endpoint).hostname, outcome.status); await db.prepare('UPDATE push_subscriptions SET last_failure_at = ? WHERE id = ?').bind(now, subscription.id).run(); }
  }));
  return result;
}

function clip(text: string, max: number) { const clean = text.replace(/\s+/g, ' ').trim(); return clean.length > max ? clean.slice(0, max - 1) + '…' : clean; }
