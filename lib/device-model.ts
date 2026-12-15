import { z } from 'zod';
const pkg = z.string().max(160).regex(/^[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+$/);
const revision = z.number().int().min(1).max(2147483647);
const calls = z.object({ enabled: z.boolean(), numbers: z.array(z.string().regex(/^\+?[0-9]{8,15}$/)).max(100) }).strict();
const apps = z.object({ enabled: z.boolean(), blockedPackages: z.array(pkg).max(200) }).strict();
export const POLICY_V1 = 'boussole-device-policy-v1', POLICY_V2 = 'boussole-device-policy-v2';
/** Format envoyé aux applications Android 0.6.0 et suivantes : v2 + réglage de la localisation (toujours présent). */
export const POLICY_V3 = 'boussole-device-policy-v3';
/** Format envoyé aux applications Android 0.7.0 et suivantes : v3 + dernière réponse du parent sur le temps en plus (toujours présente, null si aucune). */
export const POLICY_V4 = 'boussole-device-policy-v4';
/** Format compris par l’application Android 0.2.x : appels et applications bloquées, sans limites horaires. */
export const devicePolicyV1Schema = z.object({ format: z.literal(POLICY_V1), revision, calls, apps }).strict();
export type DevicePolicyV1 = z.infer<typeof devicePolicyV1Schema>;

export const UNLIMITED_MINUTES = 1440, MAX_PAUSE_UNTIL = 4102444800000;
export function validTimezone(value: string) { try { new Intl.DateTimeFormat('en-US', { timeZone: value }); return true; } catch { return false; } }
export const timezoneSchema = z.string().min(1).max(64).regex(/^(?:UTC|[A-Za-z_]+(?:\/[A-Za-z0-9_+-]+){1,2})$/).refine(validTimezone);
const minuteRange = z.object({ start: z.number().int().min(0).max(1439), end: z.number().int().min(1).max(1440) }).strict().refine(range => range.start < range.end);
/**
 * Limites horaires (Android 0.3.0 et suivants). Jours indexés à partir du lundi (0) ; minutes depuis minuit dans `timezone`.
 * `dailyMinutes` : 1440 = pas de durée maximale, 0 = aucun temps ce jour-là. `allowedRanges` : liste vide = pas de restriction horaire ce jour-là.
 * `pauseUntil` (millisecondes Unix, 0 = aucune) s’applique même si `enabled` est faux. `alwaysAllowed` échappe à la durée générale, aux plages et à la pause.
 */
export const screenTimeSchema = z.object({
  enabled: z.boolean(),
  timezone: timezoneSchema,
  dailyMinutes: z.array(z.number().int().min(0).max(UNLIMITED_MINUTES)).length(7),
  allowedRanges: z.array(z.array(minuteRange).max(4)).length(7),
  appLimits: z.array(z.object({ packageName: pkg, minutes: z.number().int().min(1).max(UNLIMITED_MINUTES) }).strict()).max(50),
  alwaysAllowed: z.array(pkg).max(50),
  pauseUntil: z.number().int().min(0).max(MAX_PAUSE_UNTIL),
}).strict().superRefine((value, context) => {
  const limited = value.appLimits.map(item => item.packageName);
  if (new Set(limited).size !== limited.length) context.addIssue({ code: z.ZodIssueCode.custom, message: 'Application limitée en double', path: ['appLimits'] });
  if (new Set(value.alwaysAllowed).size !== value.alwaysAllowed.length) context.addIssue({ code: z.ZodIssueCode.custom, message: 'Application autorisée en double', path: ['alwaysAllowed'] });
  if (value.alwaysAllowed.some(name => limited.includes(name))) context.addIssue({ code: z.ZodIssueCode.custom, message: 'Une application ne peut pas être à la fois limitée et toujours autorisée', path: ['alwaysAllowed'] });
});
export type ScreenTime = z.infer<typeof screenTimeSchema>;
/** 0.6 : localisation (dernière position seule, sans historique). Absent des règles enregistrées avant la 0.6 = désactivée. */
const locationRule = z.object({ enabled: z.boolean() }).strict();
/** Durée la plus longue qu’un enfant peut demander ou qu’un parent peut accorder en une fois (minutes). */
export const EXTRA_TIME_MIN = 5, EXTRA_TIME_MAX = 240;
/** Une demande, une réponse, n’est plus prise en compte après ce délai (le Samsung ignore un accord plus ancien). */
export const EXTRA_TIME_EXPIRY_MS = 3 * 3600_000;
const uuid = z.string().uuid();
/**
 * 0.7 : dernière réponse du parent sur le temps en plus. Une réponse nouvelle (nouvel id) est appliquée une seule fois par le Samsung :
 * « granted » ouvre, à partir de sa réception sur le Samsung, une période de `minutes` pendant laquelle les plages horaires, la durée par jour et
 * la durée par application ne bloquent plus. La pause immédiate et les applications bloquées restent bloquées. `requestId` : demande de l’enfant
 * à laquelle elle répond (null : temps donné sans demande).
 */
export const extraTimeSchema = z.object({
  id: uuid, decision: z.enum(['granted', 'refused']), minutes: z.number().int().min(0).max(EXTRA_TIME_MAX), requestId: uuid.nullable(), decidedAt: z.number().int().min(0).max(MAX_PAUSE_UNTIL),
}).strict().refine(value => value.decision === 'granted' ? value.minutes >= EXTRA_TIME_MIN : value.minutes === 0 && value.requestId !== null, 'Réponse incohérente');
export type ExtraTime = z.infer<typeof extraTimeSchema>;
export const devicePolicySchema = z.object({ format: z.literal(POLICY_V2), revision, calls, apps, screenTime: screenTimeSchema, location: locationRule.optional(), extraTime: extraTimeSchema.optional() }).strict();
export type DevicePolicy = z.infer<typeof devicePolicySchema>;
export type DevicePolicyV3 = Omit<DevicePolicy, 'format' | 'location' | 'extraTime'> & { format: typeof POLICY_V3; location: { enabled: boolean } };
export type DevicePolicyV4 = Omit<DevicePolicyV3, 'format'> & { format: typeof POLICY_V4; extraTime: ExtraTime | null };

export const screenTimeStates = ['off', 'active', 'partial', 'inactive'] as const;
/** 0.5.0 : protection contre la désinstallation (application d’administration de l’appareil sans politique). « removed » = retirée sur l’appareil sans passer par le code parent. */
export const uninstallProtectionStates = ['off', 'active', 'removed'] as const;
/**
 * 0.6.0 : état de la localisation sur le Samsung. ok = position obtenue à cette synchronisation ; off = localisation du téléphone coupée ;
 * denied = autorisation refusée ; background = « Toujours autoriser » ou position précise manquante ; unavailable = aucune position obtenue à temps.
 * Coordonnées, précision et heure vont ensemble : dernier relevé réussi, gardé sur le Samsung tant que le parent laisse la localisation activée.
 */
export const locationStates = ['ok', 'off', 'denied', 'background', 'unavailable'] as const;
export const deviceLocationSchema = z.object({
  state: z.enum(locationStates),
  latitude: z.number().min(-90).max(90).optional(),
  longitude: z.number().min(-180).max(180).optional(),
  accuracyMeters: z.number().int().min(0).max(100000).optional(),
  capturedAt: z.number().int().min(0).max(MAX_PAUSE_UNTIL).optional(),
}).strict().superRefine((value, context) => {
  const present = [value.latitude, value.longitude, value.accuracyMeters, value.capturedAt].filter(item => item !== undefined).length;
  if (present !== 0 && present !== 4) context.addIssue({ code: z.ZodIssueCode.custom, message: 'Position incomplète' });
  if (value.state === 'ok' && present === 0) context.addIssue({ code: z.ZodIssueCode.custom, message: 'Position manquante' });
});
export type DeviceLocation = z.infer<typeof deviceLocationSchema>;
/** Raison de la pause au moment de la demande : plage horaire, durée par jour, durée de l’application. */
export const timeRequestReasons = ['schedule', 'daily', 'app'] as const;
export const timeRequestSchema = z.object({
  id: uuid, minutes: z.number().int().min(EXTRA_TIME_MIN).max(EXTRA_TIME_MAX), reason: z.enum(timeRequestReasons),
  appLabel: z.string().min(1).max(100).optional(), requestedAt: z.number().int().min(0).max(MAX_PAUSE_UNTIL),
}).strict();
export type TimeRequest = z.infer<typeof timeRequestSchema>;
export const deviceStatusSchema = z.object({
  appVersion: z.string().max(30), lastPolicyRevision: z.number().int().min(0).max(2147483647),
  callIncomingRole: z.boolean(), callOutgoingRole: z.boolean(), contactsPermission: z.boolean(), notifications: z.boolean(),
  accessibilityEnabled: z.boolean().optional(),
  // Champs ajoutés par l’application 0.3.0. Absents des versions précédentes.
  usageAccess: z.boolean().optional(),
  deviceTimezone: z.string().min(1).max(64).optional(),
  screenTimeState: z.enum(screenTimeStates).optional(),
  screenTimeMinutesToday: z.number().int().min(0).max(1440).optional(),
  screenTimeDate: z.string().regex(/^\d{4}-\d{2}-\d{2}$/).optional(),
  // Champ ajouté par l’application 0.5.0. Absent des versions précédentes.
  uninstallProtection: z.enum(uninstallProtectionStates).optional(),
  // Champ ajouté par l’application 0.6.0, envoyé seulement si le parent a activé la localisation.
  location: deviceLocationSchema.optional(),
  // Champs ajoutés par l’application 0.7.0. timeRequest : demande de temps en plus en attente (moins de 3 h), faite par l’enfant depuis l’écran
  // de pause. extraTimeUntil : fin (heure du Samsung) du temps en plus en cours, absent s’il n’y en a pas.
  timeRequest: timeRequestSchema.optional(),
  extraTimeUntil: z.number().int().min(0).max(MAX_PAUSE_UNTIL).optional(),
}).strict();
export const installedAppsSchema = z.array(z.object({ packageName: pkg, label: z.string().min(1).max(100) }).strict()).max(300);
export type DeviceStatus = z.infer<typeof deviceStatusSchema>;
export type LinkedDevice = {
  id: string; childId: string; deviceId: string | null; deviceLabel: string; createdAt: number;
  lastSeenAt: number | null; lastReportAt: number | null; appliedRevision: number; policyRevision: number;
  policy: DevicePolicy; status: Partial<DeviceStatus>; apps: z.infer<typeof installedAppsSchema>;
  paired: boolean; revoked: boolean; pairExpiresAt: number | null;
};
export function defaultScreenTime(timezone = 'Europe/Paris'): ScreenTime {
  return { enabled: false, timezone, dailyMinutes: Array.from({ length: 7 }, () => UNLIMITED_MINUTES), allowedRanges: Array.from({ length: 7 }, () => []), appLimits: [], alwaysAllowed: [], pauseUntil: 0 };
}
/** `timezone` : fuseau du profil enfant, s’il est valide ; sinon Europe/Paris. */
export function defaultDevicePolicy(timezone?: unknown): DevicePolicy {
  const zone = timezoneSchema.safeParse(timezone);
  return { format: POLICY_V2, revision: 1, calls: { enabled: false, numbers: [] }, apps: { enabled: false, blockedPackages: [] }, screenTime: defaultScreenTime(zone.success ? zone.data : undefined) };
}
/** Lit une politique enregistrée. Les lignes créées par la version 0.2 (format v1) sont complétées par des limites horaires désactivées. */
export function readDevicePolicy(raw: unknown): DevicePolicy {
  const current = devicePolicySchema.safeParse(raw); if (current.success) return current.data;
  const legacy = devicePolicyV1Schema.parse(raw);
  return { format: POLICY_V2, revision: legacy.revision, calls: legacy.calls, apps: legacy.apps, screenTime: defaultScreenTime() };
}
/** Sous-ensemble transmis aux applications 0.2.x et lors de l’association : mêmes règles, même révision, sans limites horaires. */
export function toLegacyPolicy(policy: DevicePolicy): DevicePolicyV1 { return { format: POLICY_V1, revision: policy.revision, calls: policy.calls, apps: policy.apps }; }
/** Les limites horaires sont comprises à partir de l’application Android 0.3.0. */
export function supportsScreenTime(appVersion: string | undefined) { return atLeast(appVersion, 3); }
/** La localisation est comprise à partir de l’application Android 0.6.0. */
export function supportsLocation(appVersion: string | undefined) { return atLeast(appVersion, 6); }
/** La demande de temps en plus est comprise à partir de l’application Android 0.7.0. */
export function supportsExtraTime(appVersion: string | undefined) { return atLeast(appVersion, 7); }
function atLeast(appVersion: string | undefined, minor: number) {
  const match = /^(\d{1,4})\.(\d{1,4})(?:\.|$)/.exec(appVersion ?? ''); if (!match) return false;
  return Number(match[1]) > 0 || Number(match[2]) >= minor;
}
/** Règles transmises à une application selon sa version : v4 (0.7 et suivantes), v3 sans temps en plus (0.6), v2 sans localisation (0.3 à 0.5), v1 (0.2). */
export function policyForApp(policy: DevicePolicy, appVersion: string | undefined): DevicePolicyV4 | DevicePolicyV3 | DevicePolicy | DevicePolicyV1 {
  const { location, extraTime, ...rest } = policy;
  if (supportsExtraTime(appVersion)) return { ...rest, format: POLICY_V4, location: { enabled: location?.enabled ?? false }, extraTime: extraTime ?? null };
  if (supportsLocation(appVersion)) return { ...rest, format: POLICY_V3, location: { enabled: location?.enabled ?? false } };
  return supportsScreenTime(appVersion) ? rest : toLegacyPolicy(policy);
}
/** La position n’est montrée au parent que tant que la localisation est activée (l’état enregistré peut dater d’avant la désactivation). */
export function visibleStatus(policy: DevicePolicy, status: Partial<DeviceStatus>): Partial<DeviceStatus> {
  if (policy.location?.enabled || status.location === undefined) return status;
  const { location: _hidden, ...rest } = status; return rest;
}
/**
 * Demande de temps en plus encore sans réponse : présente dans le dernier état reçu, de moins de 3 h (horloge du Samsung, tolérance de 10 min
 * dans l’autre sens), et à laquelle la dernière réponse enregistrée ne répond pas.
 */
export function pendingTimeRequest(d: Pick<LinkedDevice, 'status' | 'policy'>, now: number): TimeRequest | null {
  const request = d.status.timeRequest; if (!request) return null;
  if (d.policy.extraTime?.requestId === request.id) return null;
  return request.requestedAt > now - EXTRA_TIME_EXPIRY_MS && request.requestedAt < now + 600_000 ? request : null;
}
/** Vrai si des règles de durée nécessitent l’accès aux statistiques d’usage sur le Samsung (un jour à 0 minute ou sans limite n’exige aucun comptage). */
/** Reprend sur un appareil Android les durées quotidiennes d’un profil enfant (réglées pour le navigateur) et active les limites horaires. Plages, règles par application, fuseau et pause restent inchangés. */
export function screenTimeFromProfile(screenTime: ScreenTime, dailyMinutes: readonly number[]): ScreenTime {
  if (dailyMinutes.length !== 7) return screenTime;
  return { ...screenTime, enabled: true, dailyMinutes: dailyMinutes.map(minutes => Number.isInteger(minutes) ? Math.min(UNLIMITED_MINUTES, Math.max(0, minutes)) : UNLIMITED_MINUTES) };
}
/** Silence au-delà duquel le tableau de bord signale l’appareil (orange), puis l’alerte en rouge. La synchronisation n’est pas garantie toutes les 15 minutes. */
export const SILENCE_WARNING_MS = 4 * 3600_000, SILENCE_ALERT_MS = 24 * 3600_000;
export type DeviceWarning = { level: 'red' | 'orange'; title: string; detail: string };
function elapsed(ms: number) {
  const hours = Math.floor(ms / 3600_000); if (hours < 48) return hours + ' h';
  return Math.floor(hours / 24) + ' jours';
}
/** Signalements affichés sur la carte d’un Samsung associé : silence prolongé, protection retirée, accès nécessaires aux règles en vigueur. */
export function deviceWarnings(d: Pick<LinkedDevice, 'lastSeenAt' | 'status' | 'policy' | 'paired' | 'revoked'>, now: number): DeviceWarning[] {
  const out: DeviceWarning[] = []; if (!d.paired || d.revoked) return out;
  if (d.lastSeenAt) {
    const silence = now - d.lastSeenAt;
    if (silence >= SILENCE_WARNING_MS) out.push({ level: silence >= SILENCE_ALERT_MS ? 'red' : 'orange', title: 'Aucune nouvelle de ce Samsung depuis ' + elapsed(silence),
      detail: 'Causes possibles : téléphone éteint, sans réseau ou en veille prolongée, notifications de Boussole désactivées, synchronisation mise en pause, ou Boussole désinstallée. Le tableau de bord ne peut pas faire la différence : vérifiez sur le téléphone.' });
  }
  if (d.status.uninstallProtection === 'removed') out.push({ level: 'red', title: 'Protection contre la désinstallation retirée sur le Samsung',
    detail: 'Elle a été retirée dans les paramètres Android, sans passer par votre code : Boussole peut maintenant être désinstallée. Pour la rétablir : Boussole > Accès et réglages parent > Protection contre la désinstallation.' });
  const needsAccessibility = d.policy.apps.enabled || d.policy.screenTime.enabled || d.policy.screenTime.pauseUntil > now;
  if (needsAccessibility && d.status.accessibilityEnabled === false) out.push({ level: 'orange', title: 'Accessibilité de Boussole désactivée sur le Samsung',
    detail: 'Le blocage des applications et les limites horaires ne s’appliquent pas tant que Boussole n’est pas réactivé dans Paramètres > Accessibilité.' });
  if (supportsScreenTime(d.status.appVersion) && needsUsageAccess(d.policy.screenTime) && d.status.usageAccess === false) out.push({ level: 'orange', title: 'Statistiques d’usage non autorisées sur le Samsung',
    detail: 'Les durées (par jour et par application) ne peuvent pas être comptées ; seules les plages horaires et la pause s’appliquent.' });
  if (d.policy.location?.enabled) {
    const location = d.status.location;
    if (d.status.appVersion && !supportsLocation(d.status.appVersion)) out.push({ level: 'orange', title: 'Localisation : Boussole 0.6 nécessaire sur le Samsung',
      detail: 'La version installée (' + d.status.appVersion + ') ne transmet pas de position. Installez l’application 0.6.0 par-dessus, sans désinstaller.' });
    else if (location?.state === 'denied' || location?.state === 'background') out.push({ level: 'orange', title: 'Localisation non autorisée sur le Samsung',
      detail: location.state === 'denied' ? 'L’autorisation de localisation a été refusée à Boussole. Sur le Samsung : Boussole > « Autoriser la localisation ».' : 'Boussole n’a pas l’autorisation « Toujours autoriser » (ou la position précise) : la position ne peut pas être relevée pendant les synchronisations automatiques. Sur le Samsung : Paramètres > Applications > Boussole > Autorisations > Position > Toujours autoriser, et « Utiliser la position exacte ».' });
    else if (location?.state === 'off') out.push({ level: 'orange', title: 'Localisation coupée sur le Samsung',
      detail: 'La position du téléphone est désactivée dans les réglages rapides d’Android : aucune nouvelle position ne peut être relevée.' });
    else if (location?.state === 'unavailable') out.push({ level: 'orange', title: 'Position non obtenue à la dernière synchronisation',
      detail: 'Le Samsung n’a pas trouvé sa position à temps (intérieur, mode économie d’énergie, pas de signal). La dernière position connue reste affichée avec son heure.' });
  }
  return out;
}
export function needsUsageAccess(screenTime: ScreenTime) { return screenTime.enabled && (screenTime.appLimits.length > 0 || screenTime.dailyMinutes.some(minutes => minutes > 0 && minutes < UNLIMITED_MINUTES)); }
