// Notifications Web Push vers le téléphone ou l’ordinateur du parent.
//
// Le contenu est chiffré de bout en bout pour le navigateur abonné (RFC 8291,
// « aes128gcm », RFC 8188) : le service de notification (Apple, Google,
// Mozilla, Microsoft) le transporte sans pouvoir le lire. Le serveur se fait
// reconnaître par une clé VAPID (RFC 8292) : un jeton ES256 signé avec la clé
// privée, gardée en secret Cloudflare (BOUSSOLE_VAPID_PRIVATE_KEY, au format JWK).
//
// Module volontairement autonome (aucun import) pour être testé tel quel :
// node --experimental-strip-types --test tests/web-push.test.mjs

export type PushKeys = { p256dh: string; auth: string };
export type PushTarget = { endpoint: string; keys: PushKeys };
export type VapidKey = { privateKey: CryptoKey; publicKey: string };
export type PushOutcome = { ok: true } | { ok: false; gone: boolean; status: number };
export type PushDependencies = {
  fetch?: (url: string, init: RequestInit) => Promise<Response>;
  now?: () => number;
  /** Réservé aux tests : sel et clé éphémère imposés (vecteur de l’annexe A de la RFC 8291). */
  salt?: Uint8Array;
  ephemeral?: { privateJwk: JsonWebKey };
};

const RECORD_SIZE = 4096;
const MAX_PAYLOAD = 3000;
const JWT_LIFETIME_SECONDS = 12 * 3600;
const SEND_TIMEOUT_MS = 10000;
// Seuls les services de notification des navigateurs courants sont joignables : une adresse
// d’abonnement ne peut pas servir à faire appeler un autre serveur par Boussole.
const PUSH_HOSTS = [/^fcm\.googleapis\.com$/, /^updates\.push\.services\.mozilla\.com$/, /^(?:[a-z0-9-]+\.)*push\.apple\.com$/, /^[a-z0-9-]+\.notify\.windows\.com$/];
const B64URL = /^[A-Za-z0-9_-]+$/;
const encoder = new TextEncoder();

/** Adresse d’abonnement acceptée : https, port par défaut, service de notification connu. */
export function allowedPushEndpoint(endpoint: string): boolean {
  if (endpoint.length > 2048) return false;
  let url: URL;
  try { url = new URL(endpoint); } catch { return false; }
  return url.protocol === 'https:' && !url.port && !url.username && !url.password && PUSH_HOSTS.some(host => host.test(url.hostname));
}

/** Clés du navigateur abonné : point P-256 non compressé (65 octets) et secret d’authentification (16 octets). */
export function validPushKeys(keys: PushKeys): boolean {
  const point = decode(keys.p256dh), auth = decode(keys.auth);
  return !!point && point.length === 65 && point[0] === 4 && !!auth && auth.length === 16;
}

/** Lit la clé VAPID enregistrée en secret ; `null` si elle est absente ou invalide (notifications désactivées). */
export async function readVapidKey(secret: unknown): Promise<VapidKey | null> {
  if (typeof secret !== 'string' || !secret.trim()) return null;
  try {
    const jwk = JSON.parse(secret) as JsonWebKey;
    if (jwk.kty !== 'EC' || jwk.crv !== 'P-256' || typeof jwk.d !== 'string' || typeof jwk.x !== 'string' || typeof jwk.y !== 'string') return null;
    const x = decode(jwk.x), y = decode(jwk.y);
    if (!x || !y || x.length !== 32 || y.length !== 32) return null;
    const privateKey = await crypto.subtle.importKey('jwk', { kty: 'EC', crv: 'P-256', d: jwk.d, x: jwk.x, y: jwk.y, ext: false }, { name: 'ECDSA', namedCurve: 'P-256' }, false, ['sign']);
    return { privateKey, publicKey: encode(concat(new Uint8Array([4]), x, y)) };
  } catch {
    return null;
  }
}

/** En-tête Authorization VAPID : jeton ES256 limité au service de notification visé et à 12 h. */
export async function vapidAuthorization(endpoint: string, key: VapidKey, subject: string, now = Date.now()): Promise<string> {
  const header = encode(encoder.encode(JSON.stringify({ typ: 'JWT', alg: 'ES256' })));
  const claims = encode(encoder.encode(JSON.stringify({ aud: new URL(endpoint).origin, exp: Math.floor(now / 1000) + JWT_LIFETIME_SECONDS, sub: subject })));
  const signature = await crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-256' }, key.privateKey, encoder.encode(header + '.' + claims));
  return 'vapid t=' + header + '.' + claims + '.' + encode(new Uint8Array(signature)) + ', k=' + key.publicKey;
}

/** Corps chiffré « aes128gcm » (RFC 8291) : en-tête (sel, taille d’enregistrement, clé éphémère) puis un seul enregistrement. */
export async function encryptPayload(plaintext: Uint8Array, keys: PushKeys, dependencies: PushDependencies = {}): Promise<Uint8Array> {
  if (!validPushKeys(keys)) throw new RangeError('Clés d’abonnement invalides');
  if (plaintext.length > MAX_PAYLOAD) throw new RangeError('Notification trop longue');
  const uaPublic = decode(keys.p256dh)!, authSecret = decode(keys.auth)!;
  const ephemeral = dependencies.ephemeral
    ? await importEphemeral(dependencies.ephemeral.privateJwk)
    : (await crypto.subtle.generateKey({ name: 'ECDH', namedCurve: 'P-256' }, true, ['deriveBits'])) as CryptoKeyPair;
  const asPublic = new Uint8Array(await crypto.subtle.exportKey('raw', ephemeral.publicKey));
  const uaKey = await crypto.subtle.importKey('raw', uaPublic, { name: 'ECDH', namedCurve: 'P-256' }, false, []);
  const ecdhSecret = new Uint8Array(await crypto.subtle.deriveBits({ name: 'ECDH', public: uaKey }, ephemeral.privateKey, 256));
  const salt = dependencies.salt ?? crypto.getRandomValues(new Uint8Array(16));
  if (salt.length !== 16) throw new RangeError('Sel invalide');

  const prkKey = await hmac(authSecret, ecdhSecret);
  const ikm = await hmac(prkKey, concat(encoder.encode('WebPush: info\0'), uaPublic, asPublic, new Uint8Array([1])));
  const prk = await hmac(salt, ikm);
  const cek = (await hmac(prk, concat(encoder.encode('Content-Encoding: aes128gcm\0'), new Uint8Array([1])))).slice(0, 16);
  const nonce = (await hmac(prk, concat(encoder.encode('Content-Encoding: nonce\0'), new Uint8Array([1])))).slice(0, 12);

  const aesKey = await crypto.subtle.importKey('raw', cek, { name: 'AES-GCM' }, false, ['encrypt']);
  // Délimiteur 0x02 : dernier (et seul) enregistrement, sans remplissage supplémentaire.
  const ciphertext = new Uint8Array(await crypto.subtle.encrypt({ name: 'AES-GCM', iv: nonce, tagLength: 128 }, aesKey, concat(plaintext, new Uint8Array([2]))));
  const header = new Uint8Array(21 + asPublic.length);
  header.set(salt, 0);
  new DataView(header.buffer).setUint32(16, RECORD_SIZE);
  header[20] = asPublic.length;
  header.set(asPublic, 21);
  return concat(header, ciphertext);
}

/**
 * Envoie une notification. `gone` : l’abonnement n’existe plus (404/410) ou n’est plus utilisable
 * (adresse refusée), il faut l’oublier. `ttlSeconds` : durée de conservation si l’appareil est éteint.
 */
export async function sendPush(target: PushTarget, message: unknown, key: VapidKey, subject: string, ttlSeconds: number, dependencies: PushDependencies = {}): Promise<PushOutcome> {
  if (!allowedPushEndpoint(target.endpoint) || !validPushKeys(target.keys)) return { ok: false, gone: true, status: 0 };
  const body = await encryptPayload(encoder.encode(JSON.stringify(message)), target.keys, dependencies);
  const request = dependencies.fetch ?? ((url: string, init: RequestInit) => fetch(url, init));
  const response = await request(target.endpoint, {
    method: 'POST',
    redirect: 'manual',
    signal: AbortSignal.timeout(SEND_TIMEOUT_MS),
    headers: {
      Authorization: await vapidAuthorization(target.endpoint, key, subject, dependencies.now ? dependencies.now() : Date.now()),
      'Content-Encoding': 'aes128gcm',
      'Content-Type': 'application/octet-stream',
      TTL: String(Math.max(0, Math.min(86400, Math.floor(ttlSeconds)))),
      Urgency: 'high',
    },
    body,
  });
  try { await response.body?.cancel(); } catch { /* corps de réponse ignoré */ }
  if (response.status >= 200 && response.status < 300) return { ok: true };
  return { ok: false, gone: response.status === 404 || response.status === 410, status: response.status };
}

async function importEphemeral(privateJwk: JsonWebKey): Promise<CryptoKeyPair> {
  const privateKey = await crypto.subtle.importKey('jwk', { ...privateJwk, key_ops: undefined, ext: true }, { name: 'ECDH', namedCurve: 'P-256' }, true, ['deriveBits']);
  const publicKey = await crypto.subtle.importKey('jwk', { kty: 'EC', crv: 'P-256', x: privateJwk.x, y: privateJwk.y, ext: true }, { name: 'ECDH', namedCurve: 'P-256' }, true, []);
  return { privateKey, publicKey };
}

async function hmac(key: Uint8Array, data: Uint8Array): Promise<Uint8Array> {
  const imported = await crypto.subtle.importKey('raw', key, { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  return new Uint8Array(await crypto.subtle.sign('HMAC', imported, data));
}

function concat(...parts: Uint8Array[]): Uint8Array<ArrayBuffer> {
  const output = new Uint8Array(parts.reduce((total, part) => total + part.length, 0));
  let offset = 0;
  for (const part of parts) { output.set(part, offset); offset += part.length; }
  return output;
}

export function encode(bytes: Uint8Array): string {
  let text = '';
  for (const byte of bytes) text += String.fromCharCode(byte);
  return btoa(text).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export function decode(value: string): Uint8Array<ArrayBuffer> | null {
  if (typeof value !== 'string' || value.length > 4096 || !B64URL.test(value.replace(/=+$/, ''))) return null;
  try {
    const clean = value.replace(/=+$/, '');
    const text = atob(clean.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - (clean.length % 4)) % 4));
    const bytes = new Uint8Array(text.length);
    for (let index = 0; index < text.length; index++) bytes[index] = text.charCodeAt(index);
    return bytes;
  } catch {
    return null;
  }
}
