package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/**
 * Extracts local cover art post-download from EPUB, CBZ, or PDF files stored via SAF
 * and saves an optimized JPEG cover to app-internal disk cache to avoid OOM.
 */
object LocalCoverExtractor {

    private const val TARGET_MAX_WIDTH = 480
    private const val TARGET_MAX_HEIGHT = 720
    private const val MAX_IMAGE_ENTRY_BYTES = 12 * 1024 * 1024 // 12 MB safety cap

    fun getExtractedCoversDir(context: Context): File =
        File(context.filesDir, "extracted_covers").apply { if (!exists()) mkdirs() }

    suspend fun extractCoverIfSupported(
        context: Context,
        driveFileId: String,
        extension: String,
        documentUri: Uri
    ): String? = withContext(Dispatchers.IO) {
        val outputFile = File(getExtractedCoversDir(context), "${driveFileId}.jpg")
        val bitmap: Bitmap? = when (extension.lowercase()) {
            "epub" -> extractFromEpub(context, documentUri)
            "cbz" -> extractFromCbz(context, documentUri)
            "pdf" -> extractFromPdf(context, documentUri)
            else -> null
        }

        if (bitmap == null) return@withContext null

        try {
            FileOutputStream(outputFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, fos)
            }
            outputFile.absolutePath
        } catch (_: Exception) {
            outputFile.delete()
            null
        } finally {
            bitmap.recycle()
        }
    }

    private fun extractFromPdf(context: Context, uri: Uri): Bitmap? {
        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return@use null
                    renderer.openPage(0).use { page ->
                        val scale = minOf(
                            TARGET_MAX_WIDTH.toFloat() / page.width.coerceAtLeast(1),
                            TARGET_MAX_HEIGHT.toFloat() / page.height.coerceAtLeast(1),
                            2f
                        )
                        val outW = (page.width * scale).toInt().coerceIn(120, TARGET_MAX_WIDTH)
                        val outH = (page.height * scale).toInt().coerceIn(160, TARGET_MAX_HEIGHT)
                        val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        }.getOrNull()
    }

    private fun extractFromCbz(context: Context, uri: Uri): Bitmap? {
        return runCatching {
            // Pass 1: find the alphabetically first image entry without keeping all images in RAM
            var bestName: String? = null
            context.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(input).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        if (!entry.isDirectory && isImageFile(name) && !name.contains("__MACOSX")) {
                            if (bestName == null || name.compareTo(bestName!!, ignoreCase = true) < 0) {
                                bestName = name
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }

            val targetEntry = bestName ?: return@runCatching null

            // Pass 2: read only that first image entry and decode downsampled
            context.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(input).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (entry.name == targetEntry) {
                            val bytes = readBoundedBytes(zis, MAX_IMAGE_ENTRY_BYTES)
                            return@runCatching decodeDownsampled(bytes)
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
            null
        }.getOrNull()
    }

    private fun extractFromEpub(context: Context, uri: Uri): Bitmap? {
        return runCatching {
            var opfPath: String? = null
            var opfContent: String? = null
            val imageCandidates = mutableListOf<String>()

            // Pass 1: inspect container.xml, OPF, and image entry names
            context.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(input).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        when {
                            name.equals("META-INF/container.xml", ignoreCase = true) -> {
                                val xml = String(readBoundedBytes(zis, 128 * 1024))
                                opfPath = Regex("""full-path\s*=\s*["']([^"']+)["']""")
                                    .find(xml)?.groupValues?.getOrNull(1)
                            }
                            name.endsWith(".opf", ignoreCase = true) && opfContent == null -> {
                                opfPath = opfPath ?: name
                                opfContent = String(readBoundedBytes(zis, 512 * 1024))
                            }
                            !entry.isDirectory && isImageFile(name) -> {
                                imageCandidates.add(name)
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }

            val preferredCoverEntry = resolveEpubCoverEntry(opfPath, opfContent, imageCandidates)
                ?: return@runCatching null

            // Pass 2: decode only the chosen cover entry
            context.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(input).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (entry.name.equals(preferredCoverEntry, ignoreCase = true)) {
                            val bytes = readBoundedBytes(zis, MAX_IMAGE_ENTRY_BYTES)
                            return@runCatching decodeDownsampled(bytes)
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
            null
        }.getOrNull()
    }

    private fun resolveEpubCoverEntry(
        opfPath: String?,
        opfXml: String?,
        imageCandidates: List<String>
    ): String? {
        if (imageCandidates.isEmpty()) return null
        val opfDir = opfPath?.substringBeforeLast('/', "")?.takeIf { it.isNotEmpty() }

        if (!opfXml.isNullOrBlank()) {
            // EPUB 3: properties="cover-image"
            val epub3Href = Regex("""<item[^>]*properties\s*=\s*["'][^"']*cover-image[^"']*["'][^>]*href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(opfXml)?.groupValues?.getOrNull(1)
                ?: Regex("""<item[^>]*href\s*=\s*["']([^"']+)["'][^>]*properties\s*=\s*["'][^"']*cover-image[^"']*["']""", RegexOption.IGNORE_CASE)
                    .find(opfXml)?.groupValues?.getOrNull(1)

            // EPUB 2: <meta name="cover" content="cover-id"/>
            val coverId = Regex("""<meta[^>]*name\s*=\s*["']cover["'][^>]*content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(opfXml)?.groupValues?.getOrNull(1)
            val epub2Href = coverId?.let { id ->
                val escaped = Regex.escape(id)
                Regex("""<item[^>]*id\s*=\s*["']$escaped["'][^>]*href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .find(opfXml)?.groupValues?.getOrNull(1)
                    ?: Regex("""<item[^>]*href\s*=\s*["']([^"']+)["'][^>]*id\s*=\s*["']$escaped["']""", RegexOption.IGNORE_CASE)
                        .find(opfXml)?.groupValues?.getOrNull(1)
            }

            val rawHref = (epub3Href ?: epub2Href)?.substringBefore('#')
            if (!rawHref.isNullOrBlank()) {
                val resolved = if (opfDir != null && !rawHref.startsWith(opfDir)) {
                    "$opfDir/$rawHref"
                } else {
                    rawHref
                }
                val exactMatch = imageCandidates.firstOrNull {
                    it.equals(resolved, ignoreCase = true) || it.endsWith("/$rawHref", ignoreCase = true)
                }
                if (exactMatch != null) return exactMatch
            }
        }

        // Heuristic fallback: image named "cover" or first image
        return imageCandidates.firstOrNull { it.substringAfterLast('/').contains("cover", ignoreCase = true) }
            ?: imageCandidates.sorted().firstOrNull()
    }

    private fun isImageFile(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".png") || lower.endsWith(".webp")
    }

    private fun readBoundedBytes(zis: ZipInputStream, maxBytes: Int): ByteArray {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = zis.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) break
            baos.write(buf, 0, read)
        }
        return baos.toByteArray()
    }

    private fun decodeDownsampled(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        var inSampleSize = 1
        while ((boundsOpts.outWidth / inSampleSize) > TARGET_MAX_WIDTH * 2 ||
            (boundsOpts.outHeight / inSampleSize) > TARGET_MAX_HEIGHT * 2
        ) {
            inSampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }
}
