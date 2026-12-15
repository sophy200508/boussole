import { index, integer, sqliteTable, text, uniqueIndex } from 'drizzle-orm/sqlite-core';
export const children = sqliteTable('children', {
  id: text('id').primaryKey(), ownerId: text('owner_id').notNull(),
  revision: integer('revision').notNull().default(1), data: text('data').notNull(),
  updatedAt: text('updated_at').notNull(),
}, t => [index('idx_children_owner').on(t.ownerId)]);
export const reports = sqliteTable('reports', {
  id: text('id').primaryKey(), ownerId: text('owner_id').notNull(),
  childId: text('child_id').notNull().references(() => children.id, { onDelete: 'cascade' }),
  deviceId: text('device_id').notNull(), generatedAt: text('generated_at').notNull(), data: text('data').notNull(),
}, t => [index('idx_reports_owner_child').on(t.ownerId, t.childId)]);
export const linkedDevices = sqliteTable('linked_devices', {
  id: text('id').primaryKey(), ownerId: text('owner_id').notNull(),
  childId: text('child_id').notNull().references(() => children.id, { onDelete: 'cascade' }),
  deviceId: text('device_id'), deviceLabel: text('device_label').notNull().default('Samsung à associer'),
  tokenHash: text('token_hash'), pairHash: text('pair_hash'), pairExpiresAt: integer('pair_expires_at').notNull(),
  createdAt: integer('created_at').notNull(), lastSeenAt: integer('last_seen_at'),
  lastReportAt: integer('last_report_at'), appliedRevision: integer('applied_revision').notNull().default(0),
  policyRevision: integer('policy_revision').notNull().default(1), policy: text('policy').notNull(),
  status: text('status').notNull().default('{}'), apps: text('apps').notNull().default('[]'),
  revokedAt: integer('revoked_at'),
}, t => [index('idx_linked_devices_owner_child').on(t.ownerId, t.childId), uniqueIndex('idx_linked_devices_token').on(t.tokenHash), index('idx_linked_devices_pair').on(t.pairHash)]);
export const deviceRateLimits = sqliteTable('device_rate_limits', {
  key: text('key').primaryKey(), windowStart: integer('window_start').notNull(), hits: integer('hits').notNull(),
});
export const androidCleanup = sqliteTable('android_cleanup', {
  objectKey: text('object_key').primaryKey(), ownerId: text('owner_id').notNull(), childId: text('child_id').notNull(),
  createdAt: integer('created_at').notNull(), retired: integer('retired').notNull().default(0),
}, t => [index('idx_android_cleanup_family').on(t.ownerId, t.childId)]);
// Notifications du parent (0.8) : un abonnement Web Push par navigateur (iPhone, ordinateur…).
export const pushSubscriptions = sqliteTable('push_subscriptions', {
  id: text('id').primaryKey(), ownerId: text('owner_id').notNull(), endpoint: text('endpoint').notNull(),
  p256dh: text('p256dh').notNull(), auth: text('auth').notNull(), label: text('label').notNull(),
  createdAt: integer('created_at').notNull(), lastSuccessAt: integer('last_success_at'), lastFailureAt: integer('last_failure_at'),
}, t => [uniqueIndex('idx_push_subscriptions_endpoint').on(t.endpoint), index('idx_push_subscriptions_owner').on(t.ownerId)]);
// Une seule notification par demande de temps, même si l'appareil renvoie la demande à chaque synchronisation.
export const pushSent = sqliteTable('push_sent', {
  requestId: text('request_id').primaryKey(), sentAt: integer('sent_at').notNull(),
});
