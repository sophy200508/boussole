import test from 'node:test';
import assert from 'node:assert/strict';
import { allowedPushEndpoint, decode, encode, encryptPayload, readVapidKey, sendPush, validPushKeys, vapidAuthorization } from '../lib/web-push.ts';

// Annexe A de la RFC 8291 (Message Encryption for Web Push).
const RFC = {
  plaintext: 'When I grow up, I want to be a watermelon',
  asPublic: 'BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8',
  asPrivate: 'yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw',
  uaPublic: 'BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4',
  uaPrivate: 'q1dXpw3UpT5VOmu_cf_v6ih07Aems3njxI-JWgLcM94',
  salt: 'DGv6ra1nlYgDCS1FRnbzlw',
  auth: 'BTBZMqHH6r4Tts7J_aSIgg',
  message: 'DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN',
};
const jwkFrom = (publicKey, d) => { const raw = decode(publicKey); return { kty: 'EC', crv: 'P-256', x: encode(raw.slice(1, 33)), y: encode(raw.slice(33, 65)), ...(d ? { d } : {}) }; };

test('le chiffrement suit exactement le vecteur de la RFC 8291', async () => {
  const body = await encryptPayload(new TextEncoder().encode(RFC.plaintext), { p256dh: RFC.uaPublic, auth: RFC.auth }, { salt: decode(RFC.salt), ephemeral: { privateJwk: jwkFrom(RFC.asPublic, RFC.asPrivate) } });
  assert.equal(encode(body), RFC.message);
});

test('le navigateur abonné peut déchiffrer un message au sel et à la clé aléatoires', async () => {
  const body = await encryptPayload(new TextEncoder().encode('{"title":"Essai"}'), { p256dh: RFC.uaPublic, auth: RFC.auth });
  assert.equal(await decryptAsBrowser(body), '{"title":"Essai"}');
});

test('adresses d’abonnement : seuls les services de notification connus, en https', () => {
  for (const ok of ['https://fcm.googleapis.com/fcm/send/abc', 'https://web.push.apple.com/QGx', 'https://updates.push.services.mozilla.com/wpush/v2/x', 'https://wns2-par02p.notify.windows.com/w/?token=1']) assert.ok(allowedPushEndpoint(ok), ok);
  for (const bad of ['http://fcm.googleapis.com/x', 'https://fcm.googleapis.com:8443/x', 'https://evil.example/fcm.googleapis.com', 'https://fcm.googleapis.com.evil.example/x', 'https://user@web.push.apple.com/x', 'https://127.0.0.1/x', 'https://notify.windows.com.evil/x', 'pas une adresse']) assert.equal(allowedPushEndpoint(bad), false, bad);
});

test('clés d’abonnement : point P-256 de 65 octets et secret de 16 octets', () => {
  assert.ok(validPushKeys({ p256dh: RFC.uaPublic, auth: RFC.auth }));
  assert.equal(validPushKeys({ p256dh: RFC.auth, auth: RFC.auth }), false);
  assert.equal(validPushKeys({ p256dh: RFC.uaPublic, auth: RFC.salt + 'AA' }), false);
  assert.equal(validPushKeys({ p256dh: 'pas/du+base64', auth: RFC.auth }), false);
});

test('clé VAPID : lecture du secret, clé publique et jeton ES256 vérifiable', async () => {
  const pair = await crypto.subtle.generateKey({ name: 'ECDSA', namedCurve: 'P-256' }, true, ['sign', 'verify']);
  const jwk = await crypto.subtle.exportKey('jwk', pair.privateKey);
  const key = await readVapidKey(JSON.stringify(jwk));
  assert.ok(key);
  assert.equal(key.publicKey, encode(new Uint8Array(await crypto.subtle.exportKey('raw', pair.publicKey))));
  const now = Date.parse('2026-12-07T20:00:00Z');
  const header = await vapidAuthorization('https://web.push.apple.com/abc?x=1', key, 'https://famille.example', now);
  const [, token, publicKey] = /^vapid t=([^,]+), k=(.+)$/.exec(header);
  assert.equal(publicKey, key.publicKey);
  const [h, c, s] = token.split('.');
  assert.deepEqual(JSON.parse(new TextDecoder().decode(decode(h))), { typ: 'JWT', alg: 'ES256' });
  assert.deepEqual(JSON.parse(new TextDecoder().decode(decode(c))), { aud: 'https://web.push.apple.com', exp: now / 1000 + 43200, sub: 'https://famille.example' });
  assert.ok(await crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, pair.publicKey, decode(s), new TextEncoder().encode(h + '.' + c)));
  for (const bad of [undefined, '', 'pas du json', JSON.stringify({ kty: 'RSA' }), JSON.stringify({ ...jwk, d: undefined })]) assert.equal(await readVapidKey(bad), null);
});

test('envoi : en-têtes, corps chiffré, abonnement expiré signalé', async () => {
  const pair = await crypto.subtle.generateKey({ name: 'ECDSA', namedCurve: 'P-256' }, true, ['sign']);
  const key = await readVapidKey(JSON.stringify(await crypto.subtle.exportKey('jwk', pair.privateKey)));
  const target = { endpoint: 'https://fcm.googleapis.com/fcm/send/abc', keys: { p256dh: RFC.uaPublic, auth: RFC.auth } };
  const calls = [];
  const answer = status => async (url, init) => { calls.push({ url, init }); return new Response(null, { status }); };
  assert.deepEqual(await sendPush(target, { title: 'Boussole' }, key, 'https://famille.example', 10800, { fetch: answer(201) }), { ok: true });
  const { url, init } = calls[0];
  assert.equal(url, target.endpoint);
  assert.equal(init.method, 'POST');
  assert.equal(init.redirect, 'manual');
  assert.equal(init.headers['Content-Encoding'], 'aes128gcm');
  assert.equal(init.headers.TTL, '10800');
  assert.match(init.headers.Authorization, /^vapid t=[\w-]+\.[\w-]+\.[\w-]+, k=[\w-]+$/);
  assert.equal(await decryptAsBrowser(init.body), '{"title":"Boussole"}');
  assert.deepEqual(await sendPush(target, {}, key, 'https://famille.example', 60, { fetch: answer(410) }), { ok: false, gone: true, status: 410 });
  assert.deepEqual(await sendPush(target, {}, key, 'https://famille.example', 60, { fetch: answer(429) }), { ok: false, gone: false, status: 429 });
  calls.length = 0;
  assert.deepEqual(await sendPush({ ...target, endpoint: 'https://evil.example/x' }, {}, key, 'https://famille.example', 60, { fetch: answer(201) }), { ok: false, gone: true, status: 0 });
  assert.equal(calls.length, 0);
});

// Déchiffrement côté navigateur (RFC 8291, section 3.4), avec la clé privée du vecteur de la RFC.
async function decryptAsBrowser(body) {
  const salt = body.slice(0, 16), idLength = body[20], asPublic = body.slice(21, 21 + idLength), ciphertext = body.slice(21 + idLength);
  assert.equal(new DataView(body.buffer, body.byteOffset).getUint32(16), 4096);
  const uaPrivate = await crypto.subtle.importKey('jwk', jwkFrom(RFC.uaPublic, RFC.uaPrivate), { name: 'ECDH', namedCurve: 'P-256' }, false, ['deriveBits']);
  const asKey = await crypto.subtle.importKey('raw', asPublic, { name: 'ECDH', namedCurve: 'P-256' }, false, []);
  const secret = new Uint8Array(await crypto.subtle.deriveBits({ name: 'ECDH', public: asKey }, uaPrivate, 256));
  const hmac = async (key, data) => new Uint8Array(await crypto.subtle.sign('HMAC', await crypto.subtle.importKey('raw', key, { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']), data));
  const join = (...parts) => { const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0)); let o = 0; for (const p of parts) { out.set(p, o); o += p.length; } return out; };
  const text = s => new TextEncoder().encode(s);
  const ikm = await hmac(await hmac(decode(RFC.auth), secret), join(text('WebPush: info\0'), decode(RFC.uaPublic), asPublic, new Uint8Array([1])));
  const prk = await hmac(salt, ikm);
  const cek = (await hmac(prk, join(text('Content-Encoding: aes128gcm\0'), new Uint8Array([1])))).slice(0, 16);
  const nonce = (await hmac(prk, join(text('Content-Encoding: nonce\0'), new Uint8Array([1])))).slice(0, 12);
  const plain = new Uint8Array(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: nonce }, await crypto.subtle.importKey('raw', cek, 'AES-GCM', false, ['decrypt']), ciphertext));
  assert.equal(plain[plain.length - 1], 2);
  return new TextDecoder().decode(plain.slice(0, -1));
}
