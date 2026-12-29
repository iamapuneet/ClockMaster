package com.pranshulgg.clockmaster.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.trackerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "tracker_prefs"
)

data class TrackerSettingsState(
    val monitoringEnabled: Boolean = true,
    val consentGranted: Boolean = true,
    val retentionDays: Int = 90,
    val syncIntervalMinutes: Int = 15,
    val wifiOnlySync: Boolean = false,
    val autoBackup: Boolean = true,
    val lastSyncAtMs: Long = 0L,
    val driveConnected: Boolean = false,
    val driveEmail: String? = null,
    val legacyMigrated: Boolean = false
)

class TrackerPreferences(private val context: Context) {

    private object Keys {
        val MONITORING_ENABLED = booleanPreferencesKey("monitoring_enabled")
        val CONSENT_GRANTED = booleanPreferencesKey("consent_granted")
        val RETENTION_DAYS = intPreferencesKey("retention_days")
        val SYNC_INTERVAL_MINUTES = intPreferencesKey("sync_interval_minutes")
        val WIFI_ONLY_SYNC = booleanPreferencesKey("wifi_only_sync")
        val AUTO_BACKUP = booleanPreferencesKey("auto_backup")
        val LAST_SYNC_AT_MS = longPreferencesKey("last_sync_at_ms")
        val DRIVE_CONNECTED = booleanPreferencesKey("drive_connected")
        val DRIVE_EMAIL = stringPreferencesKey("drive_email")
        val LEGACY_MIGRATED = booleanPreferencesKey("legacy_migrated")
    }

    val state: Flow<TrackerSettingsState> = context.trackerDataStore.data.map { prefs ->
        TrackerSettingsState(
            monitoringEnabled = prefs[Keys.MONITORING_ENABLED] ?: true,
            consentGranted = prefs[Keys.CONSENT_GRANTED] ?: true,
            retentionDays = prefs[Keys.RETENTION_DAYS] ?: 90,
            syncIntervalMinutes = prefs[Keys.SYNC_INTERVAL_MINUTES] ?: 15,
            wifiOnlySync = prefs[Keys.WIFI_ONLY_SYNC] ?: false,
            autoBackup = prefs[Keys.AUTO_BACKUP] ?: true,
            lastSyncAtMs = prefs[Keys.LAST_SYNC_AT_MS] ?: 0L,
            driveConnected = prefs[Keys.DRIVE_CONNECTED] ?: false,
            driveEmail = prefs[Keys.DRIVE_EMAIL],
            legacyMigrated = prefs[Keys.LEGACY_MIGRATED] ?: false
        )
    }

    suspend fun setMonitoringEnabled(enabled: Boolean) {
        context.trackerDataStore.edit { it[Keys.MONITORING_ENABLED] = enabled }
    }

    suspend fun setConsentGranted(granted: Boolean) {
        context.trackerDataStore.edit { it[Keys.CONSENT_GRANTED] = granted }
    }

    suspend fun setRetentionDays(days: Int) {
        context.trackerDataStore.edit { it[Keys.RETENTION_DAYS] = days }
    }

    suspend fun setSyncIntervalMinutes(minutes: Int) {
        context.trackerDataStore.edit { it[Keys.SYNC_INTERVAL_MINUTES] = minutes }
    }

    suspend fun setWifiOnlySync(wifiOnly: Boolean) {
        context.trackerDataStore.edit { it[Keys.WIFI_ONLY_SYNC] = wifiOnly }
    }

    suspend fun setAutoBackup(enabled: Boolean) {
        context.trackerDataStore.edit { it[Keys.AUTO_BACKUP] = enabled }
    }

    suspend fun setLastSyncAtMs(epochMs: Long) {
        context.trackerDataStore.edit { it[Keys.LAST_SYNC_AT_MS] = epochMs }
    }

    suspend fun setDriveConnection(connected: Boolean, email: String?) {
        context.trackerDataStore.edit {
            it[Keys.DRIVE_CONNECTED] = connected
            if (email != null) it[Keys.DRIVE_EMAIL] = email else it.remove(Keys.DRIVE_EMAIL)
        }
    }

    suspend fun markLegacyMigrated() {
        context.trackerDataStore.edit { it[Keys.LEGACY_MIGRATED] = true }
    }
}
