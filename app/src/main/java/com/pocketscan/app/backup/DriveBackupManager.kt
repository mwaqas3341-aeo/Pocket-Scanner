package com.pocketscan.app.backup

import android.content.Context
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.data.db.DocumentEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Backup and restore of every scan into the user's own Google Drive.
 *
 * **Where it goes:** the hidden `appDataFolder`. Nobody browsing their Drive sees these files,
 * and PocketScan cannot see any of their real Drive content either — the `drive.appdata` scope
 * is limited to files this app created.
 *
 * **How it stays incremental:** one `pocketscan-index.json` in that folder records, per scan,
 * its `updatedAt` and the Drive file it lives in. A backup therefore uploads only the scans
 * whose `updatedAt` changed — a 40-scan library with one new page uploads one file. The zips
 * themselves are written by [DocumentArchive]; the copy is byte-for-byte (`original` and
 * `processed` JPEGs are stored as they are, not re-encoded).
 *
 * **Restore** pulls the index, then downloads only the scans this phone does not have. Document
 * and page ids are preserved, so a phone that restores and then backs up again moves no data.
 */
class DriveBackupManager(
    private val context: Context,
    private val repository: DocumentRepository,
    private val api: DriveApi
) {

    data class BackupResult(
        val uploaded: Int,
        val skipped: Int,
        val failed: Int,
        val total: Int,
        val error: String? = null
    ) {
        val message: String
            get() = error ?: when {
                total == 0 -> "Nothing to back up yet"
                uploaded == 0 -> "Already up to date — $skipped scan(s) unchanged"
                failed == 0 -> "Backed up $uploaded scan(s)"
                else -> "Backed up $uploaded scan(s), $failed failed"
            }
    }

    data class RestoreResult(
        val restored: Int,
        val skipped: Int,
        val failed: Int,
        val error: String? = null
    ) {
        val message: String
            get() = error ?: when {
                restored > 0 -> "Restored $restored scan(s) from Drive"
                failed > 0 -> "Nothing restored — $failed file(s) could not be read"
                else -> "Already in sync — no new scans in Drive"
            }
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** "Hidden app folder" or the visible-folder fallback, for the screen to state plainly. */
    val locationLabel: String
        get() = when (currentMode) {
            DriveMode.APPDATA -> "hidden app folder"
            DriveMode.FOLDER -> "visible \"PocketScan\" folder"
        }

    private var currentMode: DriveMode
        get() = if (prefs.getString(KEY_MODE, null) == "folder") DriveMode.FOLDER else DriveMode.APPDATA
        set(value) = prefs.edit().putString(KEY_MODE, if (value == DriveMode.FOLDER) "folder" else "appdata").apply()

    /**
     * Lists the backup files, trying the hidden app folder first and the visible folder second.
     *
     * The fallback exists because some accounts (and some Workspace policies) refuse the
     * app-data folder outright; without it those users would simply never have a backup. When
     * the fallback is used, the fact is stored and shown in the backup screen.
     */
    private fun listFiles(): List<DriveFile>? {
        api.useAppDataMode()
        if (currentMode == DriveMode.FOLDER) api.useFolderMode()

        val first = api.list()
        if (first != null) {
            currentMode = api.mode
            return first
        }

        // Hidden folder refused (or unavailable on this account) — try the visible one.
        if (api.mode == DriveMode.APPDATA) {
            api.useFolderMode()
            val second = api.list()
            if (second != null) {
                currentMode = DriveMode.FOLDER
                return second
            }
        }
        api.useAppDataMode()
        return null
    }

    var autoBackup: Boolean
        get() = prefs.getBoolean(KEY_AUTO, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO, value).apply()

    var lastBackupAt: Long
        get() = prefs.getLong(KEY_LAST_BACKUP, 0L)
        private set(value) = prefs.edit().putLong(KEY_LAST_BACKUP, value).apply()

    var signedIn: Boolean
        get() = prefs.getBoolean(KEY_SIGNED_IN, false)
        private set(value) = prefs.edit().putBoolean(KEY_SIGNED_IN, value).apply()

    fun markSignedOut() {
        signedIn = false
    }

    fun markSignedIn() {
        signedIn = true
    }

    // ------------------------------------------------------- what is in Drive

    /** One backup as it currently sits in Drive. */
    data class RemoteBackup(
        val documentId: String,
        val name: String,
        val updatedAt: Long,
        val sizeBytes: Long
    )

    data class RemoteListResult(
        val items: List<RemoteBackup>,
        val error: String? = null
    )

    /**
     * What is in the backup folder right now, matched back to the scan names on this phone.
     *
     * A scan that was deleted locally still shows up, under its id — that is exactly the case
     * where the user wants to remove the leftover from Drive.
     */
    suspend fun listRemote(): RemoteListResult {
        val files = listFiles() ?: return RemoteListResult(
            emptyList(),
            "Couldn't read the backup folder in Google Drive. Run Diagnose connection for the exact reason."
        )

        val indexFile = files.firstOrNull { it.name == INDEX_NAME }
        val index = indexFile?.let { readIndex(it) } ?: RemoteIndex()
        val localNames = repository.allDocuments().associate { it.id to it.name }

        val items = index.documents.map { (documentId, entry) ->
            val file = files.firstOrNull { it.id == entry.fileId }
            RemoteBackup(
                documentId = documentId,
                name = localNames[documentId] ?: "Scan ${documentId.take(8)}",
                updatedAt = entry.updatedAt,
                sizeBytes = file?.size ?: entry.size
            )
        }.sortedByDescending { it.updatedAt }

        return RemoteListResult(items)
    }

    /**
     * Deletes one scan's backup from Drive — for the "I uploaded the wrong file" case.
     *
     * Both the zip and its entry in the index go, so the next backup uploads that scan again
     * instead of leaving a stale row behind.
     */
    suspend fun deleteRemote(documentId: String): String {
        val files = listFiles() ?: return "Couldn't read the backup folder in Google Drive."
        val indexFile = files.firstOrNull { it.name == INDEX_NAME }
        val index = indexFile?.let { readIndex(it) } ?: RemoteIndex()

        val entry = index.documents[documentId]
        val target = files.firstOrNull { it.id == entry?.fileId }
            ?: files.firstOrNull { it.name == archiveName(documentId) }
            ?: return "That scan is not in Drive any more."

        if (!api.delete(target.id)) {
            return "Google refused to delete the file. Run Diagnose connection to see why."
        }

        index.documents.remove(documentId)
        if (indexFile != null && indexFile.id != target.id) {
            writeIndex(index, indexFile.id)
        }
        return "Deleted \"${target.name}\" from Drive"
    }

    // ------------------------------------------------------------------ backup

    suspend fun backup(onProgress: (String) -> Unit = {}): BackupResult {
        val local = repository.allDocuments()
        if (local.isEmpty()) return BackupResult(0, 0, 0, 0)

        onProgress("Checking what is already in Drive…")
        val remoteFiles = listFiles() ?: return BackupResult(
            uploaded = 0,
            skipped = 0,
            failed = 0,
            total = local.size,
            error = "Couldn't reach Google Drive — ${api.lastError ?: "check your connection"}"
        )

        val indexFile = remoteFiles.firstOrNull { it.name == INDEX_NAME }
        val index = indexFile?.let { readIndex(it) } ?: RemoteIndex()
        signedIn = true

        var uploaded = 0
        var skipped = 0
        var failed = 0

        local.forEachIndexed { position, document ->
            val entry = index.documents[document.id]
            if (entry != null && entry.updatedAt == document.updatedAt && entry.size > 0) {
                skipped++
                return@forEachIndexed
            }

            onProgress("Uploading ${document.name} (${position + 1} of ${local.size})…")
            val zip = buildArchive(document) ?: run {
                failed++
                return@forEachIndexed
            }

            val fileName = archiveName(document.id)
            val uploadedFile = if (entry?.fileId.isNullOrBlank()) {
                api.uploadNew(fileName, ZIP_MIME, zip)
            } else {
                val updated = api.update(entry.fileId, ZIP_MIME, zip)
                if (updated) DriveFile(entry.fileId, fileName, 0L, zip.length()) else null
            }
            zip.delete()

            if (uploadedFile == null) {
                failed++
            } else {
                uploaded++
                index.documents[document.id] = RemoteEntry(
                    fileId = uploadedFile.id,
                    updatedAt = document.updatedAt,
                    size = 1
                )
            }
        }

        if (uploaded > 0 || indexFile == null) {
            writeIndex(index, indexFile?.id)
        }
        if (failed == 0) lastBackupAt = System.currentTimeMillis()

        return BackupResult(uploaded, skipped, failed, local.size)
    }

    // ------------------------------------------------------------------ restore

    /** Runs the deep check from the backup screen. */
    fun diagnose(): String = api.diagnose()

    suspend fun restore(onProgress: (String) -> Unit = {}): RestoreResult {
        onProgress("Reading the backup index…")
        val remoteFiles = listFiles() ?: return RestoreResult(
            restored = 0,
            skipped = 0,
            failed = 0,
            error = "Couldn't reach Google Drive — ${api.lastError ?: "check your connection"}"
        )
        val indexFile = remoteFiles.firstOrNull { it.name == INDEX_NAME }
            ?: return RestoreResult(0, 0, 0, error = "No PocketScan backup found in this account")
        val index = readIndex(indexFile) ?: return RestoreResult(
            restored = 0,
            skipped = 0,
            failed = 0,
            error = "The backup index in Drive could not be read"
        )

        val byId = remoteFiles.associateBy { it.id }
        var restored = 0
        var skipped = 0
        var failed = 0

        index.documents.entries.forEachIndexed { position, (documentId, entry) ->
            if (repository.documentExists(documentId)) {
                skipped++
                return@forEachIndexed
            }
            val remote = byId[entry.fileId] ?: run {
                failed++
                return@forEachIndexed
            }

            onProgress("Downloading scan ${position + 1} of ${index.documents.size}…")
            val zip = File(cacheDir(), "restore-${documentId.take(8)}.zip")
            if (!api.download(remote.id, zip)) {
                failed++
                return@forEachIndexed
            }

            val manifestJson = DocumentArchive.readManifest(zip)
            val manifest = manifestJson?.let { DocumentArchive.parseManifest(it) }
            if (manifest == null || manifest.pages.isEmpty()) {
                failed++
                zip.delete()
                return@forEachIndexed
            }

            val unpacked = File(cacheDir(), "restore-${documentId.take(8)}")
            unpacked.deleteRecursively()
            val names = DocumentArchive.extract(zip, unpacked)
            val ok = if (names.isEmpty()) {
                false
            } else {
                repository.restoreDocument(manifest) { entryName ->
                    File(unpacked, entryName).takeIf { it.exists() }?.readBytes()
                }
            }

            unpacked.deleteRecursively()
            zip.delete()
            if (ok) restored++ else failed++
        }

        if (restored > 0) lastBackupAt = System.currentTimeMillis()
        return RestoreResult(restored, skipped, failed)
    }

    // ------------------------------------------------------------------ helpers

    private suspend fun buildArchive(document: DocumentEntity): File? = runCatching {
        val pages = repository.userPages(document.id)
        if (pages.isEmpty()) return@runCatching null

        val manifestPages = ArrayList<DocumentArchive.ManifestPage>(pages.size)
        val images = ArrayList<Pair<String, File>>(pages.size * 2)

        pages.forEachIndexed { index, page ->
            val originalEntry = page.originalPath.substringAfterLast('/')
            val processedEntry = page.processedPath?.substringAfterLast('/')

            images += originalEntry to File(page.originalPath)
            if (processedEntry != null && page.processedPath != null) {
                images += processedEntry to File(page.processedPath)
            }

            manifestPages += DocumentArchive.ManifestPage(
                id = page.id,
                position = index,
                originalEntry = originalEntry,
                processedEntry = processedEntry,
                filter = page.filter,
                quad = page.quad,
                brightness = page.brightness,
                contrast = page.contrast,
                detail = page.detail,
                ocrText = page.ocrText,
                ocrWords = page.ocrWords,
                ocrSource = page.ocrSourcePath
            )
        }

        val manifest = DocumentArchive.manifestOf(
            documentId = document.id,
            name = document.name,
            createdAt = document.createdAt,
            updatedAt = document.updatedAt,
            pages = manifestPages
        )

        val zip = File(cacheDir(), archiveName(document.id))
        if (!DocumentArchive.write(zip, manifest, images)) null else zip
    }.getOrNull()

    private fun readIndex(file: DriveFile): RemoteIndex? {
        val target = File(cacheDir(), "index-${file.id.take(8)}.json")
        if (!api.download(file.id, target)) return null
        val json = runCatching { JSONObject(target.readText()) }.getOrNull()
        target.delete()
        if (json == null) return null

        val index = RemoteIndex()
        val documents = json.optJSONArray("documents") ?: JSONArray()
        for (position in 0 until documents.length()) {
            val item = documents.optJSONObject(position)
            val id = item?.optString("id").orEmpty()
            if (item != null && id.isNotBlank()) {
                index.documents[id] = RemoteEntry(
                    fileId = item.optString("fileId"),
                    updatedAt = item.optLong("updatedAt"),
                    size = item.optLong("size")
                )
            }
        }
        return index
    }

    private fun writeIndex(index: RemoteIndex, existingId: String?) {
        val json = JSONObject().apply {
            put("version", 1)
            put("updatedAt", System.currentTimeMillis())
            put("documents", JSONArray().apply {
                index.documents.forEach { (id, entry) ->
                    put(JSONObject().apply {
                        put("id", id)
                        put("fileId", entry.fileId)
                        put("updatedAt", entry.updatedAt)
                        put("size", entry.size)
                    })
                }
            })
        }
        val file = File(cacheDir(), INDEX_NAME)
        file.writeText(json.toString())
        if (existingId.isNullOrBlank()) {
            api.uploadNew(INDEX_NAME, JSON_MIME, file)
        } else {
            api.update(existingId, JSON_MIME, file)
        }
        file.delete()
    }

    private fun archiveName(documentId: String) = "scan-$documentId.zip"

    private fun cacheDir(): File =
        File(context.cacheDir, "drive").apply { if (!exists()) mkdirs() }

    private data class RemoteEntry(val fileId: String, val updatedAt: Long, val size: Long)

    private class RemoteIndex {
        val documents = LinkedHashMap<String, RemoteEntry>()
    }

    private companion object {
        const val PREFS = "pocketscan_drive"
        const val KEY_AUTO = "auto_backup"
        const val KEY_LAST_BACKUP = "last_backup_at"
        const val KEY_SIGNED_IN = "signed_in"
        const val KEY_MODE = "mode"
        const val INDEX_NAME = "pocketscan-index.json"
        const val ZIP_MIME = "application/zip"
        const val JSON_MIME = "application/json"
    }
}
