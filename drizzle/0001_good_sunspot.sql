CREATE TABLE `device_rate_limits` (
	`key` text PRIMARY KEY NOT NULL,
	`window_start` integer NOT NULL,
	`hits` integer NOT NULL
);
--> statement-breakpoint
CREATE TABLE `linked_devices` (
	`id` text PRIMARY KEY NOT NULL,
	`owner_id` text NOT NULL,
	`child_id` text NOT NULL,
	`device_id` text,
	`device_label` text DEFAULT 'Samsung à associer' NOT NULL,
	`token_hash` text,
	`pair_hash` text,
	`pair_expires_at` integer NOT NULL,
	`created_at` integer NOT NULL,
	`last_seen_at` integer,
	`last_report_at` integer,
	`applied_revision` integer DEFAULT 0 NOT NULL,
	`policy_revision` integer DEFAULT 1 NOT NULL,
	`policy` text NOT NULL,
	`status` text DEFAULT '{}' NOT NULL,
	`apps` text DEFAULT '[]' NOT NULL,
	`revoked_at` integer,
	FOREIGN KEY (`child_id`) REFERENCES `children`(`id`) ON UPDATE no action ON DELETE cascade
);
--> statement-breakpoint
CREATE INDEX `idx_linked_devices_owner_child` ON `linked_devices` (`owner_id`,`child_id`);--> statement-breakpoint
CREATE INDEX `idx_linked_devices_token` ON `linked_devices` (`token_hash`);--> statement-breakpoint
CREATE INDEX `idx_linked_devices_pair` ON `linked_devices` (`pair_hash`);