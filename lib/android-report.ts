import { z } from 'zod';

export const MAX_ANDROID_BYTES = 4 * 1024 * 1024;
export const MAX_ENCRYPTED_BYTES = MAX_ANDROID_BYTES + 68;
const day = 86_400_000;
function validText(value: string) {
  for (let i = 0; i < value.length; i++) {
    const code = value.charCodeAt(i);
    if ((code < 32 && ![9, 10, 13].includes(code)) || code === 127) return false;
    if (code >= 0xd800 && code <= 0xdbff) {
      const next = value.charCodeAt(++i);
      if (!(next >= 0xdc00 && next <= 0xdfff)) return false;
    } else if (code >= 0xdc00 && code <= 0xdfff) return false;
  }
  return true;
}
const text = (max: number, min = 0) => z.string().min(min).max(max).refine(validText, 'Texte invalide.');
const timestamp = z.number().int().min(1577836800000).max(4102444800000);
const eventTimestamp = z.number().int().nonnegative().max(4102444800000);
const uuid = z.string().uuid().regex(/^[0-9a-f-]+$/);
const recordId = z.string().regex(/^\d{1,32}$/);
// Détail par application (application Android 0.4.0 et suivantes) : une ligne par application et par jour
// calendaire de l’appareil, pour « appsDay » et les 6 jours précédents. Durées estimées par Android.
const dayKey = z.string().regex(/^\d{4}-\d{2}-\d{2}$/);
const appUsageRow = z.object({
  packageName: z.string().max(160).regex(/^[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+$/),
  label: text(100, 1).refine(value => value.trim().length > 0, 'Nom invalide.'),
  day: dayKey,
  foregroundMs: z.number().int().min(60_000).max(86_400_000),
}).strict();
export const APP_USAGE_DAYS = 7;
/** Numéro du jour (jours depuis 1970) d’une date « AAAA-MM-JJ » réelle, sinon null. */
export function dayNumber(value: string): number | null {
  const [y, m, d] = value.split('-').map(Number);
  const at = Date.UTC(y, m - 1, d);
  const date = new Date(at);
  if (!Number.isFinite(at) || date.getUTCFullYear() !== y || date.getUTCMonth() !== m - 1 || date.getUTCDate() !== d) return null;
  return at / 86_400_000;
}
export const androidReportSchema = z.object({
  format: z.literal('boussole-android-v1'),
  generatedAt: timestamp,
  childId: uuid,
  childName: text(80, 1),
  deviceId: uuid,
  deviceLabel: text(160, 1),
  calls: z.array(z.object({ id: recordId, number: text(200), at: eventTimestamp, durationSeconds: z.number().int().min(0).max(604800), type: z.literal('outgoing') }).strict()).max(1000),
  sms: z.array(z.object({ id: recordId, number: text(200), at: eventTimestamp, body: text(10000), type: z.enum(['inbox', 'sent']), bodyTruncated: z.boolean() }).strict()).max(1000),
  capabilities: z.object({ calls: z.boolean(), sms: z.boolean(), usage: z.boolean() }).strict(),
  availability: z.object({ calls: text(500, 1), sms: text(500, 1), usage: text(500, 1) }).strict(),
  truncated: z.object({ calls: z.boolean(), sms: z.boolean(), smsText: z.boolean() }).strict(),
  windowDays: z.object({ calls: z.literal(30), sms: z.literal(30), usage: z.literal(7) }).strict(),
  usage: z.object({
    youtubeForegroundMs: z.number().int().min(0).max(604800000), videoHistoryAvailable: z.literal(false),
    appsDay: dayKey.optional(), apps: z.array(appUsageRow).max(50 * APP_USAGE_DAYS).optional(),
  }).strict(),
}).strict().superRefine((r, ctx) => {
  const issue = () => ctx.addIssue({ code: z.ZodIssueCode.custom, message: 'Le rapport contient des données incohérentes.' });
  if ((!r.capabilities.calls && r.calls.length) || (!r.capabilities.sms && r.sms.length) || (!r.capabilities.usage && r.usage.youtubeForegroundMs)) issue();
  for (const records of [r.calls, r.sms]) {
    if (new Set(records.map(row => row.id)).size !== records.length) issue();
    if (records.some(row => row.at > r.generatedAt || row.at < r.generatedAt - 30 * day)) issue();
  }
  if (r.sms.reduce((n, row) => n + row.body.length, 0) > 600000) issue();
  if (r.sms.some(row => row.bodyTruncated) && !r.truncated.smsText) issue();
  // Les deux champs du détail par application vont ensemble ; les rapports plus anciens n’en ont aucun.
  const { appsDay, apps } = r.usage;
  if ((appsDay === undefined) !== (apps === undefined)) issue();
  else if (appsDay !== undefined && apps !== undefined) {
    const last = dayNumber(appsDay);
    // La date locale de l’appareil ne peut s’écarter de plus de deux jours de la date UTC du rapport.
    if (last === null || Math.abs(last - Math.floor(r.generatedAt / day)) > 2 || (!r.capabilities.usage && apps.length)) issue();
    else {
      const seen = new Set<string>();
      for (const row of apps) {
        const at = dayNumber(row.day), key = row.packageName + ' ' + row.day;
        if (at === null || at > last || last - at >= APP_USAGE_DAYS || seen.has(key)) { issue(); break; }
        seen.add(key);
      }
    }
  }
});
export type AndroidReport = z.infer<typeof androidReportSchema>;
export type AndroidSummary = {
  format: 'boussole-android-index-v1'; id: string; childId: string;
  deviceId: string; deviceLabel: string; generatedAt: string;
  callCount: number; smsCount: number;
};

// Reject oversized or excessively nested input before parsing its structure.
export function parseAndroidJSON(json: string): AndroidReport {
  if (new TextEncoder().encode(json).byteLength > MAX_ANDROID_BYTES) throw new Error('Rapport trop volumineux.');
  let depth = 0, quoted = false, escaped = false;
  for (const c of json) {
    if (quoted) { if (escaped) escaped = false; else if (c === '\\') escaped = true; else if (c === '"') quoted = false; }
    else if (c === '"') quoted = true;
    else if (c === '{' || c === '[') { if (++depth > 4) throw new Error('Structure du rapport invalide.'); }
    else if (c === '}' || c === ']') depth--;
  }
  const result = androidReportSchema.safeParse(JSON.parse(json));
  if (!result.success) throw new Error('Ce fichier ne contient pas un rapport Android Boussole valide.');
  return result.data;
}

export async function decryptAndroidReport(buffer: ArrayBuffer, password: string): Promise<AndroidReport> {
  if (!globalThis.crypto?.subtle) throw new Error('Ouvrez Boussole dans Safari avec une connexion sécurisée (HTTPS).');
  if (password.length < 12 || password.length > 1024) throw new Error('Le mot de passe du rapport comporte au moins 12 caractères.');
  if (buffer.byteLength < 68 || buffer.byteLength > MAX_ENCRYPTED_BYTES) throw new Error('Fichier .boussole incomplet ou trop volumineux (4 Mo maximum).');
  const header = new DataView(buffer);
  if (header.getUint32(0) !== 0x42534c52 || header.getUint32(4) !== 1 || header.getUint32(8) !== 210000 || header.getUint32(12) !== 16 || header.getUint32(16) !== 12 || header.getUint32(20) !== buffer.byteLength - 52) throw new Error('Format .boussole non reconnu. Exportez un nouveau rapport depuis l’application Android.');
  let plaintext: ArrayBuffer;
  try {
    const material = await crypto.subtle.importKey('raw', new TextEncoder().encode(password), 'PBKDF2', false, ['deriveKey']);
    const key = await crypto.subtle.deriveKey({ name: 'PBKDF2', salt: buffer.slice(24, 40), iterations: 210000, hash: 'SHA-256' }, material, { name: 'AES-GCM', length: 256 }, false, ['decrypt']);
    plaintext = await crypto.subtle.decrypt({ name: 'AES-GCM', iv: buffer.slice(40, 52), additionalData: buffer.slice(0, 52), tagLength: 128 }, key, buffer.slice(52));
  } catch { throw new Error('Mot de passe incorrect ou fichier endommagé. Vérifiez le mot de passe choisi lors de l’export.'); }
  try { return parseAndroidJSON(new TextDecoder('utf-8', { fatal: true }).decode(plaintext)); }
  finally { new Uint8Array(plaintext).fill(0); }
}
