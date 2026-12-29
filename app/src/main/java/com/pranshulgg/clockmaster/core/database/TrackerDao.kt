package com.pranshulgg.clockmaster.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackerDao {
    @Query("SELECT * FROM usage_summaries ORDER BY dateKey DESC, totalUsageSeconds DESC")
    fun observeAllUsageSummaries(): Flow<List<UsageSummaryEntity>>

    @Query("SELECT * FROM usage_summaries WHERE dateKey = :dateKey ORDER BY totalUsageSeconds DESC")
    fun observeUsageSummariesForDate(dateKey: String): Flow<List<UsageSummaryEntity>>

    @Query("SELECT * FROM usage_summaries WHERE dateKey >= :minDateKey ORDER BY dateKey DESC, totalUsageSeconds DESC")
    suspend fun getUsageSummariesSince(minDateKey: String): List<UsageSummaryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUsageSummaries(items: List<UsageSummaryEntity>)

    @Query("DELETE FROM usage_summaries WHERE dateKey < :cutoffDateKey")
    suspend fun pruneUsageSummariesBefore(cutoffDateKey: String)

    @Query("SELECT * FROM usage_sessions ORDER BY startEpochMs DESC LIMIT 200")
    fun observeRecentSessions(): Flow<List<UsageSessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUsageSessions(items: List<UsageSessionEntity>)

    @Query("DELETE FROM usage_sessions WHERE dateKey < :cutoffDateKey")
    suspend fun pruneUsageSessionsBefore(cutoffDateKey: String)

    @Query("SELECT * FROM browser_visits ORDER BY visitedAtEpochMs DESC LIMIT 200")
    fun observeBrowserVisits(): Flow<List<BrowserVisitEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBrowserVisits(items: List<BrowserVisitEntity>)

    @Query("DELETE FROM browser_visits WHERE visitedAtEpochMs < :cutoffEpochMs")
    suspend fun pruneBrowserVisitsBefore(cutoffEpochMs: Long)

    @Query("SELECT * FROM installed_apps ORDER BY displayName ASC")
    fun observeInstalledApps(): Flow<List<InstalledAppEntity>>

    @Query("SELECT * FROM installed_apps")
    suspend fun getAllInstalledApps(): List<InstalledAppEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInstalledApps(items: List<InstalledAppEntity>)

    @Query("SELECT * FROM audit_logs ORDER BY createdAtEpochMs DESC LIMIT 200")
    fun observeAuditLogs(): Flow<List<AuditLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAuditLog(item: AuditLogEntity)

    @Query("DELETE FROM audit_logs WHERE createdAtEpochMs < :cutoffEpochMs")
    suspend fun pruneAuditLogsBefore(cutoffEpochMs: Long)

    @Query("SELECT * FROM deletion_events ORDER BY deletedAtEpochMs DESC LIMIT 100")
    fun observeDeletionEvents(): Flow<List<DeletionEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletionEvent(item: DeletionEventEntity)

    @Query("UPDATE deletion_events SET restored = 1 WHERE id = :id")
    suspend fun markDeletionRestored(id: String)

    @Query("SELECT * FROM backup_snapshots ORDER BY createdAtEpochMs DESC LIMIT 50")
    fun observeBackupSnapshots(): Flow<List<BackupSnapshotEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBackupSnapshot(item: BackupSnapshotEntity)
}
