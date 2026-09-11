import { index, integer, sqliteTable, text } from 'drizzle-orm/sqlite-core';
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
