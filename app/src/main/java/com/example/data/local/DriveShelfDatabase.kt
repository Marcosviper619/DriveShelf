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
    version = 7,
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

        /**
         * Non-destructive migration adding nullable pageCount column to media_items.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN pageCount INTEGER")
            }
        }

        /**
         * Non-destructive migration adding pageCountChecked flag so Phase-2 page backfill
         * never queries the same book twice.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN pageCountChecked INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE media_items SET pageCountChecked = 1 WHERE pageCount IS NOT NULL AND pageCount > 0")
            }
        }

        /**
         * Non-destructive migration adding index on publisher, isFavorite flag + index,
         * normalizing common publisher duplicates, and clearing old title-guessed genres on PENDING books.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_publisher ON media_items(publisher)")
                db.execSQL("ALTER TABLE media_items ADD COLUMN isFavorite INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_isFavorite ON media_items(isFavorite)")
                db.execSQL("UPDATE media_items SET normalizedGenre = '' WHERE category = 'LIVROS' AND metadataStatus = 'PENDING'")
                db.execSQL("UPDATE media_items SET publisher = 'Marvel' WHERE LOWER(TRIM(publisher)) IN ('marvel', 'marvel comics', 'marvel worldwide', 'marvel entertainment')")
                db.execSQL("UPDATE media_items SET publisher = 'DC Comics' WHERE LOWER(TRIM(publisher)) IN ('dc', 'dc comics', 'dc entertainment')")
                db.execSQL("UPDATE media_items SET publisher = 'Image' WHERE LOWER(TRIM(publisher)) IN ('image', 'image comics')")
                db.execSQL("UPDATE media_items SET publisher = 'Dark Horse' WHERE LOWER(TRIM(publisher)) IN ('dark horse', 'dark horse comics')")
                db.execSQL("UPDATE media_items SET publisher = 'Bonelli' WHERE LOWER(TRIM(publisher)) IN ('bonelli', 'sergio bonelli', 'sergio bonelli editore', 'bonelli comics')")
            }
        }

        /**
         * Non-destructive migration adding full folderPath, franchiseName, and B-tree indices
         * on rootFolderId & franchiseName for 3-level Franchise -> Series -> Issues navigation
         * and instant recursive folder counts.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN folderPath TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN franchiseName TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_rootFolderId ON media_items(rootFolderId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_franchiseName ON media_items(franchiseName)")
            }
        }

        fun build(context: Context): DriveShelfDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                DriveShelfDatabase::class.java,
                DB_NAME
            )
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7
                )
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
