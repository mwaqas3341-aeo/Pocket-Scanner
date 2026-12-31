package com.pocketscan.app.backup

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** The Google account the backups belong to, so the app can name it instead of saying "connected". */
data class DriveAccount(val email: String, val displayName: String)

/** One file in the backup area. */
data class DriveFile(
    val id: String,
    val name: String,
    val modifiedTime: Long,
    val size: Long,
    /** Empty for files; the folder mime type for folders. */
    val mimeType: String = "",
    /** Name of the folder it sits in, when it was found inside the visible mirror. */
    val folderName: String? = null
)

/**
 * Where the backups live.
 *
 * [APPDATA] is the hidden per-app folder (`drive.appdata`): invisible in the user's Drive and
 * unreadable by anyone else — the preferred place. [FOLDER] is a normal "PocketScan" folder in
 * the user's own Drive (`drive.file`), used as a fallback when a Google account or a Workspace
 * policy refuses the app-data folder. The fallback is visible to the user, which is stated in
 * the backup screen the moment it happens.
 */
enum class DriveMode { APPDATA, FOLDER }

/**
 * The handful of Drive calls PocketScan needs — list, upload, download, delete — all confined
 * to **appDataFolder**, the private per-app area of the user's Drive.
 *
 * Uploads stream from a file rather than a byte array (a 40-page backup is tens of megabytes),
 * and everything returns null / false instead of throwing: a backup that fails because the
 * phone is offline must never look like a crash.
 */
class DriveApi(private val tokenProvider: () -> String?) {

    /** Google's mime type for a folder, used when mirroring the phone's folders. */
    private val FOLDER_MIME: String = "application/vnd.google-apps.folder"

    /** Tried first; [DriveBackupManager] falls back to [DriveMode.FOLDER] when it is refused. */
    var mode: DriveMode = DriveMode.APPDATA
        private set

    @Volatile
    private var folderId: String? = null

    fun useFolderMode() {
        mode = DriveMode.FOLDER
    }

    fun useAppDataMode() {
        mode = DriveMode.APPDATA
    }

    /**
     * The reason the last call failed, in words Google supplied ("HTTP 403 — Google Drive API
     * has not been used in project 123 before or it is disabled"). Kept because "Couldn't reach
     * Google Drive" on its own is impossible to debug from a phone.
     */
    @Volatile
    var lastError: String? = null
        private set

    fun list(): List<DriveFile>? = runCatching {
        val query = when (mode) {
            DriveMode.APPDATA ->
                "$BASE/files?spaces=appDataFolder&pageSize=1000" +
                    "&fields=files(id,name,modifiedTime,size)"
            DriveMode.FOLDER -> {
                val parent = folderId ?: ensureFolder() ?: return@runCatching null
                "$BASE/files?pageSize=1000&fields=files(id,name,modifiedTime,size)" +
                    "&q=" + java.net.URLEncoder.encode("'$parent' in parents and trashed=false", "UTF-8")
            }
        }
        val response = request(url = query, method = "GET") ?: return@runCatching null

        lastError = null
        val files = JSONObject(response).optJSONArray("files") ?: return@runCatching emptyList()
        (0 until files.length()).mapNotNull { index ->
            val json = files.optJSONObject(index) ?: return@mapNotNull null
            DriveFile(
                id = json.optString("id"),
                name = json.optString("name"),
                modifiedTime = 0L,
                size = json.optString("size").toLongOrNull() ?: 0L
            )
        }
    }.getOrNull()

    /** Creates a file in the app-data folder (or the visible PocketScan folder in fallback mode). */
    fun uploadNew(name: String, mimeType: String, file: File): DriveFile? = runCatching {
        val parent = when (mode) {
            DriveMode.APPDATA -> "appDataFolder"
            DriveMode.FOLDER -> folderId ?: ensureFolder() ?: return@runCatching null
        }
        uploadTo(name, mimeType, file, parent)
    }.getOrNull()

    /**
     * Creates a file inside a specific folder — used to file a scan in the Drive folder that
     * mirrors the folder it sits in on the phone.
     */
    fun uploadNewInto(name: String, mimeType: String, file: File, parentId: String?): DriveFile? =
        if (parentId.isNullOrBlank()) uploadNew(name, mimeType, file)
        else runCatching { uploadTo(name, mimeType, file, parentId) }.getOrNull()

    private fun uploadTo(
        name: String,
        mimeType: String,
        file: File,
        parent: String
    ): DriveFile? = runCatching {
        val metadata = JSONObject().apply {
            put("name", name)
            put("parents", JSONArray().put(parent))
        }.toString()

        val prefix = buildString {
            append("--$BOUNDARY\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadata)
            append("\r\n--$BOUNDARY\r\n")
            append("Content-Type: $mimeType\r\n\r\n")
        }.toByteArray()
        val suffix = "\r\n--$BOUNDARY--\r\n".toByteArray()

        val url = "$UPLOAD/files?uploadType=multipart&fields=id,name,size"
        val connection = open(url, "POST")
        connection.setRequestProperty("Content-Type", "multipart/related; boundary=$BOUNDARY")
        connection.doOutput = true
        val length = prefix.size + file.length() + suffix.size
        connection.setFixedLengthStreamingMode(length)
        connection.outputStream.use { out ->
            out.write(prefix)
            file.inputStream().use { it.copyTo(out) }
            out.write(suffix)
        }
        val response = readResponse(connection) ?: return@runCatching null
        val json = JSONObject(response)
        DriveFile(
            id = json.optString("id"),
            name = json.optString("name"),
            modifiedTime = 0L,
            size = json.optString("size").toLongOrNull() ?: 0L
        )
    }.getOrNull()

    /**
     * Uploads a CSV and lets Drive turn it into a real Google Sheet.
     *
     * Two-step on purpose: the first attempt asks Drive to **convert** the upload
     * (`mimeType = application/vnd.google-apps.spreadsheet`), which is a Drive operation and
     * therefore works with the `drive.file` permission the app already holds — no extra
     * Google Sheets permission and no second sign-in. If the account refuses the conversion,
     * the same bytes are uploaded as a plain `.csv`, which the Sheets app opens and imports
     * with one tap. The user gets a spreadsheet either way.
     *
     * [url] is Drive's own web link, so "open" can hand it straight to a browser or the
     * Sheets app without knowing any file ids.
     */
    fun createSpreadsheet(name: String, csv: File): SheetLink? = runCatching {
        val parent = ensureFolder() ?: return@runCatching null
        val title = name.trim().ifBlank { "PocketScan table" }
        createSheetFile(title, csv, parent, convert = true)
            ?: createSheetFile(title, csv, parent, convert = false)
    }.getOrNull()

    private fun createSheetFile(
        name: String,
        csv: File,
        parent: String,
        convert: Boolean
    ): SheetLink? = runCatching {
        val metadata = JSONObject().apply {
            put("name", if (convert) name else "$name.csv")
            put("parents", JSONArray().put(parent))
            if (convert) put("mimeType", SHEET_MIME)
        }.toString()

        val prefix = buildString {
            append("--$BOUNDARY\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadata)
            append("\r\n--$BOUNDARY\r\n")
            append("Content-Type: text/csv\r\n\r\n")
        }.toByteArray()
        val suffix = "\r\n--$BOUNDARY--\r\n".toByteArray()

        val connection = open("$UPLOAD/files?uploadType=multipart&fields=id,name,webViewLink", "POST")
        connection.setRequestProperty("Content-Type", "multipart/related; boundary=$BOUNDARY")
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(prefix.size + csv.length() + suffix.size)
        connection.outputStream.use { out ->
            out.write(prefix)
            csv.inputStream().use { it.copyTo(out) }
            out.write(suffix)
        }
        val response = readResponse(connection) ?: return@runCatching null
        val json = JSONObject(response)
        val id = json.optString("id")
        if (id.isBlank()) return@runCatching null
        SheetLink(
            id = id,
            name = json.optString("name").ifBlank { name },
            url = json.optString("webViewLink"),
            converted = convert
        )
    }.getOrNull()

    /** Replaces an existing file's content; the id stays the same, so the index never goes stale. */
    fun update(id: String, mimeType: String, file: File): Boolean = runCatching {
        val connection = open("$UPLOAD/files/$id?uploadType=media&fields=id", "PATCH")
        connection.setRequestProperty("Content-Type", mimeType)
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(file.length())
        connection.outputStream.use { out -> file.inputStream().use { it.copyTo(out) } }
        readResponse(connection) != null
    }.getOrElse { false }

    /** Streams a file down into [target]; true when the whole body arrived. */
    fun download(id: String, target: File): Boolean = runCatching {
        val connection = open("$BASE/files/$id?alt=media", "GET")
        val code = connection.responseCode
        if (code !in 200..299) {
            connection.errorStream?.close()
            connection.disconnect()
            return@runCatching false
        }
        target.parentFile?.mkdirs()
        connection.inputStream.use { input ->
            FileOutputStream(target).use { output -> input.copyTo(output) }
        }
        connection.disconnect()
        target.length() > 0
    }.getOrElse { false }

    fun delete(id: String): Boolean = runCatching {
        request("$BASE/files/$id", "DELETE") != null
    }.getOrElse { false }

    /**
     * Finds (or creates) the visible "PocketScan" folder used by [DriveMode.FOLDER].
     * Only files this app created are visible with `drive.file`, so the search is narrow.
     */
    fun ensureFolder(): String? {
        folderId?.let { return it }
        return runCatching {
            val query = java.net.URLEncoder.encode(
                "mimeType='application/vnd.google-apps.folder' and name='PocketScan' " +
                    "and trashed=false",
                "UTF-8"
            )
            val existing = request(
                "$BASE/files?fields=files(id,name)&pageSize=10&q=$query",
                "GET"
            )?.let { JSONObject(it).optJSONArray("files") }
            existing?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }?.let {
                folderId = it
                return@runCatching it
            }

            val metadata = JSONObject().apply {
                put("name", "PocketScan")
                put("mimeType", "application/vnd.google-apps.folder")
            }.toString()
            val created = request(
                url = "$BASE/files?fields=id",
                method = "POST",
                contentType = "application/json",
                body = metadata.toByteArray()
            )
            JSONObject(created ?: return@runCatching null).optString("id")
                .takeIf { it.isNotBlank() }
                ?.also { folderId = it }
        }.getOrNull()
    }

    /** Lists the children of one folder (folders included, so the tree can be walked). */
    private fun listChildren(parentId: String): List<DriveFile>? = runCatching {
        val query = java.net.URLEncoder.encode(
            "'$parentId' in parents and trashed=false",
            "UTF-8"
        )
        val body = request(
            "$BASE/files?pageSize=1000&fields=files(id,name,modifiedTime,size,mimeType)&q=$query",
            "GET"
        ) ?: return@runCatching null
        val files = JSONObject(body).optJSONArray("files") ?: return@runCatching emptyList()
        (0 until files.length()).mapNotNull { index ->
            val json = files.optJSONObject(index) ?: return@mapNotNull null
            DriveFile(
                id = json.optString("id"),
                name = json.optString("name"),
                modifiedTime = 0L,
                size = json.optString("size").toLongOrNull() ?: 0L,
                mimeType = json.optString("mimeType")
            )
        }
    }.getOrNull()

    private fun escapeName(name: String): String = name.replace("'", "\\'")

    /**
     * Finds (or creates) a folder called [name] inside [parentId].
     *
     * This is what makes the phone's folders appear in Drive as folders: the first sync of a
     * folder creates it, and the id is remembered so it is never duplicated.
     */
    fun ensureSubFolder(parentId: String, name: String): String? = runCatching {
        val wanted = name.trim().ifBlank { "Folder" }
        val query = java.net.URLEncoder.encode(
            "mimeType='$FOLDER_MIME' and name='${escapeName(wanted)}' " +
                "and '$parentId' in parents and trashed=false",
            "UTF-8"
        )
        val existing = request(
            "$BASE/files?fields=files(id,name)&pageSize=10&q=$query",
            "GET"
        )?.let { JSONObject(it).optJSONArray("files") }
        existing?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }?.let {
            return@runCatching it
        }

        val metadata = JSONObject().apply {
            put("name", wanted)
            put("mimeType", FOLDER_MIME)
            put("parents", JSONArray().put(parentId))
        }.toString()
        val created = request(
            url = "$BASE/files?fields=id",
            method = "POST",
            contentType = "application/json",
            body = metadata.toByteArray()
        )
        JSONObject(created ?: return@runCatching null).optString("id").takeIf { it.isNotBlank() }
    }.getOrNull()

    /** Creates a folder with this name at the top of the visible PocketScan folder. */
    fun createVisibleFolder(name: String): String? =
        ensureFolder()?.let { root -> ensureSubFolder(root, name) }

    /**
     * Every file inside the visible PocketScan folder and one level of folders below it —
     * the mirror of the phone's folders. Empty when the app is using the hidden app-data area
     * and nothing has ever been filed.
     */
    fun listVisibleTree(): List<DriveFile> = runCatching {
        val root = ensureFolder() ?: return@runCatching emptyList()
        val children = listChildren(root) ?: return@runCatching emptyList()
        val out = ArrayList<DriveFile>()
        children.forEach { child ->
            if (child.mimeType == FOLDER_MIME) {
                listChildren(child.id)?.forEach { file ->
                    out += file.copy(folderName = child.name)
                }
            } else if (child.name.startsWith("scan-")) {
                out += child
            }
        }
        out
    }.getOrDefault(emptyList())

    /** Moves a file into [parentId], which is what "changed folder on the phone" becomes. */
    fun moveTo(id: String, parentId: String): Boolean = runCatching {
        val current = request("$BASE/files/$id?fields=parents", "GET")
            ?.let { JSONObject(it).optJSONArray("parents") }
            ?.let { parents -> (0 until parents.length()).map { parents.optString(it) } }
            .orEmpty()
        val remove = current.joinToString(",")
        val url = "$BASE/files/$id?addParents=$parentId" +
            (if (remove.isNotBlank()) "&removeParents=$remove" else "") +
            "&fields=id,parents"
        request(url, "PATCH", "application/json", "{}".toByteArray()) != null
    }.getOrElse { false }

    /**
     * A short, paste-able check of the whole chain: does the token carry the Drive app-data
     * scope, is the Drive API enabled for the project the client belongs to, and can the hidden
     * folder be listed. The backup screen shows this so a failure here doesn't need a cable or a
     * Play Console build to explain itself.
     */
    /** Which Google account the current token belongs to, e.g. for the Profile tab. */
    fun account(): DriveAccount? = runCatching {
        val body = request("$BASE/about?fields=user(displayName,emailAddress)", "GET")
            ?: return null
        val user = JSONObject(body).optJSONObject("user") ?: return null
        val email = user.optString("emailAddress")
        if (email.isBlank()) {
            null
        } else {
            DriveAccount(email = email, displayName = user.optString("displayName"))
        }
    }.getOrNull()

    fun diagnose(): String {
        val token = tokenProvider()
            ?: return "Not signed in to Google Drive yet."

        val report = StringBuilder()

        val tokenInfo = runCatching { plainGet("$TOKENINFO?access_token=$token") }.getOrNull()
        if (tokenInfo == null) {
            report.appendLine("Token check: failed (the access token was rejected)")
        } else {
            val json = runCatching { JSONObject(tokenInfo) }.getOrNull()
            val scopes = json?.optString("scope").orEmpty()
            val expires = json?.optString("expires_in").orEmpty()
            report.appendLine("Token check: OK")
            report.appendLine("  scopes: ${scopes.ifBlank { "(none reported)" }}")
            report.appendLine("  expires in: ${expires.ifBlank { "?" }}s")
            if (!scopes.contains("drive.appdata")) {
                report.appendLine("  ⚠ drive.appdata is NOT in the granted scopes")
            }
            json?.optString("aud")?.takeIf { it.isNotBlank() }?.let {
                report.appendLine("  client id (aud): $it")
            }
        }

        report.appendLine()
        lastError = null
        val about = runCatching {
            request("$BASE/about?fields=user(displayName,emailAddress)", "GET")
        }.getOrNull()
        if (about == null) {
            report.appendLine("Drive API: FAILED — ${lastError ?: "no response"}")
            report.appendLine()
            report.appendLine(
                "If that error names a project number, compare it with the first digits of the " +
                    "client id above: when they differ, the OAuth client was created in a " +
                    "different Google Cloud project than the one where the Drive API is enabled."
            )
        } else {
            val email = runCatching {
                JSONObject(about).optJSONObject("user")?.optString("emailAddress")
            }.getOrNull()
            report.appendLine("Drive API: OK (${email ?: "account not reported"})")
        }

        lastError = null
        val files = list()
        if (files == null) {
            report.appendLine("Folder listing: FAILED — ${lastError ?: "no response"}")
        } else {
            report.appendLine(
                "Backup location: " + when (mode) {
                    DriveMode.APPDATA -> "hidden app folder (drive.appdata)"
                    DriveMode.FOLDER -> "visible \"PocketScan\" folder (drive.file)"
                }
            )
            report.appendLine("Folder listing: OK — ${files.size} file(s)")
            files.take(5).forEach { report.appendLine("  • ${it.name}") }
        }
        return report.toString().trim()
    }

    private fun plainGet(url: String): String? {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 20_000
        }
        val code = connection.responseCode
        val text = if (code in 200..299) {
            connection.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
        } else {
            connection.errorStream?.use { String(it.readBytes(), Charsets.UTF_8) }
        }
        connection.disconnect()
        return if (code in 200..299) text else null
    }

    /** "HTTP 403 — Google Drive API has not been used in project …" */
    private fun describeError(code: Int, body: String?): String {
        val googleMessage = body?.let {
            runCatching {
                JSONObject(it).optJSONObject("error")?.optString("message")
            }.getOrNull()
        }
        val detail = when {
            !googleMessage.isNullOrBlank() -> googleMessage
            body.isNullOrBlank() -> "no details from Google"
            else -> body.take(300)
        }
        val hint = when (code) {
            401 -> " — the Google sign-in expired; tap Connect again"
            403 -> " — the Drive API is probably not enabled for this project, or the " +
                "drive.appdata scope was not granted"
            404 -> " — the file is no longer in the app folder"
            else -> ""
        }
        return "HTTP $code — $detail$hint"
    }

    // ------------------------------------------------------------------ plumbing

    private fun request(
        url: String,
        method: String,
        contentType: String? = null,
        body: ByteArray? = null
    ): String? = runCatching {
        val connection = open(url, method)
        contentType?.let { connection.setRequestProperty("Content-Type", it) }
        if (body != null) {
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
        }
        readResponse(connection)
    }.getOrNull()

    private fun readResponse(connection: HttpURLConnection): String? {
        val code = connection.responseCode
        if (code !in 200..299) {
            val body = runCatching {
                connection.errorStream?.use { String(it.readBytes(), Charsets.UTF_8) }
            }.getOrNull()
            lastError = describeError(code, body)
            connection.disconnect()
            return null
        }
        val text = connection.inputStream.use { stream ->
            ByteArrayOutputStream().also { buffer -> stream.copyTo(buffer) }.toString("UTF-8")
        }
        connection.disconnect()
        return text
    }

    private fun open(url: String, method: String): HttpURLConnection {
        val token = tokenProvider()
            ?: throw IllegalStateException("Not signed in to Google Drive")
        return (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 30_000
            readTimeout = 120_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
        }
    }

    /** Where a freshly created spreadsheet can be opened. */
    data class SheetLink(
        val id: String,
        val name: String,
        val url: String,
        /** True when Drive converted it to a Google Sheet, false when it went up as CSV. */
        val converted: Boolean
    )

    private companion object {
        const val SHEET_MIME = "application/vnd.google-apps.spreadsheet"
        const val BASE = "https://www.googleapis.com/drive/v3"
        const val TOKENINFO = "https://oauth2.googleapis.com/tokeninfo"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        const val BOUNDARY = "pocketscan-boundary"
    }
}
