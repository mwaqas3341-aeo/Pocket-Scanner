package com.pocketscan.app.backup

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.data.db.DocumentEntity
import com.pocketscan.app.stamp.StampKind
import com.pocketscan.app.stamp.StampStore
import com.pocketscan.app.logo.LogoPreferences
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
    private val api: DriveApi,
    private val stampStore: StampStore,
    /** The automatic-logo setting, mirrored into the marks index so a new phone inherits it. */
    private val logoPreferences: LogoPreferences? = null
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
            // Scans filed in a phone folder are stored in the matching Drive folder, so the
            // tab has to look there too — otherwise filing a scan would make it disappear.
            val mirror = runCatching { api.listVisibleTree() }.getOrDefault(emptyList())
            return (first + mirror).distinctBy { it.id }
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
    /** Which Google account this phone is backing up to, as last reported by Google. */
    var accountEmail: String
        get() = prefs.getString(KEY_ACCOUNT_EMAIL, "").orEmpty()
        private set(value) = prefs.edit().putString(KEY_ACCOUNT_EMAIL, value).apply()

    var accountName: String
        get() = prefs.getString(KEY_ACCOUNT_NAME, "").orEmpty()
        private set(value) = prefs.edit().putString(KEY_ACCOUNT_NAME, value).apply()

    /**
     * Asks Google which account the token belongs to and remembers it.
     *
     * Runs at most once per session and is free afterwards: Google's answer is cached in the
     * preferences, so the Profile tab can show "you are backing up to this@gmail.com" without a
     * network round trip every time it is opened.
     */
    suspend fun refreshAccount(force: Boolean = false): String {
        if (!force && accountEmail.isNotBlank()) return accountEmail
        val account = api.account() ?: return accountEmail
        accountEmail = account.email
        accountName = account.displayName
        return account.email
    }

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
                // Local name wins (it is the newest truth); the name stored in Drive keeps a
                // scan readable on a phone that no longer has it.
                name = localNames[documentId]
                    ?: entry.name.takeIf { it.isNotBlank() }
                    ?: "Scan ${documentId.take(8)}",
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

    /**
     * Renames a scan both on this phone and in the Drive index, so the two never disagree.
     *
     * The zip keeps its generated name — renaming inside Drive is about what the list shows,
     * and the archive name is what the incremental sync matches on.
     */
    suspend fun renameRemote(documentId: String, newName: String): String {
        val clean = newName.trim()
        if (clean.isBlank()) return "The name cannot be empty"

        repository.getDocument(documentId)?.let { repository.renameDocument(documentId, clean) }

        val files = listFiles() ?: return "Renamed on this phone only — Drive could not be reached"
        val indexFile = files.firstOrNull { it.name == INDEX_NAME } ?: return "Renamed on this phone only"
        val index = readIndex(indexFile) ?: RemoteIndex()
        val entry = index.documents[documentId] ?: return "Renamed on this phone only"

        index.documents[documentId] = entry.copy(name = clean)
        writeIndex(index, indexFile.id)
        return "Renamed to \"$clean\""
    }

    // ------------------------------------------------------- look before delete

    /** One page of a backup, decoded for the on-screen preview. */
    data class PreviewPage(val index: Int, val bitmap: Bitmap)

    data class RemotePreview(
        val documentId: String,
        val name: String,
        val pages: List<PreviewPage>,
        val error: String? = null
    )

    /**
     * Downloads one backup and decodes its pages, so a file can be **looked at before it is
     * deleted**. Pages are sampled (not full size) — this is a preview, not a restore.
     */
    suspend fun openRemote(documentId: String, maxDimension: Int = 1500): RemotePreview {
        val files = listFiles() ?: return RemotePreview(
            documentId, "", emptyList(), "Couldn't reach Google Drive — check your connection"
        )
        val remote = files.firstOrNull { it.name == archiveName(documentId) }
            ?: return RemotePreview(documentId, "", emptyList(), "That backup is not in Drive any more")

        val work = File(cacheDir(), "view-$documentId").apply { mkdirs() }
        val zip = File(work, "backup.zip")
        try {
            if (!api.download(remote.id, zip)) {
                return RemotePreview(
                    documentId, "", emptyList(),
                    "The download failed — ${api.lastError ?: "check your connection"}"
                )
            }
            val manifest = DocumentArchive.readManifest(zip)
                ?.let { DocumentArchive.parseManifest(it) }
                ?: return RemotePreview(
                    documentId, "", emptyList(), "That backup's manifest could not be read"
                )

            DocumentArchive.extract(zip, work)

            val pages = manifest.pages.sortedBy { it.position }.mapIndexedNotNull { index, page ->
                val entry = page.processedEntry ?: page.originalEntry
                val file = File(work, entry)
                if (!file.exists()) return@mapIndexedNotNull null
                val bitmap = decodeSampled(file, maxDimension) ?: return@mapIndexedNotNull null
                PreviewPage(index, bitmap)
            }

            if (pages.isEmpty()) {
                return RemotePreview(documentId, manifest.name, emptyList(), "This backup has no readable pages")
            }
            return RemotePreview(documentId, manifest.name, pages)
        } finally {
            work.deleteRecursively()
        }
    }

    /**
     * A small picture of a backup, cached on disk under its `updatedAt` so a second visit to
     * the Drive tab costs nothing.
     */
    suspend fun thumbnailFor(backup: RemoteBackup, maxSize: Int = 320): File? {
        val dir = File(context.cacheDir, "drive-thumbs").apply { mkdirs() }
        val cached = File(dir, "${backup.documentId}-${backup.updatedAt}.jpg")
        if (cached.exists() && cached.length() > 0) return cached

        val files = listFiles() ?: return null
        val remote = files.firstOrNull { it.name == archiveName(backup.documentId) } ?: return null

        val work = File(cacheDir(), "thumb-${backup.documentId}").apply { mkdirs() }
        val zip = File(work, "backup.zip")
        try {
            if (!api.download(remote.id, zip)) return null
            val manifest = DocumentArchive.readManifest(zip)
                ?.let { DocumentArchive.parseManifest(it) } ?: return null
            val first = manifest.pages.minByOrNull { it.position } ?: return null
            val entry = first.processedEntry ?: first.originalEntry

            val bytes = DocumentArchive.readEntry(zip, entry) ?: return null
            val decoded = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
                .getOrNull() ?: return null

            val largest = maxOf(decoded.width, decoded.height)
            val scaled = if (largest > maxSize) {
                val ratio = maxSize.toFloat() / largest
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * ratio).toInt().coerceAtLeast(1),
                    (decoded.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                decoded
            }

            runCatching {
                java.io.FileOutputStream(cached).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
                }
            }.getOrNull() ?: return null

            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()

            // Old thumbnails for the same scan (from an earlier version of it) are dead weight.
            dir.listFiles()?.forEach { file ->
                if (file.name.startsWith("${backup.documentId}-") && file.name != cached.name) {
                    runCatching { file.delete() }
                }
            }
            return cached
        } finally {
            work.deleteRecursively()
        }
    }

    private fun decodeSampled(file: File, maxDimension: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        var largest = maxOf(bounds.outWidth, bounds.outHeight)
        while (largest / 2 >= maxDimension && sample < 8) {
            largest /= 2
            sample *= 2
        }
        BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        )
    }.getOrNull()

    // ------------------------------------------------------------------ folders

    data class FolderSyncResult(val created: Int, val error: String? = null)

    /**
     * Makes sure every folder on the phone exists as a folder in Drive.
     *
     * Runs before a backup and whenever a folder is created, so the Drive side never lags far
     * behind the phone. Each folder's Drive id is stored, so a second run is a no-op.
     */
    suspend fun syncFolders(onProgress: (String) -> Unit = {}): FolderSyncResult {
        val folders = repository.getFolders()
        if (folders.isEmpty()) return FolderSyncResult(0)

        val pending = folders.filter { it.driveFolderId.isNullOrBlank() }
        if (pending.isEmpty()) return FolderSyncResult(0)

        onProgress("Creating folders in Drive…")
        var created = 0
        for (folder in pending) {
            val id = api.createVisibleFolder(folder.name)
            if (id != null) {
                repository.markFolderSynced(folder.id, id)
                created++
            }
        }
        return FolderSyncResult(created, if (created == 0) api.lastError else null)
    }

    /** The Drive folder for a phone folder, created on the spot the first time it is needed. */
    private suspend fun driveFolderFor(document: DocumentEntity): String? {
        val folderId = document.folderId ?: return null
        val folder = repository.getFolder(folderId) ?: return null
        folder.driveFolderId?.takeIf { it.isNotBlank() }?.let { return it }
        val created = api.createVisibleFolder(folder.name) ?: return null
        repository.markFolderSynced(folder.id, created)
        return created
    }

    // ------------------------------------------------------------------ backup

    suspend fun backup(onProgress: (String) -> Unit = {}): BackupResult {
        val local = repository.allDocuments()
        if (local.isEmpty()) return BackupResult(0, 0, 0, 0)

        onProgress("Checking what is already in Drive…")
        runCatching { syncFolders(onProgress) }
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
        var namesChanged = false

        local.forEachIndexed { position, document ->
            val entry = index.documents[document.id]
            if (entry != null && entry.updatedAt == document.updatedAt && entry.size > 0) {
                // Unchanged scan: no upload, but the name in Drive is kept in step with a rename.
                if (entry.name != document.name) {
                    index.documents[document.id] = entry.copy(name = document.name)
                    namesChanged = true
                }
                skipped++
                return@forEachIndexed
            }

            onProgress("Uploading ${document.name} (${position + 1} of ${local.size})…")
            val zip = buildArchive(document) ?: run {
                failed++
                return@forEachIndexed
            }

            val fileName = archiveName(document.id)
            // A scan that sits in a phone folder is filed in the matching Drive folder, so the
            // folder structure the user built on the phone is the one they see in Drive.
            val parentFolderId = runCatching { driveFolderFor(document) }.getOrNull()
            val uploadedFile = if (entry?.fileId.isNullOrBlank()) {
                api.uploadNewInto(fileName, ZIP_MIME, zip, parentFolderId)
            } else {
                val updated = api.update(entry.fileId, ZIP_MIME, zip)
                if (updated) {
                    if (parentFolderId != null) {
                        runCatching { api.moveTo(entry.fileId, parentFolderId) }
                    }
                    DriveFile(entry.fileId, fileName, 0L, zip.length())
                } else {
                    null
                }
            }
            zip.delete()

            if (uploadedFile == null) {
                failed++
            } else {
                uploaded++
                index.documents[document.id] = RemoteEntry(
                    fileId = uploadedFile.id,
                    updatedAt = document.updatedAt,
                    size = 1,
                    name = document.name
                )
            }
        }

        if (uploaded > 0 || namesChanged || indexFile == null) {
            writeIndex(index, indexFile?.id)
        }

        // Saved signatures and stamps travel with the scans, so a new phone gets both.
        onProgress("Syncing signatures and stamps…")
        runCatching { syncMarks() }

        if (failed == 0) lastBackupAt = System.currentTimeMillis()
        runCatching { refreshAccount() }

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

        // Signatures and stamps come back too, so a new phone can sign straight away.
        onProgress("Bringing back signatures and stamps\u2026")
        runCatching { syncMarks() }
        runCatching { refreshAccount() }

        if (restored > 0) lastBackupAt = System.currentTimeMillis()
        return RestoreResult(restored, skipped, failed)
    }

    // -------------------------------------------------------------------- marks

    data class MarksResult(val uploaded: Int, val downloaded: Int, val error: String? = null)

    /**
     * Saved signatures and stamps, synced in both directions.
     *
     * They live next to the scans in the same hidden folder, as `mark-<id>.png` plus a small
     * `pocketscan-marks.json` that carries the name and kind — so a stamp made on one phone
     * appears on the next one, and nothing is re-uploaded that Drive already has.
     */
    suspend fun syncMarks(): MarksResult {
        val files = listFiles() ?: return MarksResult(0, 0, "Couldn't reach Google Drive")
        val marksIndexFile = files.firstOrNull { it.name == MARKS_INDEX_NAME }
        val index = readMarksIndex(marksIndexFile)
        val marksIndex = index.marks
        val remoteMarks = files.filter { it.name.startsWith(MARK_PREFIX) }

        val local = stampStore.list()
        var uploaded = 0
        var downloaded = 0

        // this phone → Drive
        for (stamp in local) {
            val fileName = "$MARK_PREFIX${stamp.id}.png"
            if (remoteMarks.any { it.name == fileName }) continue
            val bytes = stampStore.readBytes(stamp) ?: continue
            val temp = File(cacheDir(), fileName)
            if (!runCatching { temp.writeBytes(bytes) }.isSuccess) continue
            val result = api.uploadNew(fileName, PNG_MIME, temp)
            temp.delete()
            if (result != null) {
                uploaded++
                marksIndex[stamp.id] = MarkEntry(stamp.name, stamp.kind.name, stamp.createdAt)
            }
        }

        // Drive → this phone
        for ((id, entry) in marksIndex) {
            if (local.any { it.id == id }) continue
            val remote = remoteMarks.firstOrNull { it.name == "$MARK_PREFIX$id.png" } ?: continue
            val temp = File(cacheDir(), "download-$id.png")
            val ok = api.download(remote.id, temp)
            val bytes = if (ok) runCatching { temp.readBytes() }.getOrNull() else null
            temp.delete()
            if (bytes == null) continue
            val restored = stampStore.restore(
                id = id,
                name = entry.name,
                kind = StampKind.fromName(entry.kind),
                bytes = bytes,
                createdAt = entry.createdAt
            )
            if (restored != null) downloaded++
        }

        // this phone → Drive, or Drive → this phone, for the automatic-logo setting
        var settingChanged = false
        val localSetting = logoPreferences?.read()
        val remoteSetting = index.autoLogo
        when {
            localSetting != null && localSetting != remoteSetting -> {
                index.autoLogo = localSetting
                settingChanged = true
            }

            // A fresh phone (or a cleared setting): adopt Drive's, but only once the logo
            // itself has actually arrived, otherwise it would point at nothing.
            localSetting == null && remoteSetting != null && remoteSetting.enabled -> {
                val logoHere = stampStore.list().any { it.id == remoteSetting.stampId }
                if (logoHere) logoPreferences?.write(remoteSetting)
            }
        }

        if (uploaded > 0 || settingChanged || (marksIndexFile == null && marksIndex.isNotEmpty())) {
            writeMarksIndex(marksIndex, marksIndexFile?.id, index.autoLogo)
        }
        return MarksResult(uploaded, downloaded)
    }

    private fun readMarksIndex(file: DriveFile?): MarksIndex {
        val result = MarksIndex()
        if (file == null) return result
        val target = File(cacheDir(), "marks-index.json")
        if (!api.download(file.id, target)) return result
        val json = runCatching { JSONObject(target.readText()) }.getOrNull()
        target.delete()
        json?.optJSONObject("autoLogo")?.let { setting ->
            val stampId = setting.optString("stampId")
            if (stampId.isNotBlank()) {
                result.autoLogo = LogoPreferences.AutoLogoSetting(
                    enabled = setting.optBoolean("enabled"),
                    stampId = stampId,
                    corner = setting.optString("corner"),
                    size = setting.optDouble("size", 0.22).toFloat()
                )
            }
        }
        val marks = json?.optJSONArray("marks") ?: return result
        for (position in 0 until marks.length()) {
            val item = marks.optJSONObject(position) ?: continue
            val id = item.optString("id")
            if (id.isBlank()) continue
            result.marks[id] = MarkEntry(
                name = item.optString("name"),
                kind = item.optString("kind"),
                createdAt = item.optLong("createdAt")
            )
        }
        return result
    }

    private fun writeMarksIndex(
        marks: Map<String, MarkEntry>,
        existingId: String?,
        autoLogo: LogoPreferences.AutoLogoSetting? = null
    ) {
        val json = JSONObject().apply {
            put("version", 2)
            autoLogo?.let { setting ->
                put("autoLogo", JSONObject().apply {
                    put("enabled", setting.enabled)
                    put("stampId", setting.stampId)
                    put("corner", setting.corner)
                    put("size", setting.size.toDouble())
                })
            }
            put("marks", JSONArray().apply {
                marks.forEach { (id, entry) ->
                    put(JSONObject().apply {
                        put("id", id)
                        put("name", entry.name)
                        put("kind", entry.kind)
                        put("createdAt", entry.createdAt)
                    })
                }
            })
        }
        val file = File(cacheDir(), MARKS_INDEX_NAME)
        runCatching { file.writeText(json.toString()) }
        if (existingId.isNullOrBlank()) {
            api.uploadNew(MARKS_INDEX_NAME, JSON_MIME, file)
        } else {
            api.update(existingId, JSON_MIME, file)
        }
        file.delete()
    }

    private data class MarkEntry(
        val name: String,
        val kind: String,
        val createdAt: Long
    )

    /** The marks index file: the marks themselves plus the automatic-logo setting. */
    private class MarksIndex(
        val marks: MutableMap<String, MarkEntry> = LinkedHashMap(),
        var autoLogo: LogoPreferences.AutoLogoSetting? = null
    )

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

        // Labels and the folder travel *inside* the archive, by name: a folder row on the next
        // phone is a different row, so the name is the only thing that can be matched.
        val folderName = document.folderId
            ?.let { folderId -> repository.getFolder(folderId)?.name }

        val manifest = DocumentArchive.manifestOf(
            documentId = document.id,
            name = document.name,
            createdAt = document.createdAt,
            updatedAt = document.updatedAt,
            pages = manifestPages,
            tags = document.tags,
            folderName = folderName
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
                    size = item.optLong("size"),
                    name = item.optString("name")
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
                        put("name", entry.name)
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

    private data class RemoteEntry(
        val fileId: String,
        val updatedAt: Long,
        val size: Long,
        /** The scan's name at backup time — keeps Drive readable on a phone without the scan. */
        val name: String = ""
    )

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
        const val MARKS_INDEX_NAME = "pocketscan-marks.json"
        const val MARK_PREFIX = "mark-"
        const val KEY_ACCOUNT_EMAIL = "account_email"
        const val KEY_ACCOUNT_NAME = "account_name"
        const val ZIP_MIME = "application/zip"
        const val JSON_MIME = "application/json"
        const val PNG_MIME = "image/png"
    }
}
