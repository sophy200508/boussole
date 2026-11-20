// Service de connexion des Samsung, version Cloudflare (liaison de service PARENT).
// node --test tests/cloudflare-connexion.test.mjs
import assert from 'node:assert/strict';
import test from 'node:test';
import gateway from '../cloudflare/connexion/src/index.js';

const KEY = 'k'.repeat(43);
const TOKEN = 'Bearer ' + 't'.repeat(43);
let address = 0;
function world(respond = () => Response.json({ ok: true })) {
  const forwarded = [];
  const PARENT = { fetch: async (url, init) => { forwarded.push({ url, init }); return respond(); } };
  return { forwarded, env: { PARENT, BOUSSOLE_GATEWAY_KEY: KEY } };
}
const post = (path, { headers = {}, body = '{}' } = {}) => new Request('https://connexion.example' + path, { method: 'POST', headers: { 'content-type': 'application/json', 'cf-connecting-ip': '192.0.2.' + (++address), ...headers }, body });

// Tout appel réseau direct serait une fuite hors de la liaison de service.
globalThis.fetch = async () => { throw new Error('appel réseau direct interdit'); };

test('GET / décrit le service sans rien relayer', async () => {
  const { forwarded, env } = world();
  const response = await gateway.fetch(new Request('https://connexion.example/'), env);
  assert.equal(response.status, 200);
  assert.equal((await response.json()).service, 'Boussole — connexion des appareils');
  assert.equal(forwarded.length, 0);
});

test('les autres adresses, méthodes et paramètres sont refusés', async () => {
  const { forwarded, env } = world();
  for (const path of ['/api/devices', '/api/family', '/sync?url=https://evil.example', '/pair/extra', '/api/device/pair']) assert.equal((await gateway.fetch(post(path), env)).status, 404);
  assert.equal((await gateway.fetch(new Request('https://connexion.example/pair'), env)).status, 404);
  assert.equal(forwarded.length, 0);
});

test('sans liaison PARENT ou sans clé suffisante, le service reste fermé', async () => {
  const { forwarded, env } = world();
  for (const broken of [{}, { PARENT: env.PARENT }, { BOUSSOLE_GATEWAY_KEY: KEY }, { PARENT: env.PARENT, BOUSSOLE_GATEWAY_KEY: 'trop-courte' }, { PARENT: {}, BOUSSOLE_GATEWAY_KEY: KEY }]) assert.equal((await gateway.fetch(post('/pair'), broken)).status, 503);
  assert.equal(forwarded.length, 0);
});

test('seuls les en-têtes utiles partent vers les routes privées fixes', async () => {
  const { forwarded, env } = world();
  const response = await gateway.fetch(post('/pair', { headers: { cookie: 'parent=session', authorization: 'Bearer attaquant', 'cf-access-jwt-assertion': 'forgé', 'oai-authenticated-user-id': 'forgé', 'x-boussole-gateway-key': 'forgée', 'x-boussole-client-address': 'forgée', 'cf-connecting-ip': '198.51.100.7' }, body: '{"code":"123456"}' }), env);
  assert.equal(response.status, 200);
  assert.equal(response.headers.get('cache-control'), 'no-store');
  const { url, init } = forwarded.at(-1);
  assert.equal(url, 'https://parent.boussole.internal/api/device/pair');
  assert.equal(init.method, 'POST');
  assert.equal(init.redirect, 'manual');
  assert.deepEqual(Object.fromEntries(init.headers), { 'content-type': 'application/json', 'x-boussole-client-address': '198.51.100.7', 'x-boussole-gateway-key': KEY });
  assert.equal(new TextDecoder().decode(init.body), '{"code":"123456"}');

  assert.equal((await gateway.fetch(post('/sync', { headers: { authorization: TOKEN } }), env)).status, 200);
  assert.equal(forwarded.at(-1).url, 'https://parent.boussole.internal/api/device/sync');
  assert.equal(forwarded.at(-1).init.headers.get('authorization'), TOKEN);
});

test('jeton d’appareil, format et taille sont contrôlés avant le relais', async () => {
  const { forwarded, env } = world();
  assert.equal((await gateway.fetch(post('/sync'), env)).status, 401);
  assert.equal((await gateway.fetch(post('/sync', { headers: { authorization: 'Bearer court' } }), env)).status, 401);
  assert.equal((await gateway.fetch(post('/pair', { headers: { 'content-type': 'text/plain' } }), env)).status, 415);
  assert.equal((await gateway.fetch(post('/pair', { body: 'x'.repeat(4097) }), env)).status, 413);
  assert.equal((await gateway.fetch(post('/sync', { headers: { authorization: TOKEN }, body: 'x'.repeat(4 * 1024 * 1024 + 256 * 1024 + 1) }), env)).status, 413);
  assert.equal(forwarded.length, 0);
});

test('une redirection, du HTML ou une panne du parent donnent 503', async () => {
  for (const respond of [() => new Response(null, { status: 302, headers: { location: 'https://evil.example' } }), () => new Response('<html/>', { headers: { 'content-type': 'text/html' } }), () => { throw new Error('panne'); }]) {
    const { env } = world(respond);
    assert.equal((await gateway.fetch(post('/pair'), env)).status, 503);
  }
});

test('le code d’état du parent est conservé', async () => {
  const { env } = world(() => Response.json({ error: 'Code invalide.' }, { status: 400 }));
  const response = await gateway.fetch(post('/pair'), env);
  assert.equal(response.status, 400);
  assert.deepEqual(await response.json(), { error: 'Code invalide.' });
});

test('au-delà de soixante demandes par minute et par adresse : 429', async () => {
  const { forwarded, env } = world();
  const from = { 'cf-connecting-ip': '203.0.113.9' };
  for (let count = 0; count < 60; count++) assert.equal((await gateway.fetch(post('/pair', { headers: from }), env)).status, 200);
  assert.equal((await gateway.fetch(post('/pair', { headers: from }), env)).status, 429);
  assert.equal(forwarded.length, 60);
});
