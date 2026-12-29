package com.pranshulgg.clockmaster.roomDB

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.pranshulgg.clockmaster.core.database.AuditLogEntity
import com.pranshulgg.clockmaster.core.database.BackupSnapshotEntity
import com.pranshulgg.clockmaster.core.database.BrowserVisitEntity
import com.pranshulgg.clockmaster.core.database.DeletionEventEntity
import com.pranshulgg.clockmaster.core.database.InstalledAppEntity
import com.pranshulgg.clockmaster.core.database.MIGRATION_9_10
import com.pranshulgg.clockmaster.core.database.TrackerDao
import com.pranshulgg.clockmaster.core.database.UsageSessionEntity
import com.pranshulgg.clockmaster.core.database.UsageSummaryEntity

@Database(
    entities = [
        Timezone::class,
        AlarmEntity::class,
        TimerEntity::class,
        UsageSummaryEntity::class,
        UsageSessionEntity::class,
        BrowserVisitEntity::class,
        InstalledAppEntity::class,
        AuditLogEntity::class,
        DeletionEventEntity::class,
        BackupSnapshotEntity::class
    ],
    version = 10,
    exportSchema = false
)
@TypeConverters(ZoneIdConverter::class, AlarmConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun timezoneDao(): TimezoneDAO
    abstract fun alarmDao(): AlarmDAO
    abstract fun timerDao(): TimerDao
    abstract fun trackerDao(): TrackerDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "clockmaster_timezone_database"
                )
                    .addMigrations(MIGRATION_9_10)
                    .fallbackToDestructiveMigration(false)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
