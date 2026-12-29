package com.pranshulgg.clockmaster.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "usage_summaries",
    indices = [Index(value = ["dateKey", "packageName"], unique = true)]
)
data class UsageSummaryEntity(
    @PrimaryKey val id: String,
    val dateKey: String,
    val packageName: String,
    val displayName: String,
    val totalUsageSeconds: Int,
    val sessionCount: Int,
    val isBrowser: Boolean,
    val lastUsedEpochMs: Long
)

@Entity(
    tableName = "usage_sessions",
    indices = [Index(value = ["dateKey"])]
)
data class UsageSessionEntity(
    @PrimaryKey val id: String,
    val dateKey: String,
    val packageName: String,
    val displayName: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val durationSeconds: Int,
    val isBrowser: Boolean
)

@Entity(
    tableName = "browser_visits",
    indices = [Index(value = ["dateKey"])]
)
data class BrowserVisitEntity(
    @PrimaryKey val id: String,
    val dateKey: String,
    val browserPackage: String,
    val browserName: String,
    val url: String,
    val domain: String,
    val visitedAtEpochMs: Long
)

@Entity(tableName = "installed_apps")
data class InstalledAppEntity(
    @PrimaryKey val packageName: String,
    val displayName: String,
    val versionName: String,
    val isSystemApp: Boolean,
    val isBrowser: Boolean,
    val status: String, // installed, missing, reinstalled
    val firstSeenEpochMs: Long,
    val lastSeenEpochMs: Long
)

@Entity(tableName = "audit_logs")
data class AuditLogEntity(
    @PrimaryKey val id: String,
    val title: String,
    val detail: String,
    val severity: String, // info, warning, alert
    val category: String,
    val createdAtEpochMs: Long
)

@Entity(tableName = "deletion_events")
data class DeletionEventEntity(
    @PrimaryKey val id: String,
    val targetType: String,
    val targetId: String,
    val label: String,
    val deletedAtEpochMs: Long,
    val recoverableUntilEpochMs: Long,
    val restored: Boolean
)

@Entity(tableName = "backup_snapshots")
data class BackupSnapshotEntity(
    @PrimaryKey val id: String,
    val label: String,
    val status: String, // verified, pendingUpload, restored
    val recordCount: Int,
    val sizeBytes: Long,
    val checksum: String,
    val createdAtEpochMs: Long
)
