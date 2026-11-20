// Identité parent fournie par Cloudflare Access (hébergement Cloudflare uniquement).
//
// Cloudflare Access place devant le service une page de connexion, puis ajoute à
// chaque requête un jeton signé dans l’en-tête « Cf-Access-Jwt-Assertion ».
// Ce module vérifie ce jeton (signature RS256, émetteur, audience, dates) avant
// de reconnaître un parent. Sans configuration ou sans jeton valide, il refuse.
//
// Module volontairement autonome (aucun import) pour être testé tel quel :
// node --experimental-strip-types --test tests/access-auth.test.mjs

const TOKEN_HEADER = 'cf-access-jwt-assertion';
const TEAM_HOST = /^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.cloudflareaccess\.com$/;
const AUDIENCE = /^[a-f0-9]{32,128}$/;
const TOKEN = /^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/;
const EMAIL = /^[^\s@]+@[^\s@]+$/;
const MAX_TOKEN_LENGTH = 16384;
const CLOCK_LEEWAY_SECONDS = 60;
const KEYS_LIFETIME_MS = 60 * 60 * 1000;
const KEYS_RETRY_MS = 60 * 1000;
const KEYS_FIRST_RETRY_MS = 5 * 1000;
const KEYS_TIMEOUT_MS = 5000;
const MAX_KEYS = 16;

export type AccessEnvironment = { ACCESS_TEAM_DOMAIN?: unknown; ACCESS_AUD?: unknown };
export type AccessSettings = { issuer: string; audience: string };
export type AccessIdentity = { ownerId: string; email: string };
export type AccessFailure =
  | 'not-configured'
  | 'missing-token'
  | 'malformed-token'
  | 'wrong-algorithm'
  | 'wrong-issuer'
  | 'wrong-audience'
  | 'expired'
  | 'not-yet-valid'
  | 'no-email'
  | 'keys-unavailable'
  | 'unknown-key'
  | 'bad-signature';
export type AccessOutcome = { ok: true; identity: AccessIdentity } | { ok: false; reason: AccessFailure };
export type AccessDependencies = {
  fetch?: (url: string, init?: RequestInit) => Promise<Response>;
  now?: () => number;
};
type HeaderReader = { get(name: string): string | null };
type KeySet = { keys: Map<string, CryptoKey>; loadedAt: number };

const keySets = new Map<string, KeySet>();
const lastAttempts = new Map<string, number>();

const fail = (reason: AccessFailure): AccessOutcome => ({ ok: false, reason });

/** Lit et valide les deux réglages ; `null` signifie « non configuré », donc accès refusé. */
export function accessSettings(environment: AccessEnvironment): AccessSettings | null {
  const domain = typeof environment.ACCESS_TEAM_DOMAIN === 'string'
    ? environment.ACCESS_TEAM_DOMAIN.trim().toLowerCase().replace(/^https:\/\//, '').replace(/\/+$/, '')
    : '';
  const audience = typeof environment.ACCESS_AUD === 'string' ? environment.ACCESS_AUD.trim().toLowerCase() : '';
  // Seul un domaine d’équipe Cloudflare Access est accepté comme source des clés.
  if (!TEAM_HOST.test(domain) || !AUDIENCE.test(audience)) return null;
  return { issuer: 'https://' + domain, audience };
}

/** Identité du parent pour une requête, ou la raison du refus. */
export async function accessIdentity(
  headers: HeaderReader,
  environment: AccessEnvironment,
  dependencies: AccessDependencies = {},
): Promise<AccessOutcome> {
  const settings = accessSettings(environment);
  if (!settings) return fail('not-configured');
  const token = headers.get(TOKEN_HEADER);
  if (!token) return fail('missing-token');
  return verifyAccessToken(token, settings, dependencies);
}

export async function verifyAccessToken(
  token: string,
  settings: AccessSettings,
  dependencies: AccessDependencies = {},
): Promise<AccessOutcome> {
  if (token.length > MAX_TOKEN_LENGTH || !TOKEN.test(token)) return fail('malformed-token');
  const [head, body, signature] = token.split('.');
  const header = decodeJson(head);
  const claims = decodeJson(body);
  const signed = decodeBytes(signature);
  if (!header || !claims || !signed) return fail('malformed-token');

  if (header.alg !== 'RS256' || typeof header.kid !== 'string' || !header.kid) return fail('wrong-algorithm');
  if (claims.iss !== settings.issuer) return fail('wrong-issuer');
  const audiences: unknown[] = Array.isArray(claims.aud) ? claims.aud : [claims.aud];
  if (!audiences.includes(settings.audience)) return fail('wrong-audience');

  const seconds = Math.floor(clock(dependencies) / 1000);
  if (typeof claims.exp !== 'number' || claims.exp <= seconds) return fail('expired');
  if (typeof claims.nbf === 'number' && claims.nbf - CLOCK_LEEWAY_SECONDS > seconds) return fail('not-yet-valid');
  if (typeof claims.iat === 'number' && claims.iat - CLOCK_LEEWAY_SECONDS > seconds) return fail('not-yet-valid');

  // Un jeton de service (sans personne derrière) n’a pas d’adresse : il n’ouvre pas l’espace parent.
  const email = typeof claims.email === 'string' ? claims.email.trim().toLowerCase() : '';
  if (!email || email.length > 320 || !EMAIL.test(email)) return fail('no-email');

  const key = await keyFor(settings.issuer, header.kid, dependencies);
  if (typeof key === 'string') return fail(key);
  let valid = false;
  try {
    valid = await crypto.subtle.verify('RSASSA-PKCS1-v1_5', key, signed, new TextEncoder().encode(head + '.' + body));
  } catch {
    valid = false;
  }
  if (!valid) return fail('bad-signature');

  // L’adresse vérifiée sert d’identité propriétaire : l’identifiant « sub » d’Access
  // change si la personne est retirée puis rajoutée à l’organisation.
  return { ok: true, identity: { ownerId: 'cf-access:' + email, email } };
}

/** Réservé aux tests : oublie les clés publiques mémorisées. */
export function resetAccessKeys(): void {
  keySets.clear();
  lastAttempts.clear();
}

function clock(dependencies: AccessDependencies): number {
  return dependencies.now ? dependencies.now() : Date.now();
}

async function keyFor(
  issuer: string,
  keyId: string,
  dependencies: AccessDependencies,
): Promise<CryptoKey | 'keys-unavailable' | 'unknown-key'> {
  const now = clock(dependencies);
  let set = keySets.get(issuer);
  const stale = !set || now - set.loadedAt > KEYS_LIFETIME_MS;
  const missing = !!set && !set.keys.has(keyId);
  const lastAttempt = lastAttempts.get(issuer);
  const wait = set ? KEYS_RETRY_MS : KEYS_FIRST_RETRY_MS;
  // Les clés tournent environ toutes les six semaines : on recharge quand la liste est
  // ancienne ou qu’un identifiant de clé est inconnu, sans jamais recharger en rafale.
  if ((stale || missing) && (lastAttempt === undefined || now - lastAttempt >= wait)) {
    set = (await loadKeys(issuer, now, dependencies)) ?? set;
  }
  if (!set) return 'keys-unavailable';
  return set.keys.get(keyId) ?? 'unknown-key';
}

async function loadKeys(issuer: string, now: number, dependencies: AccessDependencies): Promise<KeySet | null> {
  lastAttempts.set(issuer, now);
  try {
    const request = dependencies.fetch ?? ((url: string, init?: RequestInit) => fetch(url, init));
    const response = await request(issuer + '/cdn-cgi/access/certs', {
      headers: { accept: 'application/json' },
      redirect: 'manual',
      signal: AbortSignal.timeout(KEYS_TIMEOUT_MS),
    });
    if (response.status !== 200) return null;
    const document = (await response.json()) as { keys?: unknown };
    if (!Array.isArray(document.keys)) return null;
    const keys = new Map<string, CryptoKey>();
    for (const candidate of document.keys.slice(0, MAX_KEYS)) {
      const jwk = candidate as { kty?: unknown; kid?: unknown; n?: unknown; e?: unknown } | null;
      if (!jwk || jwk.kty !== 'RSA' || typeof jwk.kid !== 'string' || typeof jwk.n !== 'string' || typeof jwk.e !== 'string') continue;
      try {
        keys.set(jwk.kid, await crypto.subtle.importKey(
          'jwk',
          { kty: 'RSA', n: jwk.n, e: jwk.e, alg: 'RS256', ext: true },
          { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' },
          false,
          ['verify'],
        ));
      } catch {
        // Clé illisible : ignorée, les autres restent utilisables.
      }
    }
    if (!keys.size) return null;
    const set = { keys, loadedAt: now };
    keySets.set(issuer, set);
    return set;
  } catch {
    return null;
  }
}

function decodeBytes(value: string): Uint8Array<ArrayBuffer> | null {
  try {
    const text = atob(value.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - (value.length % 4)) % 4));
    const bytes = new Uint8Array(text.length);
    for (let index = 0; index < text.length; index++) bytes[index] = text.charCodeAt(index);
    return bytes;
  } catch {
    return null;
  }
}

function decodeJson(value: string): Record<string, unknown> | null {
  const bytes = decodeBytes(value);
  if (!bytes) return null;
  try {
    const parsed: unknown = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(bytes));
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? (parsed as Record<string, unknown>) : null;
  } catch {
    return null;
  }
}
