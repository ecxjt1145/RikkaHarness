package me.rerere.rikkahub.data.db.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 3.3.0-harness 的数据库升级。
 *
 * 旧 3.2.0-beta.3 的 workspaces 表里 ssh_config/shared_storage_path 使用
 * `TEXT DEFAULT NULL`，新版 Entity 生成的是 `TEXT`；message_node 的旧索引
 * 只有 conversation_id，新版本使用 (conversation_id, node_index)。
 *
 * 这里重建 workspaces 表并替换索引，保留所有用户数据。
 */
val Migration_34_35 = object : Migration(34, 35) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `workspaces_new` (
                `id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `root` TEXT NOT NULL,
                `shell_status` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `last_access_at` INTEGER,
                `tool_approvals` TEXT NOT NULL DEFAULT '{}',
                `shell_compatibility_mode` INTEGER NOT NULL DEFAULT 0,
                `type` TEXT NOT NULL DEFAULT 'LOCAL',
                `ssh_config` TEXT,
                `bind_mounts` TEXT NOT NULL DEFAULT '[]',
                `execution_mode` TEXT NOT NULL DEFAULT 'PROOT',
                `shared_storage_path` TEXT,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO `workspaces_new` (
                `id`, `name`, `root`, `shell_status`, `created_at`, `updated_at`,
                `last_access_at`, `tool_approvals`, `shell_compatibility_mode`, `type`,
                `ssh_config`, `bind_mounts`, `execution_mode`, `shared_storage_path`
            )
            SELECT
                `id`, `name`, `root`, `shell_status`, `created_at`, `updated_at`,
                `last_access_at`, `tool_approvals`, `shell_compatibility_mode`, `type`,
                `ssh_config`, `bind_mounts`, `execution_mode`, `shared_storage_path`
            FROM `workspaces`
            """.trimIndent()
        )
        db.execSQL("DROP TABLE `workspaces`")
        db.execSQL("ALTER TABLE `workspaces_new` RENAME TO `workspaces`")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_workspaces_root` ON `workspaces` (`root`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_workspaces_updated_at` ON `workspaces` (`updated_at`)")

        db.execSQL("DROP INDEX IF EXISTS `index_message_node_conversation_id`")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_message_node_conversation_id_node_index` " +
                "ON `message_node` (`conversation_id`, `node_index`)"
        )
    }
}
