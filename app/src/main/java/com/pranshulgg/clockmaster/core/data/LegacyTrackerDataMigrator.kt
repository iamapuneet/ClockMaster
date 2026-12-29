package com.pranshulgg.clockmaster.core.data

import android.content.Context
import com.pranshulgg.clockmaster.core.database.AuditLogEntity
import com.pranshulgg.clockmaster.core.database.BackupSnapshotEntity
import com.pranshulgg.clockmaster.core.database.TrackerDao
import com.pranshulgg.clockmaster.core.database.UsageSummaryEntity
import com.pranshulgg.clockmaster.core.datastore.TrackerPreferences
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import java.util.UUID

/**
 * Safely migrates any legacy FlutterSharedPreferences (`flutter.dw_*`) records
 * into Room + Jetpack DataStore once without discarding user history.
 */
class LegacyTrackerDataMigrator(
    private val context: Context,
    private val dao: TrackerDao,
    private val prefs: TrackerPreferences
) {
    suspend fun migrateIfNeeded() {
        val current = prefs.state.first()
        if (current.legacyMigrated) return

        val flutterPrefs = context.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
        if (flutterPrefs.all.isEmpty()) {
            prefs.markLegacyMigrated()
            return
        }

        if (flutterPrefs.contains("flutter.dw_monitoring_enabled")) {
            prefs.setMonitoringEnabled(flutterPrefs.getBoolean("flutter.dw_monitoring_enabled", true))
        }
        if (flutterPrefs.contains("flutter.dw_consent_granted")) {
            prefs.setConsentGranted(flutterPrefs.getBoolean("flutter.dw_consent_granted", true))
        }
        if (flutterPrefs.contains("flutter.dw_wifi_only_sync")) {
            prefs.setWifiOnlySync(flutterPrefs.getBoolean("flutter.dw_wifi_only_sync", false))
        }
        if (flutterPrefs.contains("flutter.dw_auto_backup")) {
            prefs.setAutoBackup(flutterPrefs.getBoolean("flutter.dw_auto_backup", true))
        }

        val summariesRaw = flutterPrefs.getString("flutter.dw_usage_summaries_v1", null)
        if (!summariesRaw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(summariesRaw)
                val entities = buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val dateKey = o.optString("dateKey")
                        val pkg = o.optString("packageName")
                        if (dateKey.isBlank() || pkg.isBlank()) continue
                        add(
                            UsageSummaryEntity(
                                id = "${dateKey}_$pkg",
                                dateKey = dateKey,
                                packageName = pkg,
                                displayName = o.optString("displayName", pkg),
                                totalUsageSeconds = o.optInt("totalUsageSeconds", 0),
                                sessionCount = o.optInt("sessionCount", 1),
                                isBrowser = o.optBoolean("isBrowser", false),
                                lastUsedEpochMs = o.optLong("lastUsedEpochMs", System.currentTimeMillis())
                            )
                        )
                    }
                }
                if (entities.isNotEmpty()) {
                    dao.upsertUsageSummaries(entities)
                }
            }
        }

        val backupsRaw = flutterPrefs.getString("flutter.dw_backups_v1", null)
        if (!backupsRaw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(backupsRaw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    dao.insertBackupSnapshot(
                        BackupSnapshotEntity(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            label = o.optString("label", "Migrated Backup"),
                            status = o.optString("status", "verified"),
                            recordCount = o.optInt("recordCount", 0),
                            sizeBytes = o.optLong("sizeBytes", 0L),
                            checksum = o.optString("checksum", ""),
                            createdAtEpochMs = System.currentTimeMillis()
                        )
                    )
                }
            }
        }

        dao.insertAuditLog(
            AuditLogEntity(
                id = UUID.randomUUID().toString(),
                title = "Legacy data migrated",
                detail = "Imported historical Personal Tracker preferences & usage records.",
                severity = "info",
                category = "migration",
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
        prefs.markLegacyMigrated()
    }
}
