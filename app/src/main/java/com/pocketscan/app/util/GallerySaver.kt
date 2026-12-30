package com.pocketscan.app.util

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * Puts a finished page into the phone's photo gallery, in its own album.
 *
 * Where it lands: **Pictures/PocketScan** — visible in Google Photos, the stock gallery app
 * and any file manager. On Android 10+ this needs no permission at all (MediaStore insert);
 * on 7–9 it needs WRITE_EXTERNAL_STORAGE, which the screens request just before calling here.
 *
 * The bytes are copied from the file we already built, so any EXIF (the OCR text) that was
 * written into that JPG survives into the gallery copy.
 */
object GallerySaver {

    const val ALBUM = "PocketScan"

    /** True on Android 9 and older, where the caller must ask for WRITE_EXTERNAL_STORAGE. */
    val needsPermission: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    /**
     * @return the MediaStore uri, or null when the insert or the copy failed.
     */
    fun saveFile(context: Context, file: File, displayName: String): Uri? {
        if (!file.exists() || file.length() == 0L) return null
        val resolver = context.contentResolver

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.DATE_ADDED, System.currentTimeMillis() / 1000)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/$ALBUM"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val uri = runCatching {
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        }.getOrNull() ?: return null

        val copied = runCatching {
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            } ?: false
        }.getOrElse { false }

        if (copied == false) {
            runCatching { resolver.delete(uri, null, null) }
            return null
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            runCatching { resolver.update(uri, done, null, null) }
        }
        return uri
    }
}
