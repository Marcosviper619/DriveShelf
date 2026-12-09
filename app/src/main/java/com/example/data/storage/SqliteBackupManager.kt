package com.example.data.storage

import android.content.Context
import android.net.Uri
import com.example.data.local.DriveShelfDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Streaming SQLite .zip backup & restore manager.
 * Operates directly on the checkpointed SQLite database file (never serializes 50k+ rows into JSON in RAM).
 */
class SqliteBackupManager(
    private val context: Context,
    private val databaseProvider: () -> DriveShelfDatabase,
    private val onDatabaseReplaced: () -> Unit
) {
    companion object {
        private const val BUFFER_SIZE = 64 * 1024
        private val SQLITE_MAGIC_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    }

    suspend fun exportBackupToZip(destinationUri: Uri): Long = withContext(Dispatchers.IO) {
        val db = databaseProvider()
        // Flush WAL into main SQLite file so the single .db file is completely consistent
        db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { cursor ->
            cursor.moveToFirst()
        }

        val dbFile = context.getDatabasePath(DriveShelfDatabase.DB_NAME)
        if (!dbFile.exists()) {
            throw IOException("Banco de dados local ainda não existe.")
        }

        val outStream = context.contentResolver.openOutputStream(destinationUri, "w")
            ?: throw IOException("Não foi possível abrir destino para salvar o backup.")

        var writtenBytes = 0L
        ZipOutputStream(outStream).use { zos ->
            val entry = ZipEntry(DriveShelfDatabase.DB_NAME)
            zos.putNextEntry(entry)
            FileInputStream(dbFile).use { fis ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = fis.read(buffer)
                    if (read <= 0) break
                    zos.write(buffer, 0, read)
                    writtenBytes += read
                }
            }
            zos.closeEntry()
            zos.finish()
        }
        writtenBytes
    }

    suspend fun restoreBackupFromZip(sourceUri: Uri): Long = withContext(Dispatchers.IO) {
        val tempFile = File(context.cacheDir, "restore_candidate_${System.currentTimeMillis()}.db")
        try {
            val inStream = context.contentResolver.openInputStream(sourceUri)
                ?: throw IOException("Não foi possível abrir o arquivo .zip selecionado.")

            var foundDb = false
            var extractedBytes = 0L

            ZipInputStream(inStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.endsWith(".db", ignoreCase = true)) {
                        FileOutputStream(tempFile).use { fos ->
                            val buffer = ByteArray(BUFFER_SIZE)
                            while (true) {
                                val read = zis.read(buffer)
                                if (read <= 0) break
                                fos.write(buffer, 0, read)
                                extractedBytes += read
                            }
                            fos.flush()
                        }
                        foundDb = true
                        zis.closeEntry()
                        break
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            if (!foundDb || extractedBytes < SQLITE_MAGIC_HEADER.size) {
                throw IOException("O arquivo .zip não contém um banco SQLite válido do DriveShelf.")
            }

            // Validate SQLite 3 binary header before touching the live database
            val header = ByteArray(SQLITE_MAGIC_HEADER.size)
            FileInputStream(tempFile).use { fis ->
                if (fis.read(header) != header.size || !header.contentEquals(SQLITE_MAGIC_HEADER)) {
                    throw IOException("Cabeçalho SQLite inválido no arquivo de backup.")
                }
            }

            // Close live database, delete WAL/SHM companions, and atomically replace DB file
            val liveDb = databaseProvider()
            liveDb.close()

            val targetDbFile = context.getDatabasePath(DriveShelfDatabase.DB_NAME)
            targetDbFile.parentFile?.mkdirs()
            File("${targetDbFile.path}-wal").delete()
            File("${targetDbFile.path}-shm").delete()
            File("${targetDbFile.path}-journal").delete()

            FileInputStream(tempFile).use { input ->
                FileOutputStream(targetDbFile, false).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }

            onDatabaseReplaced()
            extractedBytes
        } finally {
            tempFile.delete()
        }
    }
}
