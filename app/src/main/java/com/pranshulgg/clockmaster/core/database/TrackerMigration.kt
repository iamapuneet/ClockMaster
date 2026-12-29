package com.pranshulgg.clockmaster.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `usage_summaries` (
                `id` TEXT NOT NULL,
                `dateKey` TEXT NOT NULL,
                `packageName` TEXT NOT NULL,
                `displayName` TEXT NOT NULL,
                `totalUsageSeconds` INTEGER NOT NULL,
                `sessionCount` INTEGER NOT NULL,
                `isBrowser` INTEGER NOT NULL,
                `lastUsedEpochMs` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_usage_summaries_dateKey_packageName` ON `usage_summaries` (`dateKey`, `packageName`)"
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `usage_sessions` (
                `id` TEXT NOT NULL,
                `dateKey` TEXT NOT NULL,
                `packageName` TEXT NOT NULL,
                `displayName` TEXT NOT NULL,
                `startEpochMs` INTEGER NOT NULL,
                `endEpochMs` INTEGER NOT NULL,
                `durationSeconds` INTEGER NOT NULL,
                `isBrowser` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_usage_sessions_dateKey` ON `usage_sessions` (`dateKey`)"
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `browser_visits` (
                `id` TEXT NOT NULL,
                `dateKey` TEXT NOT NULL,
                `browserPackage` TEXT NOT NULL,
                `browserName` TEXT NOT NULL,
                `url` TEXT NOT NULL,
                `domain` TEXT NOT NULL,
                `visitedAtEpochMs` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_browser_visits_dateKey` ON `browser_visits` (`dateKey`)"
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `installed_apps` (
                `packageName` TEXT NOT NULL,
                `displayName` TEXT NOT NULL,
                `versionName` TEXT NOT NULL,
                `isSystemApp` INTEGER NOT NULL,
                `isBrowser` INTEGER NOT NULL,
                `status` TEXT NOT NULL,
                `firstSeenEpochMs` INTEGER NOT NULL,
                `lastSeenEpochMs` INTEGER NOT NULL,
                PRIMARY KEY(`packageName`)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `audit_logs` (
                `id` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `detail` TEXT NOT NULL,
                `severity` TEXT NOT NULL,
                `category` TEXT NOT NULL,
                `createdAtEpochMs` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `deletion_events` (
                `id` TEXT NOT NULL,
                `targetType` TEXT NOT NULL,
                `targetId` TEXT NOT NULL,
                `label` TEXT NOT NULL,
                `deletedAtEpochMs` INTEGER NOT NULL,
                `recoverableUntilEpochMs` INTEGER NOT NULL,
                `restored` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `backup_snapshots` (
                `id` TEXT NOT NULL,
                `label` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `recordCount` INTEGER NOT NULL,
                `sizeBytes` INTEGER NOT NULL,
                `checksum` TEXT NOT NULL,
                `createdAtEpochMs` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
    }
}
