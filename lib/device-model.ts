import { z } from 'zod';
const pkg = z.string().max(160).regex(/^[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+$/);
export const devicePolicySchema = z.object({
  format: z.literal('boussole-device-policy-v1'), revision: z.number().int().min(1).max(2147483647),
  calls: z.object({ enabled: z.boolean(), numbers: z.array(z.string().regex(/^\+?[0-9]{8,15}$/)).max(100) }).strict(),
  apps: z.object({ enabled: z.boolean(), blockedPackages: z.array(pkg).max(200) }).strict(),
}).strict();
export type DevicePolicy = z.infer<typeof devicePolicySchema>;
export const deviceStatusSchema = z.object({
  appVersion: z.string().max(30), lastPolicyRevision: z.number().int().min(0).max(2147483647),
  callIncomingRole: z.boolean(), callOutgoingRole: z.boolean(), contactsPermission: z.boolean(), notifications: z.boolean(),
  accessibilityEnabled: z.boolean().optional(),
}).strict();
export const installedAppsSchema = z.array(z.object({ packageName: pkg, label: z.string().min(1).max(100) }).strict()).max(300);
export type DeviceStatus = z.infer<typeof deviceStatusSchema>;
export type LinkedDevice = {
  id: string; childId: string; deviceId: string | null; deviceLabel: string; createdAt: number;
  lastSeenAt: number | null; lastReportAt: number | null; appliedRevision: number; policyRevision: number;
  policy: DevicePolicy; status: Partial<DeviceStatus>; apps: z.infer<typeof installedAppsSchema>;
  paired: boolean; revoked: boolean;
};
export function defaultDevicePolicy(): DevicePolicy { return { format: 'boussole-device-policy-v1', revision: 1, calls: { enabled: false, numbers: [] }, apps: { enabled: false, blockedPackages: [] } }; }
