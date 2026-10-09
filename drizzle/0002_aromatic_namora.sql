CREATE TABLE `android_cleanup` (
	`object_key` text PRIMARY KEY NOT NULL,
	`owner_id` text NOT NULL,
	`child_id` text NOT NULL,
	`created_at` integer NOT NULL,
	`retired` integer DEFAULT 0 NOT NULL
);
--> statement-breakpoint
CREATE INDEX `idx_android_cleanup_family` ON `android_cleanup` (`owner_id`,`child_id`);