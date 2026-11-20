// Connexion parent Cloudflare Access : vérification du jeton signé.
// node --experimental-strip-types --test tests/access-auth.test.mjs
import assert from 'node:assert/strict';
import test from 'node:test';
import { accessIdentity, accessSettings, resetAccessKeys, verifyAccessToken } from '../lib/access-auth.ts';

const ISSUER = 'https://famille-test.cloudflareaccess.com';
const AUDIENCE = 'a1b2c3d4'.repeat(8);
const NOW = 1_800_000_000_000;
const environment = { ACCESS_TEAM_DOMAIN: ISSUER, ACCESS_AUD: AUDIENCE };
const settings = accessSettings(environment);
const encode = value => Buffer.from(value).toString('base64url');

async function keyPair(kid) {
  const pair = await crypto.subtle.generateKey({ name: 'RSASSA-PKCS1-v1_5', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: 'SHA-256' }, true, ['sign', 'verify']);
  const { n, e } = await crypto.subtle.exportKey('jwk', pair.publicKey);
  return { kid, privateKey: pair.privateKey, jwk: { kid, kty: 'RSA', alg: 'RS256', use: 'sig', n, e } };
}
async function sign(key, payload, header = {}) {
  const head = encode(JSON.stringify({ alg: 'RS256', kid: key.kid, typ: 'JWT', ...header }));
  const body = encode(JSON.stringify(payload));
  const signature = await crypto.subtle.sign('RSASSA-PKCS1-v1_5', key.privateKey, Buffer.from(head + '.' + body));
  return head + '.' + body + '.' + encode(new Uint8Array(signature));
}
const claims = (extra = {}) => ({ aud: [AUDIENCE], email: 'Parent@Example.org', exp: NOW / 1000 + 3600, iat: NOW / 1000 - 10, nbf: NOW / 1000 - 10, iss: ISSUER, type: 'app', sub: 'user-1', ...extra });
function world(...keys) {
  const state = { calls: [], now: NOW, keys, failing: false };
  const fetch = async (url, init) => {
    state.calls.push({ url, init });
    if (state.failing) throw new Error('réseau coupé');
    return Response.json({ keys: state.keys.map(key => key.jwk) });
  };
  return { state, dependencies: { fetch, now: () => state.now } };
}
const withToken = token => new Headers({ 'cf-access-jwt-assertion': token });
const reason = outcome => (outcome.ok ? 'ok' : outcome.reason);

const signer = await keyPair('cle-1');
const stranger = await keyPair('cle-1');
const rotated = await keyPair('cle-2');

test('un jeton valide donne une identité fondée sur l’adresse vérifiée', async () => {
  resetAccessKeys();
  const { state, dependencies } = world(signer);
  const outcome = await accessIdentity(withToken(await sign(signer, claims())), environment, dependencies);
  assert.deepEqual(outcome, { ok: true, identity: { ownerId: 'cf-access:parent@example.org', email: 'parent@example.org' } });
  assert.equal(state.calls.length, 1);
  assert.equal(state.calls[0].url, ISSUER + '/cdn-cgi/access/certs');
  assert.equal(state.calls[0].init.redirect, 'manual');
});

test('l’audience peut être une chaîne et les clés sont mémorisées', async () => {
  resetAccessKeys();
  const { state, dependencies } = world(signer);
  assert.equal(reason(await verifyAccessToken(await sign(signer, claims({ aud: AUDIENCE })), settings, dependencies)), 'ok');
  assert.equal(reason(await verifyAccessToken(await sign(signer, claims({ email: 'autre@example.org' })), settings, dependencies)), 'ok');
  assert.equal(state.calls.length, 1);
});

test('sans réglage valide, tout est refusé avant toute requête', async () => {
  resetAccessKeys();
  const { state, dependencies } = world(signer);
  const token = await sign(signer, claims());
  for (const broken of [{}, { ACCESS_TEAM_DOMAIN: ISSUER }, { ACCESS_AUD: AUDIENCE }, { ACCESS_TEAM_DOMAIN: 'https://evil.example', ACCESS_AUD: AUDIENCE }, { ACCESS_TEAM_DOMAIN: 'https://famille-test.cloudflareaccess.com.evil.example', ACCESS_AUD: AUDIENCE }, { ACCESS_TEAM_DOMAIN: ISSUER, ACCESS_AUD: 'pas-une-audience' }, { ACCESS_TEAM_DOMAIN: 42, ACCESS_AUD: null }]) {
    assert.equal(reason(await accessIdentity(withToken(token), broken, dependencies)), 'not-configured');
  }
  assert.equal(state.calls.length, 0);
});

test('le domaine d’équipe est accepté avec ou sans https:// et avec un saut de ligne final', () => {
  assert.deepEqual(accessSettings({ ACCESS_TEAM_DOMAIN: 'Famille-Test.cloudflareaccess.com\n', ACCESS_AUD: AUDIENCE.toUpperCase() + '\n' }), { issuer: ISSUER, audience: AUDIENCE });
  assert.deepEqual(accessSettings({ ACCESS_TEAM_DOMAIN: ISSUER + '/', ACCESS_AUD: AUDIENCE }), { issuer: ISSUER, audience: AUDIENCE });
});

test('les en-têtes ChatGPT Sites ne donnent aucun accès', async () => {
  resetAccessKeys();
  const { state, dependencies } = world(signer);
  const forged = new Headers({ 'oai-authenticated-user-id': 'owner-a', 'oai-authenticated-user-email': 'parent@example.org', cookie: 'CF_Authorization=' + await sign(signer, claims()) });
  assert.equal(reason(await accessIdentity(forged, environment, dependencies)), 'missing-token');
  assert.equal(state.calls.length, 0);
});

test('jetons mal formés ou d’un autre algorithme', async () => {
  resetAccessKeys();
  const { state, dependencies } = world(signer);
  const valid = await sign(signer, claims());
  const [head, body] = valid.split('.');
  for (const token of ['abc', 'a.b', 'a.b.c.d', valid + '=', 'x'.repeat(20000) + '.a.b', encode('pas du json') + '.' + body + '.AAAA', head + '.' + encode('[1]') + '.AAAA']) {
    assert.equal(reason(await verifyAccessToken(token, settings, dependencies)), 'malformed-token');
  }
  const unsigned = encode(JSON.stringify({ alg: 'none', kid: 'cle-1' })) + '.' + body + '.AAAA';
  assert.equal(reason(await verifyAccessToken(unsigned, settings, dependencies)), 'wrong-algorithm');
  assert.equal(reason(await verifyAccessToken(await sign(signer, claims(), { alg: 'HS256' }), settings, dependencies)), 'wrong-algorithm');
  assert.equal(reason(await verifyAccessToken(await sign(signer, claims(), { kid: undefined }), settings, dependencies)), 'wrong-algorithm');
  assert.equal(state.calls.length, 0);
});

test('émetteur, audience, dates et adresse sont contrôlés', async () => {
  resetAccessKeys();
  const { dependencies } = world(signer);
  const refused = async (extra, expected) => assert.equal(reason(await verifyAccessToken(await sign(signer, claims(extra)), settings, dependencies)), expected);
  await refused({ iss: 'https://autre-equipe.cloudflareaccess.com' }, 'wrong-issuer');
  await refused({ iss: ISSUER + '/' }, 'wrong-issuer');
  await refused({ aud: ['f'.repeat(64)] }, 'wrong-audience');
  await refused({ aud: undefined }, 'wrong-audience');
  await refused({ exp: NOW / 1000 }, 'expired');
  await refused({ exp: undefined }, 'expired');
  await refused({ exp: String(NOW / 1000 + 3600) }, 'expired');
  await refused({ nbf: NOW / 1000 + 600 }, 'not-yet-valid');
  await refused({ iat: NOW / 1000 + 600 }, 'not-yet-valid');
  await refused({ email: undefined, common_name: 'jeton-de-service.access', sub: '' }, 'no-email');
  await refused({ email: 'sans-arobase' }, 'no-email');
  await refused({ email: ['parent@example.org'] }, 'no-email');
  await refused({ nbf: NOW / 1000 + 30 }, 'ok');
});

test('une signature d’une autre clé ou un contenu modifié sont refusés', async () => {
  resetAccessKeys();
  const { dependencies } = world(signer);
  assert.equal(reason(await verifyAccessToken(await sign(stranger, claims()), settings, dependencies)), 'bad-signature');
  const [head, , signature] = (await sign(signer, claims())).split('.');
  const altered = head + '.' + encode(JSON.stringify(claims({ email: 'intrus@example.org' }))) + '.' + signature;
  assert.equal(reason(await verifyAccessToken(altered, settings, dependencies)), 'bad-signature');
  assert.equal(reason(await verifyAccessToken(head + '.' + encode(JSON.stringify(claims())) + '.AAAA', settings, dependencies)), 'bad-signature');
});

test('rotation : une clé inconnue déclenche un seul rechargement par minute', async () => {
  resetAccessKeys();
  const { state, dependencies } = world(signer);
  assert.equal(reason(await verifyAccessToken(await sign(signer, claims()), settings, dependencies)), 'ok');
  const next = await sign(rotated, claims());
  assert.equal(reason(await verifyAccessToken(next, settings, dependencies)), 'unknown-key');
  assert.equal(reason(await verifyAccessToken(next, settings, dependencies)), 'unknown-key');
  assert.equal(state.calls.length, 1);
  state.keys = [signer, rotated];
  state.now += 61_000;
  assert.equal(reason(await verifyAccessToken(next, settings, dependencies)), 'ok');
  assert.equal(state.calls.length, 2);
});

test('clés indisponibles : refus, puis nouvel essai après quelques secondes', async () => {
  resetAccessKeys();
  const { state, dependencies } = world(signer);
  const token = await sign(signer, claims());
  state.failing = true;
  assert.equal(reason(await verifyAccessToken(token, settings, dependencies)), 'keys-unavailable');
  assert.equal(reason(await verifyAccessToken(token, settings, dependencies)), 'keys-unavailable');
  assert.equal(state.calls.length, 1);
  state.failing = false;
  state.now += 6_000;
  assert.equal(reason(await verifyAccessToken(token, settings, dependencies)), 'ok');
  assert.equal(state.calls.length, 2);
});

test('une réponse inattendue du service de clés est refusée', async () => {
  for (const response of [() => new Response(null, { status: 302, headers: { location: 'https://evil.example' } }), () => new Response('<html/>', { status: 200 }), () => Response.json({ keys: [] }), () => Response.json({ keys: [{ kid: 'cle-1', kty: 'EC' }] })]) {
    resetAccessKeys();
    const outcome = await verifyAccessToken(await sign(signer, claims()), settings, { fetch: async () => response(), now: () => NOW });
    assert.equal(reason(outcome), 'keys-unavailable');
  }
});
