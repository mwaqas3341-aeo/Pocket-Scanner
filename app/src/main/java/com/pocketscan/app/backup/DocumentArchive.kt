package com.pocketscan.app.backup

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The on-the-wire format of one backed-up scan: a zip with a `manifest.json` and the page
 * images exactly as they are stored on the device.
 *
 * Keeping the *original* JPEG bytes means a restored scan is identical to the one that was
 * backed up — same crop, same filter, same OCR text — not a re-rendered approximation.
 */
object DocumentArchive {

    const val MANIFEST = "manifest.json"

    /**
     * 1 → 2 adds `tags` and `folder` to the manifest.
     *
     * Only added keys, never removed or renamed, so a version-1 archive from an older build still
     * restores (it simply has no labels and lands unfiled) and an older build reading a version-2
     * archive simply ignores the two keys it does not know.
     */
    private const val FORMAT_VERSION = 2

    /** Writes [manifest] plus every (entry name → file) pair into [target]. */
    fun write(target: File, manifest: JSONObject, images: List<Pair<String, File>>): Boolean =
        runCatching {
            target.parentFile?.mkdirs()
            ZipOutputStream(target.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry(MANIFEST))
                zip.write(manifest.toString().toByteArray())
                zip.closeEntry()

                images.forEach { (entryName, file) ->
                    if (!file.exists()) return@forEach
                    zip.putNextEntry(ZipEntry(entryName))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            true
        }.getOrElse { false }

    fun readManifest(zipFile: File): JSONObject? = runCatching {
        ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == MANIFEST) {
                    return@use JSONObject(String(zip.readBytes(), Charsets.UTF_8))
                }
                entry = zip.nextEntry
            }
            null
        }
    }.getOrNull()

    /** Unpacks every image entry into [directory]; returns the entry names that were written. */
    /**
     * Bytes of a single entry, without unpacking the whole archive.
     *
     * Used for thumbnails: a 40 MB backup should not be extracted just to show page one.
     */
    fun readEntry(zipFile: File, entryName: String): ByteArray? = runCatching {
        ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
            var found: ByteArray? = null
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == entryName) {
                    found = zip.readBytes()
                    break
                }
                zip.closeEntry()
            }
            found
        }
    }.getOrNull()

    fun extract(zipFile: File, directory: File): List<String> = runCatching {
        directory.mkdirs()
        val written = ArrayList<String>()
        ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name != MANIFEST) {
                    val target = File(directory, entry.name)
                    target.parentFile?.mkdirs()
                    target.outputStream().use { out -> zip.copyTo(out) }
                    written += entry.name
                }
                entry = zip.nextEntry
            }
        }
        written
    }.getOrElse { emptyList() }

    /** Builds the manifest for one document. */
    fun manifestOf(
        documentId: String,
        name: String,
        createdAt: Long,
        updatedAt: Long,
        pages: List<ManifestPage>,
        /**
         * The labels on the scan, exactly as the `documents.tags` column stores them. Without
         * this a restore on a new phone brought the scans back but not their labels — the one
         * thing tags are for is surviving a phone change.
         */
        tags: String = "",
        /** The folder **by name**, because a folder row on the new phone is a new row. */
        folderName: String? = null
    ): JSONObject = JSONObject().apply {
        put("version", FORMAT_VERSION)
        put("id", documentId)
        put("name", name)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
        if (tags.isNotBlank()) put("tags", tags)
        if (!folderName.isNullOrBlank()) put("folder", folderName)
        put("pages", JSONArray().apply {
            pages.forEach { page ->
                put(JSONObject().apply {
                    put("id", page.id)
                    put("position", page.position)
                    put("original", page.originalEntry)
                    page.processedEntry?.let { put("processed", it) }
                    put("filter", page.filter)
                    page.quad?.let { put("quad", it) }
                    put("brightness", page.brightness)
                    put("contrast", page.contrast)
                    put("detail", page.detail)
                    page.ocrText?.let { put("ocrText", it) }
                    page.ocrWords?.let { put("ocrWords", it) }
                    page.ocrSource?.let { put("ocrSource", it) }
                })
            }
        })
    }

    /** One page as the archive stores it. */
    data class ManifestPage(
        val id: String,
        val position: Int,
        val originalEntry: String,
        val processedEntry: String?,
        val filter: String,
        val quad: String?,
        val brightness: Int,
        val contrast: Int,
        val detail: Int,
        val ocrText: String?,
        val ocrWords: String?,
        val ocrSource: String?
    )

    /** Everything a restore needs, parsed back out of a manifest. */
    data class RestoredDocument(
        val id: String,
        val name: String,
        val createdAt: Long,
        val updatedAt: Long,
        val pages: List<ManifestPage>,
        /** Comma-separated labels; empty for a version-1 archive. */
        val tags: String = "",
        /** Folder name to file it under, or null when it was unfiled (or archived before v2). */
        val folderName: String? = null
    )

    fun parseManifest(json: JSONObject): RestoredDocument? = runCatching {
        val pagesJson = json.optJSONArray("pages") ?: JSONArray()
        val pages = (0 until pagesJson.length()).mapNotNull { index ->
            val page = pagesJson.optJSONObject(index) ?: return@mapNotNull null
            ManifestPage(
                id = page.optString("id"),
                position = page.optInt("position"),
                originalEntry = page.optString("original"),
                processedEntry = page.optString("processed").ifBlank { null },
                filter = page.optString("filter").ifBlank { "original" },
                quad = page.optString("quad").ifBlank { null },
                brightness = page.optInt("brightness"),
                contrast = page.optInt("contrast"),
                detail = page.optInt("detail"),
                ocrText = page.optString("ocrText").ifBlank { null },
                ocrWords = page.optString("ocrWords").ifBlank { null },
                ocrSource = page.optString("ocrSource").ifBlank { null }
            )
        }.filter { it.id.isNotBlank() && it.originalEntry.isNotBlank() }

        RestoredDocument(
            id = json.optString("id"),
            name = json.optString("name"),
            createdAt = json.optLong("createdAt"),
            updatedAt = json.optLong("updatedAt"),
            pages = pages,
            tags = json.optString("tags"),
            folderName = json.optString("folder").ifBlank { null }
        )
    }.getOrNull()
}
