package com.pocketscan.app.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream

/**
 * Thin wrapper over app-private storage for page images.
 *
 * Layout: filesDir/documents/<documentId>/page_<pageId>.jpg
 *                                     page_<pageId>_processed.jpg
 *                                     thumb.jpg
 *         filesDir/exports/           PDFs, text and searchable JPG exports
 */
class ImageStore(private val context: Context) {

    private val root: File
        get() = File(context.filesDir, "documents").apply { if (!exists()) mkdirs() }

    fun documentDir(documentId: String): File =
        File(root, documentId).apply { if (!exists()) mkdirs() }

    fun saveOriginal(documentId: String, pageId: String, bitmap: Bitmap): String =
        write(File(documentDir(documentId), "page_${pageId}.jpg"), bitmap)

    fun saveProcessed(documentId: String, pageId: String, bitmap: Bitmap): String =
        write(File(documentDir(documentId), "page_${pageId}_processed.jpg"), bitmap)

    fun saveThumbnail(documentId: String, bitmap: Bitmap): String =
        write(File(documentDir(documentId), "thumb.jpg"), bitmap)

    private fun write(file: File, bitmap: Bitmap, jpegQuality: Int = 92): String {
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(30, 100), out)
        }
        return file.absolutePath
    }

    /**
     * Writes a standalone JPG for export **with the OCR text embedded in its
     * metadata**, so the file is searchable outside the app too — in the phone's
     * gallery, on a desktop (Spotlight / Windows Search index image metadata) and
     * in tools that read EXIF/XMP.
     */
    fun writeSearchableJpeg(
        directory: File,
        fileName: String,
        bitmap: Bitmap,
        ocrText: String,
        jpegQuality: Int = 92
    ): File {
        if (!directory.exists()) directory.mkdirs()
        val file = File(directory, fileName)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(30, 100), out)
        }

        if (ocrText.isNotBlank()) {
            runCatching {
                val exif = ExifInterface(file.absolutePath)
                // ImageDescription + UserComment are the two fields desktop
                // indexers and DAM tools most reliably pick up.
                exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, ocrText.take(60_000))
                exif.setAttribute(ExifInterface.TAG_USER_COMMENT, ocrText.take(60_000))
                exif.setAttribute(ExifInterface.TAG_SOFTWARE, "PocketScan")
                exif.saveAttributes()
            }
        }
        return file
    }

    /**
     * Writes raw bytes (a page JPEG restored from a backup) into the document folder under the
     * exact file name the page row will point at.
     */
    fun writeRaw(documentId: String, fileName: String, bytes: ByteArray): String {
        val dir = documentDir(documentId)
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, fileName)
        FileOutputStream(file).use { out -> out.write(bytes) }
        return file.absolutePath
    }

    fun loadBitmap(path: String?, maxDimension: Int = 0): Bitmap? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        if (!file.exists()) return null

        return try {
            if (maxDimension <= 0) {
                BitmapFactory.decodeFile(path)
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                var largest = kotlin.math.max(bounds.outWidth, bounds.outHeight)
                while (largest / 2 >= maxDimension) {
                    largest /= 2
                    sample *= 2
                }
                BitmapFactory.decodeFile(
                    path,
                    BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                )
            }
        } catch (e: OutOfMemoryError) {
            null
        } catch (e: Exception) {
            null
        }
    }

    fun deleteFile(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching { File(path).delete() }
    }

    fun deleteDocument(documentId: String) {
        runCatching { documentDir(documentId).deleteRecursively() }
    }

    fun exportsDir(): File = File(context.filesDir, "exports").apply { if (!exists()) mkdirs() }

    /** Bytes used by every stored page image — shown on the Profile tab. */
    fun storageBytes(): Long = runCatching {
        var total = 0L
        root.walkTopDown().forEach { file -> if (file.isFile) total += file.length() }
        total
    }.getOrDefault(0L)

    /** Fresh, empty folder for a multi-file export (JPGs + text). */
    fun createExportFolder(name: String): File {
        val folder = File(exportsDir(), sanitize(name) + "_" + System.currentTimeMillis())
        folder.mkdirs()
        return folder
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "scan" }.take(48)
}
