package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.LruCache
import com.example.model.MediaSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Loads user-selected images and multi-page PDF documents into memory-safe ARGB_8888 Bitmaps.
 * Enforces file size limits, PDF magic-header validation, and automatic cache cleanup so
 * untrusted document providers cannot exhaust storage or leave private documents lingering.
 */
class MediaDocumentLoader(private val context: Context) {

    companion object {
        const val MAX_PDF_BYTES: Long = 100L * 1024L * 1024L // 100 MB safety ceiling

        fun hasValidPdfHeader(headerBytes: ByteArray, length: Int): Boolean {
            if (length < 5) return false
            return headerBytes[0] == '%'.code.toByte() &&
                headerBytes[1] == 'P'.code.toByte() &&
                headerBytes[2] == 'D'.code.toByte() &&
                headerBytes[3] == 'F'.code.toByte() &&
                headerBytes[4] == '-'.code.toByte()
        }

        fun purgeTemporaryCacheFiles(cacheDir: File) {
            val prefixes = listOf("slideshort_active_", "voiceover_", "export_")
            cacheDir.listFiles()?.forEach { file ->
                if (file.isFile && prefixes.any { file.name.startsWith(it) }) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    private val pdfMutex = Mutex()
    private var activePdfFile: File? = null
    private var pdfDescriptor: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null
    private var activeImageBitmap: Bitmap? = null

    private val pageCache = object : LruCache<String, Bitmap>(8) {
        override fun entryRemoved(
            evicted: Boolean,
            key: String?,
            oldValue: Bitmap?,
            newValue: Bitmap?,
        ) {
            // Let GC collect evicted bitmaps safely so Compose never draws recycled memory.
        }
    }

    suspend fun openImage(uri: Uri): Result<MediaSource.ImageSource> = withContext(Dispatchers.IO) {
        runCatching {
            closeCurrent()
            val name = queryDisplayName(uri) ?: "Image"
            val bitmap = decodeOrientedBitmap(uri, maxDimension = 1920)
                ?: error("Could not decode the selected image.")
            activeImageBitmap = bitmap
            MediaSource.ImageSource(uri = uri, displayName = name)
        }
    }

    suspend fun openPdf(uri: Uri): Result<MediaSource.PdfSource> = withContext(Dispatchers.IO) {
        pdfMutex.withLock {
            runCatching {
                closeCurrentInternal()
                val name = queryDisplayName(uri) ?: "Document.pdf"
                val cacheFile = File(context.cacheDir, "slideshort_active_${System.currentTimeMillis()}.pdf")

                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(cacheFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var totalCopied = 0L
                            var checkedHeader = false
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                if (!checkedHeader) {
                                    checkedHeader = true
                                    if (!hasValidPdfHeader(buffer, read)) {
                                        error("Selected file is not a valid PDF document.")
                                    }
                                }
                                totalCopied += read
                                if (totalCopied > MAX_PDF_BYTES) {
                                    error("PDF exceeds the 100 MB size limit.")
                                }
                                output.write(buffer, 0, read)
                            }
                            if (!checkedHeader) {
                                error("Selected PDF file is empty.")
                            }
                        }
                    } ?: error("Unable to read the selected PDF file.")

                    val pfd = ParcelFileDescriptor.open(cacheFile, ParcelFileDescriptor.MODE_READ_ONLY)
                    val renderer = try {
                        PdfRenderer(pfd)
                    } catch (e: Exception) {
                        runCatching { pfd.close() }
                        throw e
                    }
                    if (renderer.pageCount <= 0) {
                        renderer.close()
                        pfd.close()
                        error("This PDF contains no pages.")
                    }
                    activePdfFile = cacheFile
                    pdfDescriptor = pfd
                    pdfRenderer = renderer
                    MediaSource.PdfSource(
                        uri = uri,
                        displayName = name,
                        pageCount = renderer.pageCount,
                    )
                } catch (e: Exception) {
                    runCatching { cacheFile.delete() }
                    throw e
                }
            }
        }
    }

    suspend fun getBitmapForPage(pageIndex: Int, targetWidth: Int = 1080): Bitmap? =
        withContext(Dispatchers.IO) {
            activeImageBitmap?.let { return@withContext it }
            pdfMutex.withLock {
                val renderer = pdfRenderer ?: return@withContext null
                val clamped = pageIndex.coerceIn(0, renderer.pageCount - 1)
                val cacheKey = "${clamped}_$targetWidth"
                pageCache.get(cacheKey)?.let { cached ->
                    if (!cached.isRecycled) return@withContext cached
                }

                renderer.openPage(clamped).use { page ->
                    val aspect = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                    val renderWidth = targetWidth.coerceIn(360, 1440)
                    val renderHeight = (renderWidth * aspect).toInt().coerceIn(360, 2400)
                    val bitmap = Bitmap.createBitmap(renderWidth, renderHeight, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pageCache.put(cacheKey, bitmap)
                    bitmap
                }
            }
        }

    suspend fun prefetchNeighbors(currentPage: Int, pageCount: Int, targetWidth: Int = 1080) {
        if (pageCount <= 1) return
        val neighbors = listOf(currentPage + 1, currentPage - 1)
            .filter { it in 0 until pageCount }
        for (page in neighbors) {
            getBitmapForPage(page, targetWidth)
        }
    }

    fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    suspend fun closeCurrent() {
        pdfMutex.withLock {
            closeCurrentInternal()
        }
    }

    private fun closeCurrentInternal() {
        pageCache.evictAll()
        activeImageBitmap = null
        runCatching { pdfRenderer?.close() }
        pdfRenderer = null
        runCatching { pdfDescriptor?.close() }
        pdfDescriptor = null
        activePdfFile?.let { runCatching { it.delete() } }
        activePdfFile = null
    }

    private fun decodeOrientedBitmap(uri: Uri, maxDimension: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        while (rawW / (sampleSize * 2) >= maxDimension || rawH / (sampleSize * 2) >= maxDimension) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { exifStream ->
                ExifInterface(exifStream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return decoded
        }
        return runCatching {
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (rotated != decoded) decoded.recycle()
            rotated
        }.getOrDefault(decoded)
    }
}
