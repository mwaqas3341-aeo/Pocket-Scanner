package com.pocketscan.app.backup

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** One file in Drive's hidden app-data folder. */
data class DriveFile(val id: String, val name: String, val modifiedTime: Long, val size: Long)

/**
 * The handful of Drive calls PocketScan needs — list, upload, download, delete — all confined
 * to **appDataFolder**, the private per-app area of the user's Drive.
 *
 * Uploads stream from a file rather than a byte array (a 40-page backup is tens of megabytes),
 * and everything returns null / false instead of throwing: a backup that fails because the
 * phone is offline must never look like a crash.
 */
class DriveApi(private val tokenProvider: () -> String?) {

    fun list(): List<DriveFile>? = runCatching {
        val response = request(
            url = "$BASE/files?spaces=appDataFolder&pageSize=1000" +
                "&fields=files(id,name,modifiedTime,size)",
            method = "GET"
        ) ?: return@runCatching null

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

    /** Creates a file in the app-data folder. */
    fun uploadNew(name: String, mimeType: String, file: File): DriveFile? = runCatching {
        val metadata = JSONObject().apply {
            put("name", name)
            put("parents", org.json.JSONArray().put("appDataFolder"))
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

    // ------------------------------------------------------------------ plumbing

    private fun request(
        url: String,
        method: String,
        contentType: String? = null
    ): String? = runCatching {
        val connection = open(url, method)
        contentType?.let { connection.setRequestProperty("Content-Type", it) }
        readResponse(connection)
    }.getOrNull()

    private fun readResponse(connection: HttpURLConnection): String? {
        val code = connection.responseCode
        if (code !in 200..299) {
            connection.errorStream?.close()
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

    private companion object {
        const val BASE = "https://www.googleapis.com/drive/v3"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        const val BOUNDARY = "pocketscan-boundary"
    }
}
