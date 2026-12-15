import test from 'node:test';
import assert from 'node:assert/strict';
import { notifyTimeRequest, timeRequestMessage, REQUEST_LIFETIME_MS, publicPushSubject } from '../lib/parent-alerts.ts';

// Fausse base D1 : juste ce qu'utilise lib/parent-alerts.ts.
function fakeDb(subscriptions) {
  const sent = new Map(), subs = subscriptions.map(s => ({ ...s }));
  const statement = (sql, args = []) => ({
    bind: (...values) => statement(sql, values),
    async all() { return { results: subs.filter(s => s.owner === args[0]) }; },
    async run() {
      if (sql.startsWith('INSERT INTO push_sent')) { if (sent.has(args[0])) return { meta: { changes: 0 } }; sent.set(args[0], args[1]); return { meta: { changes: 1 } }; }
      if (sql.startsWith('DELETE FROM push_sent WHERE request_id')) { sent.delete(args[0]); return { meta: { changes: 1 } }; }
      if (sql.startsWith('DELETE FROM push_sent WHERE sent_at')) { for (const [k, v] of sent) if (v < args[0]) sent.delete(k); return { meta: { changes: 0 } }; }
      if (sql.startsWith('DELETE FROM push_subscriptions')) { subs.splice(subs.findIndex(s => s.id === args[0]), 1); return { meta: { changes: 1 } }; }
      if (sql.startsWith('UPDATE push_subscriptions SET last_success_at')) { subs.find(s => s.id === args[1]).ok = args[0]; return { meta: { changes: 1 } }; }
      if (sql.startsWith('UPDATE push_subscriptions SET last_failure_at')) { subs.find(s => s.id === args[1]).ko = args[0]; return { meta: { changes: 1 } }; }
      throw new Error('SQL inattendu : ' + sql);
    },
  });
  return { prepare: sql => statement(sql), sent, subs };
}
const now = Date.parse('2026-12-07T18:30:00Z');
const request = { id: '8d6f0e43-3f43-4f8e-9d0b-2a7c3a6b1e10', minutes: 15, reason: 'daily', appLabel: 'YouTube', requestedAt: now - 7 * 60000 };
const context = { ownerId: 'cf-access:parent', childName: 'Kélyan', deviceLabel: 'Galaxy S22', request };
const sub = (id, owner = 'cf-access:parent') => ({ id, owner, endpoint: 'https://web.push.apple.com/' + id, p256dh: 'p', auth: 'a' });

test('texte de la notification', () => {
  assert.deepEqual(timeRequestMessage(context), { title: 'Boussole · Temps en plus', body: 'Kélyan demande 15 min en plus (durée du jour atteinte).\nYouTube · Galaxy S22', tag: 'boussole-demande-' + request.id, url: '/#mobile' });
  assert.equal(timeRequestMessage({ ...context, request: { ...request, appLabel: undefined, reason: 'schedule' } }).body, 'Kélyan demande 15 min en plus (hors des horaires permis).\nGalaxy S22');
});

test('une seule notification par demande, envoyée à tous les appareils du parent seulement', async () => {
  const db = fakeDb([sub('iphone'), sub('pc'), sub('autre', 'cf-access:autre')]), calls = [];
  const options = { key: {}, subject: 'https://famille.example', now, send: async (target, message, key, subject, ttl) => { calls.push({ target, message, ttl }); return { ok: true }; } };
  assert.deepEqual(await notifyTimeRequest(db, context, options), { sent: 2, removed: 0, failed: 0 });
  assert.deepEqual(calls.map(c => c.target.endpoint).sort(), ['https://web.push.apple.com/iphone', 'https://web.push.apple.com/pc']);
  assert.equal(calls[0].ttl, (REQUEST_LIFETIME_MS - 7 * 60000) / 1000);
  assert.deepEqual(await notifyTimeRequest(db, context, { ...options, now: now + 60000 }), { sent: 0, removed: 0, failed: 0, skipped: 'already-sent' });
  assert.equal(calls.length, 2);
});

test('abonnement disparu oublié ; échec passager réessayé à la synchronisation suivante', async () => {
  const db = fakeDb([sub('ancien'), sub('pc')]);
  const outcomes = { ancien: { ok: false, gone: true, status: 410 }, pc: { ok: false, gone: false, status: 503 } };
  const options = { key: {}, subject: 's', now, send: async target => outcomes[target.endpoint.split('/').pop()] };
  assert.deepEqual(await notifyTimeRequest(db, context, options), { sent: 0, removed: 1, failed: 1 });
  assert.deepEqual(db.subs.map(s => s.id), ['pc']);
  assert.equal(db.sent.size, 0);
  outcomes.pc = { ok: true };
  assert.deepEqual(await notifyTimeRequest(db, context, options), { sent: 1, removed: 0, failed: 0 });
  assert.equal(db.sent.size, 1);
});

test('rien sans abonnement ni pour une demande expirée', async () => {
  const send = async () => { throw new Error('ne doit pas envoyer'); };
  assert.equal((await notifyTimeRequest(fakeDb([]), context, { key: {}, subject: 's', now, send })).skipped, 'no-subscription');
  assert.equal((await notifyTimeRequest(fakeDb([sub('pc')]), context, { key: {}, subject: 's', now: request.requestedAt + REQUEST_LIFETIME_MS, send })).skipped, 'expired');
});

test('identité VAPID : jamais l’adresse interne de la liaison de service', () => {
  const internal = 'https://parent.boussole.internal/api/device/sync';
  assert.equal(publicPushSubject('https://connexion.example/', internal), 'https://connexion.example');
  assert.equal(publicPushSubject('', 'https://famille.example/api/push'), 'https://famille.example');
});
