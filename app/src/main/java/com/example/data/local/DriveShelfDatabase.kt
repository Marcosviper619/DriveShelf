package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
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
    version = 1,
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

        fun build(context: Context): DriveShelfDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                DriveShelfDatabase::class.java,
                DB_NAME
            )
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
