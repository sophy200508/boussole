import { z } from 'zod';
const pkg = z.string().max(160).regex(/^[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+$/);
const revision = z.number().int().min(1).max(2147483647);
const calls = z.object({ enabled: z.boolean(), numbers: z.array(z.string().regex(/^\+?[0-9]{8,15}$/)).max(100) }).strict();
const apps = z.object({ enabled: z.boolean(), blockedPackages: z.array(pkg).max(200) }).strict();
export const POLICY_V1 = 'boussole-device-policy-v1', POLICY_V2 = 'boussole-device-policy-v2';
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
export const devicePolicySchema = z.object({ format: z.literal(POLICY_V2), revision, calls, apps, screenTime: screenTimeSchema }).strict();
export type DevicePolicy = z.infer<typeof devicePolicySchema>;

export const screenTimeStates = ['off', 'active', 'partial', 'inactive'] as const;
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
}).strict();
export const installedAppsSchema = z.array(z.object({ packageName: pkg, label: z.string().min(1).max(100) }).strict()).max(300);
export type DeviceStatus = z.infer<typeof deviceStatusSchema>;
export type LinkedDevice = {
  id: string; childId: string; deviceId: string | null; deviceLabel: string; createdAt: number;
  lastSeenAt: number | null; lastReportAt: number | null; appliedRevision: number; policyRevision: number;
  policy: DevicePolicy; status: Partial<DeviceStatus>; apps: z.infer<typeof installedAppsSchema>;
  paired: boolean; revoked: boolean;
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
export function supportsScreenTime(appVersion: string | undefined) {
  const match = /^(\d{1,4})\.(\d{1,4})(?:\.|$)/.exec(appVersion ?? ''); if (!match) return false;
  return Number(match[1]) > 0 || Number(match[2]) >= 3;
}
/** Vrai si des règles de durée nécessitent l’accès aux statistiques d’usage sur le Samsung (un jour à 0 minute ou sans limite n’exige aucun comptage). */
export function needsUsageAccess(screenTime: ScreenTime) { return screenTime.enabled && (screenTime.appLimits.length > 0 || screenTime.dailyMinutes.some(minutes => minutes > 0 && minutes < UNLIMITED_MINUTES)); }
