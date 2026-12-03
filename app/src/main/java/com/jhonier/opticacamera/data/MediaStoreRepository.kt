package com.jhonier.opticacamera.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.jhonier.opticacamera.model.CapturedMediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MediaStoreRepository(private val context: Context) {

    companion object {
        const val ALBUM_NAME = "Optica"
        private val FILENAME_FORMAT = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)

        fun buildTimestamp(): String = FILENAME_FORMAT.format(Date())
    }

    fun createPhotoOutputValues(
        displayName: String,
        mimeType: String = "image/jpeg",
    ): ContentValues {
        return ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/$ALBUM_NAME"
                )
            }
        }
    }

    fun createVideoOutputValues(displayName: String): ContentValues {
        return ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_MOVIES}/$ALBUM_NAME"
                )
            }
        }
    }

    suspend fun saveJpegBytesToMediaStore(
        bytes: ByteArray,
        displayName: String,
        sourceExifFile: File? = null,
        filterName: String? = null,
        processingModeLabel: String? = null,
        isMotionPhoto: Boolean = false,
        forceNormalOrientation: Boolean = false,
    ): Uri? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val tempFile = File.createTempFile("optica_out_", ".jpg", context.cacheDir)
        try {
            tempFile.writeBytes(bytes)
            // Preserve original sensor EXIF and tag our processing/filter metadata in UserComment
            if (sourceExifFile != null && sourceExifFile.exists()) {
                copyExifMetadata(sourceExifFile, tempFile, forceNormalOrientation)
            }
            if (!isMotionPhoto && (filterName != null || processingModeLabel != null)) {
                writeOpticaUserComment(tempFile, filterName, processingModeLabel)
            }

            val values = createPhotoOutputValues(displayName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null

            try {
                val out = resolver.openOutputStream(uri)
                    ?: throw java.io.IOException("No se pudo abrir el flujo de salida de MediaStore")
                out.use { o ->
                    FileInputStream(tempFile).use { input ->
                        input.copyTo(o)
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                }
            } catch (e: Exception) {
                // Evita dejar una entrada vacía o "pendiente" huérfana en la galería
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
            uri
        } finally {
            tempFile.delete()
        }
    }

    suspend fun saveFileToMediaStoreImages(
        file: File,
        displayName: String,
    ): Uri? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val values = createPhotoOutputValues(displayName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext null
        try {
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(file).use { input ->
                    input.copyTo(out)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            }
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            null
        }
    }

    suspend fun loadOpticaMedia(): List<CapturedMediaItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<CapturedMediaItem>()
        items.addAll(queryImages())
        items.addAll(queryVideos())
        items.sortedByDescending { it.dateAddedSec }
    }

    private fun queryImages(): List<CapturedMediaItem> {
        val result = mutableListOf<CapturedMediaItem>()
        val resolver = context.contentResolver
        val projection = buildList {
            add(MediaStore.Images.Media._ID)
            add(MediaStore.Images.Media.DISPLAY_NAME)
            add(MediaStore.Images.Media.DATE_ADDED)
            add(MediaStore.Images.Media.MIME_TYPE)
            add(MediaStore.Images.Media.WIDTH)
            add(MediaStore.Images.Media.HEIGHT)
            add(MediaStore.Images.Media.SIZE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Images.Media.RELATIVE_PATH)
            }
        }.toTypedArray()

        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
        } else {
            "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
        }
        val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf("%$ALBUM_NAME%")
        } else {
            arrayOf("OPT_%")
        }

        try {
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "IMG.jpg"
                    val dateSec = cursor.getLong(dateCol)
                    val mime = cursor.getString(mimeCol) ?: "image/jpeg"
                    val width = cursor.getInt(wCol)
                    val height = cursor.getInt(hCol)
                    val size = cursor.getLong(sizeCol)
                    val uri = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        id
                    )

                    val meta = inspectImageMetadata(uri, size)
                    result.add(
                        CapturedMediaItem(
                            uri = uri,
                            displayName = name,
                            dateAddedSec = dateSec,
                            mimeType = mime,
                            isVideo = false,
                            isMotionPhoto = meta.motionLength > 0L,
                            motionVideoOffsetBytes = meta.motionOffset,
                            motionVideoLengthBytes = meta.motionLength,
                            width = width,
                            height = height,
                            sizeBytes = size,
                            filterUsed = meta.filterUsed,
                            processingMode = meta.processingMode,
                            iso = meta.iso,
                            shutterLabel = meta.shutterLabel,
                            apertureLabel = meta.apertureLabel,
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            // Ignored: zero storage permission model only accesses app-owned MediaStore items
        }
        return result
    }

    private fun queryVideos(): List<CapturedMediaItem> {
        val result = mutableListOf<CapturedMediaItem>()
        val resolver = context.contentResolver
        val projection = buildList {
            add(MediaStore.Video.Media._ID)
            add(MediaStore.Video.Media.DISPLAY_NAME)
            add(MediaStore.Video.Media.DATE_ADDED)
            add(MediaStore.Video.Media.MIME_TYPE)
            add(MediaStore.Video.Media.WIDTH)
            add(MediaStore.Video.Media.HEIGHT)
            add(MediaStore.Video.Media.SIZE)
        }.toTypedArray()

        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?"
        } else {
            "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?"
        }
        val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf("%$ALBUM_NAME%")
        } else {
            arrayOf("VID_%")
        }

        try {
            resolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "VID.mp4"
                    val uri = ContentUris.withAppendedId(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    result.add(
                        CapturedMediaItem(
                            uri = uri,
                            displayName = name,
                            dateAddedSec = cursor.getLong(dateCol),
                            mimeType = cursor.getString(mimeCol) ?: "video/mp4",
                            isVideo = true,
                            isMotionPhoto = false,
                            width = cursor.getInt(wCol),
                            height = cursor.getInt(hCol),
                            sizeBytes = cursor.getLong(sizeCol),
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            // App-owned items only
        }
        return result
    }

    suspend fun deleteMedia(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.delete(uri, null, null) > 0
        } catch (_: Exception) {
            false
        }
    }

    private data class InspectedImageMeta(
        val motionOffset: Long = -1L,
        val motionLength: Long = 0L,
        val filterUsed: String? = null,
        val processingMode: String? = null,
        val iso: Int? = null,
        val shutterLabel: String? = null,
        val apertureLabel: String? = null,
    )

    private fun inspectImageMetadata(uri: Uri, totalSize: Long): InspectedImageMeta {
        var motionLength = 0L
        var motionOffset = -1L
        var filterUsed: String? = null
        var processingMode: String? = null
        var iso: Int? = null
        var shutterLabel: String? = null
        var apertureLabel: String? = null

        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                iso = exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, -1)
                    .takeIf { it > 0 }
                val exp = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, -1.0)
                if (exp > 0) {
                    shutterLabel = if (exp >= 0.5) {
                        String.format(Locale.US, "%.1fs", exp)
                    } else {
                        "1/${(1.0 / exp).toInt().coerceAtLeast(1)}s"
                    }
                }
                val fNumber = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, -1.0)
                if (fNumber > 0) {
                    apertureLabel = String.format(Locale.US, "f/%.1f", fNumber)
                }
                val userComment = exif.getAttribute(ExifInterface.TAG_USER_COMMENT)
                if (!userComment.isNullOrBlank() && userComment.startsWith("{")) {
                    val json = JSONObject(userComment)
                    filterUsed = json.optString("filter").takeIf { it.isNotBlank() }
                    processingMode = json.optString("processing").takeIf { it.isNotBlank() }
                }
                val xmp = exif.getAttribute(ExifInterface.TAG_XMP)
                if (!xmp.isNullOrBlank() && xmp.contains("MotionPhoto")) {
                    val lenMatch = Regex("""Item:Length="(\d+)"""").find(xmp)
                        ?: Regex("""<Item:Length>(\d+)</Item:Length>""").find(xmp)
                    val len = lenMatch?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                    if (len > 0L && totalSize > len) {
                        motionLength = len
                        motionOffset = totalSize - len
                    }
                }
            }
        } catch (_: Exception) {
            // Fallback: scan first 64KB header for XMP Item:Length if ExifInterface didn't expose XMP
        }

        if (motionLength == 0L && totalSize > 4096) {
            try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val header = ByteArray(minOf(totalSize, 65536L).toInt())
                    val read = stream.read(header)
                    if (read > 0) {
                        val headerText = String(header, 0, read, Charsets.ISO_8859_1)
                        if (headerText.contains("GCamera:MotionPhoto") || headerText.contains("MotionPhoto=\"1\"")) {
                            val lenMatch = Regex("""Item:Length="(\d+)"""").find(headerText)
                            val len = lenMatch?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                            if (len > 0L && totalSize > len) {
                                motionLength = len
                                motionOffset = totalSize - len
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        return InspectedImageMeta(
            motionOffset = motionOffset,
            motionLength = motionLength,
            filterUsed = filterUsed,
            processingMode = processingMode,
            iso = iso,
            shutterLabel = shutterLabel,
            apertureLabel = apertureLabel,
        )
    }

    fun copyExifMetadata(source: File, dest: File, forceNormalOrientation: Boolean = false) {
        try {
            val srcExif = ExifInterface(source.absolutePath)
            val dstExif = ExifInterface(dest.absolutePath)
            val tags = listOf(
                ExifInterface.TAG_DATETIME,
                ExifInterface.TAG_DATETIME_ORIGINAL,
                ExifInterface.TAG_DATETIME_DIGITIZED,
                ExifInterface.TAG_MAKE,
                ExifInterface.TAG_MODEL,
                ExifInterface.TAG_F_NUMBER,
                ExifInterface.TAG_APERTURE_VALUE,
                ExifInterface.TAG_EXPOSURE_TIME,
                ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
                ExifInterface.TAG_FOCAL_LENGTH,
                ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
                ExifInterface.TAG_FLASH,
                ExifInterface.TAG_WHITE_BALANCE,
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.TAG_USER_COMMENT,
            )
            tags.forEach { tag ->
                if (tag == ExifInterface.TAG_ORIENTATION && forceNormalOrientation) {
                    dstExif.setAttribute(tag, ExifInterface.ORIENTATION_NORMAL.toString())
                } else {
                    srcExif.getAttribute(tag)?.let { dstExif.setAttribute(tag, it) }
                }
            }
            dstExif.saveAttributes()
        } catch (e: Exception) {
            android.util.Log.w("MediaStoreRepository", "No se pudo copiar el EXIF original", e)
        }
    }

    fun writeOpticaUserComment(
        file: File,
        filterName: String?,
        processingModeLabel: String?,
    ) {
        try {
            val exif = ExifInterface(file.absolutePath)
            val json = JSONObject().apply {
                if (!filterName.isNullOrBlank()) put("filter", filterName)
                if (!processingModeLabel.isNullOrBlank()) put("processing", processingModeLabel)
            }
            exif.setAttribute(ExifInterface.TAG_USER_COMMENT, json.toString())
            exif.saveAttributes()
        } catch (e: Exception) {
            android.util.Log.w("MediaStoreRepository", "No se pudo escribir el comentario de Óptica", e)
        }
    }
}
