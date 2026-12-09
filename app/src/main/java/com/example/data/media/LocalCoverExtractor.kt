package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.example.data.remote.drive.DriveApiService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/**
 * Extracts cover art from EPUB, CBZ, or PDF files (both post-download via SAF and
 * on-demand partial streaming for remote .cbz files) and saves an optimized JPEG cover
 * to app-internal disk cache to avoid OOM.
 *
 * For PDF and CBZ, automatically checks page 2 if page 1 is mostly solid white/black.
 */
object LocalCoverExtractor {

    private const val TARGET_MAX_WIDTH = 480
    private const val TARGET_MAX_HEIGHT = 720
    private const val MAX_IMAGE_ENTRY_BYTES = 10 * 1024 * 1024 // 10 MB safety cap
    private const val MAX_REMOTE_STREAM_IMAGE_BYTES = 6 * 1024 * 1024 // 6 MB cap for partial remote stream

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
        saveBitmapToCoverFile(bitmap, outputFile)
    }

    /**
     * Counts real pages directly from a downloaded local SAF file:
     * - `.pdf`: uses Android `PdfRenderer.pageCount`
     * - `.cbz`: counts image entries inside the ZIP archive (excluding `__MACOSX`)
     */
    suspend fun countLocalPagesIfSupported(
        context: Context,
        extension: String,
        documentUri: Uri
    ): Int? = withContext(Dispatchers.IO) {
        when (extension.lowercase()) {
            "pdf" -> runCatching {
                context.contentResolver.openFileDescriptor(documentUri, "r")?.use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        renderer.pageCount.takeIf { it > 0 }
                    }
                }
            }.getOrNull()

            "cbz" -> runCatching {
                var imageCount = 0
                context.contentResolver.openInputStream(documentUri)?.use { input ->
                    ZipInputStream(input).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            val name = entry.name
                            if (!entry.isDirectory && isImageFile(name) && !name.contains("__MACOSX")) {
                                imageCount++
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                }
                imageCount.takeIf { it > 0 }
            }.getOrNull()

            else -> null
        }
    }

    /**
     * On-demand partial extractor for remote `.cbz` archives in Google Drive:
     * Opens the HTTP stream via Drive API, reads only the 1st image entry (or 2nd if the 1st is
     * mostly white/black) via ZipInputStream, and immediately aborts/closes the response body
     * without downloading the full archive.
     */
    suspend fun extractCoverFromRemoteCbzStream(
        context: Context,
        driveFileId: String,
        driveApi: DriveApiService
    ): String? = withContext(Dispatchers.IO) {
        val outputFile = File(getExtractedCoversDir(context), "${driveFileId}.jpg")
        if (outputFile.exists() && outputFile.length() > 512L) {
            return@withContext outputFile.absolutePath
        }

        val response = runCatching { driveApi.downloadFile(driveFileId) }.getOrNull()
            ?: return@withContext null
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            return@withContext null
        }

        val body = response.body() ?: return@withContext null
        var firstFallbackBitmap: Bitmap? = null
        var chosenBitmap: Bitmap? = null

        try {
            body.byteStream().use { rawStream ->
                ZipInputStream(rawStream).use { zis ->
                    var entry = zis.nextEntry
                    var imagesInspected = 0
                    var entriesScanned = 0

                    while (entry != null && imagesInspected < 2 && entriesScanned < 12) {
                        entriesScanned++
                        val name = entry.name
                        if (!entry.isDirectory && isImageFile(name) && !name.contains("__MACOSX")) {
                            val bytes = readBoundedBytes(zis, MAX_REMOTE_STREAM_IMAGE_BYTES)
                            val decoded = decodeDownsampled(bytes)
                            if (decoded != null) {
                                imagesInspected++
                                if (!isMostlyBlankOrSolid(decoded)) {
                                    chosenBitmap = decoded
                                    break
                                } else if (firstFallbackBitmap == null) {
                                    firstFallbackBitmap = decoded
                                } else {
                                    decoded.recycle()
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
        } catch (_: Exception) {
            // Expected when closing stream early or if archive is malformed
        } finally {
            runCatching { body.close() }
        }

        val finalBitmap = chosenBitmap ?: firstFallbackBitmap
        if (chosenBitmap != null && firstFallbackBitmap != null) {
            firstFallbackBitmap?.recycle()
        }
        if (finalBitmap == null) return@withContext null
        saveBitmapToCoverFile(finalBitmap, outputFile)
    }

    private fun saveBitmapToCoverFile(bitmap: Bitmap, outputFile: File): String? {
        return try {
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
                    val firstPage = renderPdfPage(renderer, 0) ?: return@use null
                    if (!isMostlyBlankOrSolid(firstPage) || renderer.pageCount <= 1) {
                        return@use firstPage
                    }
                    // Page 1 is mostly blank/black -> try page 2
                    val secondPage = renderPdfPage(renderer, 1)
                    if (secondPage != null) {
                        firstPage.recycle()
                        secondPage
                    } else {
                        firstPage
                    }
                }
            }
        }.getOrNull()
    }

    private fun renderPdfPage(renderer: PdfRenderer, pageIndex: Int): Bitmap? {
        return renderer.openPage(pageIndex).use { page ->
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

    private fun extractFromCbz(context: Context, uri: Uri): Bitmap? {
        return runCatching {
            // Pass 1: find the alphabetically first 2 image entries without keeping images in RAM
            val topTwoNames = mutableListOf<String>()
            context.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(input).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        if (!entry.isDirectory && isImageFile(name) && !name.contains("__MACOSX")) {
                            topTwoNames.add(name)
                            if (topTwoNames.size > 2) {
                                topTwoNames.sortWith(String.CASE_INSENSITIVE_ORDER)
                                topTwoNames.removeAt(topTwoNames.lastIndex)
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }

            topTwoNames.sortWith(String.CASE_INSENSITIVE_ORDER)
            if (topTwoNames.isEmpty()) return@runCatching null

            val firstName = topTwoNames[0]
            val secondName = topTwoNames.getOrNull(1)

            // Pass 2: decode 1st page; if mostly blank/solid and 2nd page exists, decode 2nd page
            val firstBitmap = decodeZipEntry(context, uri, firstName)
            if (firstBitmap != null && (!isMostlyBlankOrSolid(firstBitmap) || secondName == null)) {
                return@runCatching firstBitmap
            }
            val secondBitmap = secondName?.let { decodeZipEntry(context, uri, it) }
            if (secondBitmap != null) {
                firstBitmap?.recycle()
                secondBitmap
            } else {
                firstBitmap
            }
        }.getOrNull()
    }

    private fun decodeZipEntry(context: Context, uri: Uri, targetEntry: String): Bitmap? {
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (entry.name == targetEntry) {
                        val bytes = readBoundedBytes(zis, MAX_IMAGE_ENTRY_BYTES)
                        return decodeDownsampled(bytes)
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        return null
    }

    /**
     * Samples a 16x16 grid across the bitmap and returns true if >=90% of sampled pixels
     * are near-white or near-black (common blank cover pages / scan inside-covers).
     */
    internal fun isMostlyBlankOrSolid(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 8 || h < 8) return true

        val grid = 16
        var whiteCount = 0
        var blackCount = 0
        val total = grid * grid

        for (gx in 0 until grid) {
            val x = ((gx + 0.5f) * w / grid).toInt().coerceIn(0, w - 1)
            for (gy in 0 until grid) {
                val y = ((gy + 0.5f) * h / grid).toInt().coerceIn(0, h - 1)
                val pixel = bitmap.getPixel(x, y)
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                val lum = (0.299f * r + 0.587f * g + 0.114f * b)
                if (lum >= 240f) whiteCount++
                else if (lum <= 18f) blackCount++
            }
        }

        val threshold = (total * 0.90f).toInt()
        return whiteCount >= threshold || blackCount >= threshold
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
