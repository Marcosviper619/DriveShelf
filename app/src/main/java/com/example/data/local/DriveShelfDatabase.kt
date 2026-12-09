package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.dao.FolderDao
import com.example.data.local.dao.MediaItemDao
import com.example.data.local.dao.RootFolderDao
import com.example.data.local.dao.SeriesDao
import com.example.data.local.dao.SyncCheckpointDao
import com.example.data.local.entity.FolderEntity
import com.example.data.local.entity.MediaItemEntity
import com.example.data.local.entity.MediaItemFts
import com.example.data.local.entity.RootFolderEntity
import com.example.data.local.entity.SeriesEntity
import com.example.data.local.entity.SyncCheckpointEntity
import com.example.domain.model.MediaCategory
import com.example.domain.model.MetadataStatus

class DriveShelfConverters {
    @TypeConverter
    fun fromCategory(value: MediaCategory): String = value.name

    @TypeConverter
    fun toCategory(value: String): MediaCategory = MediaCategory.fromString(value)

    @TypeConverter
    fun fromMetadataStatus(value: MetadataStatus): String = value.name

    @TypeConverter
    fun toMetadataStatus(value: String): MetadataStatus = MetadataStatus.fromString(value)
}

@Database(
    entities = [
        RootFolderEntity::class,
        FolderEntity::class,
        SeriesEntity::class,
        MediaItemEntity::class,
        MediaItemFts::class,
        SyncCheckpointEntity::class
    ],
    version = 3,
    exportSchema = false
)
@TypeConverters(DriveShelfConverters::class)
abstract class DriveShelfDatabase : RoomDatabase() {
    abstract fun mediaItemDao(): MediaItemDao
    abstract fun rootFolderDao(): RootFolderDao
    abstract fun folderDao(): FolderDao
    abstract fun seriesDao(): SeriesDao
    abstract fun syncCheckpointDao(): SyncCheckpointDao

    companion object {
        const val DB_NAME = "driveshelf_catalog.db"

        /**
         * Non-destructive migration adding indexed seriesGroupName & normalizedGenre columns
         * so existing 50,000+ catalogs survive in-app updates cleanly.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN seriesGroupName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE media_items ADD COLUMN normalizedGenre TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_seriesGroupName ON media_items(seriesGroupName)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_normalizedGenre ON media_items(normalizedGenre)")
            }
        }

        /**
         * Non-destructive migration adding metadataLastAttemptAt timestamp for NOT_FOUND caching.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN metadataLastAttemptAt INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun build(context: Context): DriveShelfDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                DriveShelfDatabase::class.java,
                DB_NAME
            )
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
