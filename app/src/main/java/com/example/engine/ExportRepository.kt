package com.example.engine

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.model.ExportedShort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Manages saving exported YouTube Shorts MP4 files to the device Gallery (MediaStore Movies/SlideShort
 * on Android 10+, or confined app Movies/SlideShort directory with FileProvider on older devices).
 */
class ExportRepository(private val context: Context) {

    companion object {
        const val ALBUM_FOLDER = "SlideShort"

        /**
         * Strictly sanitizes user-provided export filenames, removing path separators,
         * dot-segments (..), hidden leading dots, and special characters.
         */
        fun sanitizeExportFilename(raw: String): String {
            val withoutExt = raw.trim().removeSuffix(".mp4").removeSuffix(".MP4")
            val cleaned = withoutExt
                .replace(Regex("[^a-zA-Z0-9 _-]"), "")
                .trim()
                .replace(Regex("\\s+"), "_")
                .trim('_', '-')
                .take(48)
            val base = if (cleaned.isBlank()) "SlideShort_${System.currentTimeMillis()}" else cleaned
            return "$base.mp4"
        }

        /**
         * Resolves a filename inside [baseDir] and verifies via canonical path check that it
         * remains strictly confined inside [baseDir].
         */
        fun resolveConfinedFile(baseDir: File, fileName: String): File {
            val candidate = File(baseDir, fileName)
            val canonicalBase = baseDir.canonicalPath
            val canonicalTarget = candidate.canonicalPath
            val prefix = if (canonicalBase.endsWith(File.separator)) canonicalBase else canonicalBase + File.separator
            require(canonicalTarget.startsWith(prefix)) {
                "Export path escaped allowed directory."
            }
            return candidate
        }
    }

    suspend fun saveMp4ToGallery(
        sourceFile: File,
        title: String,
        durationMs: Long,
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = sanitizeExportFilename(title)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(
                        MediaStore.Video.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_MOVIES}/$ALBUM_FOLDER",
                    )
                    put(MediaStore.Video.Media.DURATION, durationMs)
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val itemUri = resolver.insert(collection, values)
                    ?: error("Could not create MediaStore entry for exported video.")

                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        FileInputStream(sourceFile).use { input ->
                            input.copyTo(out)
                        }
                    } ?: error("Could not open output stream for exported video.")

                    val completeValues = ContentValues().apply {
                        put(MediaStore.Video.Media.IS_PENDING, 0)
                    }
                    resolver.update(itemUri, completeValues, null, null)
                    itemUri
                } catch (e: Exception) {
                    resolver.delete(itemUri, null, null)
                    throw e
                }
            } else {
                val moviesDir = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_MOVIES),
                    ALBUM_FOLDER,
                ).apply { mkdirs() }
                val destFile = resolveConfinedFile(moviesDir, fileName)
                FileInputStream(sourceFile).use { input ->
                    FileOutputStream(destFile).use { out ->
                        input.copyTo(out)
                    }
                }
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    destFile,
                )
            }
        }
    }

    suspend fun listExportedShorts(): List<ExportedShort> = withContext(Dispatchers.IO) {
        val results = mutableListOf<ExportedShort>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val projection = arrayOf(
                    MediaStore.Video.Media._ID,
                    MediaStore.Video.Media.DISPLAY_NAME,
                    MediaStore.Video.Media.DURATION,
                    MediaStore.Video.Media.DATE_ADDED,
                    MediaStore.Video.Media.SIZE,
                )
                val selection = "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?"
                val selectionArgs = arrayOf("%$ALBUM_FOLDER%")
                val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"
                val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

                context.contentResolver.query(
                    collection,
                    projection,
                    selection,
                    selectionArgs,
                    sortOrder,
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val uri = ContentUris.withAppendedId(collection, id)
                        results.add(
                            ExportedShort(
                                id = id,
                                uri = uri,
                                displayName = cursor.getString(nameCol) ?: "Short.mp4",
                                durationMs = cursor.getLong(durCol),
                                dateAddedSec = cursor.getLong(dateCol),
                                sizeBytes = cursor.getLong(sizeCol),
                            ),
                        )
                    }
                }
            }
        } else {
            val moviesDir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), ALBUM_FOLDER)
            moviesDir.listFiles()
                ?.filter { it.isFile && it.extension.equals("mp4", ignoreCase = true) }
                ?.sortedByDescending { it.lastModified() }
                ?.forEachIndexed { idx, file ->
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file,
                    )
                    results.add(
                        ExportedShort(
                            id = idx.toLong() + 1L,
                            uri = uri,
                            displayName = file.name,
                            durationMs = 0L,
                            dateAddedSec = file.lastModified() / 1000L,
                            sizeBytes = file.length(),
                        ),
                    )
                }
        }
        results
    }
}
