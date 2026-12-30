package com.pocketscan.app.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** A published GitHub release. */
data class UpdateInfo(
    val versionName: String,
    val title: String,
    val notes: String,
    val releaseUrl: String,
    val downloadUrl: String?,
    val publishedAt: String?
)

/**
 * Reads the newest release of the project from the public GitHub API.
 *
 * `GET https://api.github.com/repos/{owner}/{repo}/releases/latest`
 *
 * No API key needed (unauthenticated limit is 60 requests/hour per IP, and we only
 * check every few hours). Never throws: any network problem simply means "no update
 * information", which the UI treats as "nothing to do".
 */
class UpdateChecker(
    private val owner: String,
    private val repo: String
) {

    suspend fun fetchLatest(): UpdateInfo? = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val url = URL("https://api.github.com/repos/$owner/$repo/releases/latest")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
                // GitHub rejects requests without a User-Agent.
                setRequestProperty("User-Agent", "PocketScan-Android")
            }

            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null

            val body = connection.inputStream.bufferedReader().use { it.readText() }
            parse(body)
        } catch (t: Throwable) {
            null
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    private fun parse(body: String): UpdateInfo? {
        return try {
            val json = JSONObject(body)
            val tag = json.optString("tag_name")
            if (tag.isBlank()) return null

            val version = tag.removePrefix("v").removePrefix("V")
            val title = json.optString("name").ifBlank { "PocketScan $version" }
            val notes = json.optString("body")
            val releaseUrl = json.optString("html_url")
            val publishedAt = json.optString("published_at").ifBlank { null }

            var apkUrl: String? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (index in 0 until assets.length()) {
                    val asset = assets.getJSONObject(index)
                    val name = asset.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url").ifBlank { null }
                        break
                    }
                }
            }

            UpdateInfo(
                versionName = version,
                title = title,
                notes = notes,
                releaseUrl = releaseUrl,
                downloadUrl = apkUrl,
                publishedAt = publishedAt
            )
        } catch (t: Throwable) {
            null
        }
    }
}
