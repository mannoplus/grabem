package com.grabem.core.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.grabem.core.data.db.dao.AdBlockDao
import com.grabem.core.data.db.dao.DownloadBatchDao
import com.grabem.core.data.db.dao.DownloadItemDao
import com.grabem.core.data.db.dao.ExtractorVersionDao
import com.grabem.core.data.db.dao.PlatformSessionDao
import com.grabem.core.data.db.dao.VaultDao
import com.grabem.core.data.db.entity.AdBlockStatsEntity
import com.grabem.core.data.db.entity.AdBlockWhitelistEntity
import com.grabem.core.data.db.entity.DownloadBatchEntity
import com.grabem.core.data.db.entity.DownloadItemEntity
import com.grabem.core.data.db.entity.ExtractorVersionEntity
import com.grabem.core.data.db.entity.PlatformSessionEntity
import com.grabem.core.data.db.entity.VaultEntryEntity

@Database(
    entities = [
        DownloadBatchEntity::class,
        DownloadItemEntity::class,
        VaultEntryEntity::class,
        PlatformSessionEntity::class,
        ExtractorVersionEntity::class,
        AdBlockWhitelistEntity::class,
        AdBlockStatsEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
@TypeConverters(GrabEmTypeConverters::class)
abstract class GrabEmDatabase : RoomDatabase() {
    abstract fun downloadBatchDao(): DownloadBatchDao
    abstract fun downloadItemDao(): DownloadItemDao
    abstract fun vaultDao(): VaultDao
    abstract fun platformSessionDao(): PlatformSessionDao
    abstract fun extractorVersionDao(): ExtractorVersionDao
    abstract fun adBlockDao(): AdBlockDao

    companion object {
        const val DATABASE_NAME = "grabem_core.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE download_items ADD COLUMN item_index INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE download_items ADD COLUMN target_url TEXT",
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `adblock_whitelist` (
                        `domain` TEXT NOT NULL,
                        `is_paused` INTEGER NOT NULL DEFAULT 1,
                        `added_at` INTEGER NOT NULL,
                        PRIMARY KEY(`domain`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `adblock_stats` (
                        `date_key` TEXT NOT NULL,
                        `ads_blocked` INTEGER NOT NULL DEFAULT 0,
                        `popups_blocked` INTEGER NOT NULL DEFAULT 0,
                        `trackers_blocked` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`date_key`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE download_items ADD COLUMN request_headers TEXT NOT NULL DEFAULT '{}'",
                )
            }
        }
    }
}
