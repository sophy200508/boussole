DROP INDEX `idx_linked_devices_token`;--> statement-breakpoint
CREATE UNIQUE INDEX `idx_linked_devices_token` ON `linked_devices` (`token_hash`);