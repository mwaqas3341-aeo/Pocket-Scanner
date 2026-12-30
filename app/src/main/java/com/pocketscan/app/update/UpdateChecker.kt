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
 * What the checker managed to find, plus a human-readable trail of what it tried.
 *
 * The trail is not decoration: on networks where `api.github.com` is blocked (it happens),
 * the app used to fail completely silently — "no update" and "no internet" looked
 * identical. Now the manual check shows this list, so a support question like "the popup
 * never appears" can be answered from the phone itself.
 */
data class UpdateCheckResult(
    val info: UpdateInfo?,
    val attempts: List<String>
) {
    val report: String get() = attempts.joinToString("\n")
}

/**
 * Reads the newest release of the project from GitHub.
 *
 * Two independent sources, tried in order:
 *
 *  1. `GET https://api.github.com/repos/{owner}/{repo}/releases/latest` — the JSON API,
 *     gives the notes and the exact asset URL.
 *  2. `GET https://github.com/{owner}/{repo}/releases/latest` — the ordinary web page,
 *     which redirects to `/releases/tag/vX.Y.Z`. If `api.github.com` is blocked by the
 *     network but `github.com` works (a real situation on some ISPs), this still finds
 *     the new version, and the APK URL is predictable from the release workflow.
 *
 * Never throws: any network problem simply means "no update information", recorded in
 * [UpdateCheckResult.attempts].
 */
class UpdateChecker(
    private val owner: String,
    private val repo: String
) {

    suspend fun fetchLatest(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val attempts = mutableListOf<String>()

        val fromApi = runCatching { fetchFromApi(attempts) }.getOrNull()
        if (fromApi != null) return@withContext UpdateCheckResult(fromApi, attempts)

        val fromWeb = runCatching { fetchFromWeb(attempts) }.getOrNull()
        UpdateCheckResult(fromWeb, attempts)
    }

    // ------------------------------------------------------------------ source 1

    private fun fetchFromApi(attempts: MutableList<String>): UpdateInfo? {
        val url = "https://api.github.com/repos/$owner/$repo/releases/latest"
        val (code, body) = get(url, accept = "application/vnd.github+json")
        attempts += "api.github.com → HTTP $code"
        if (code != HttpURLConnection.HTTP_OK || body == null) return null

        val info = parseJson(body)
        if (info != null) attempts += "api.github.com → tag v${info.versionName}"
        return info
    }

    private fun parseJson(body: String): UpdateInfo? = try {
        val json = JSONObject(body)
        val tag = json.optString("tag_name")
        if (tag.isBlank()) {
            null
        } else {
            val version = normalize(tag)
            val title = json.optString("name").ifBlank { "PocketScan $version" }
            val notes = json.optString("body")
            val releaseUrl = json.optString("html_url").ifBlank { tagUrl(version) }
            val publishedAt = json.optString("published_at").ifBlank { null }

            var apkUrl: String? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (index in 0 until assets.length()) {
                    val asset = assets.getJSONObject(index)
                    if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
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
                downloadUrl = apkUrl ?: apkUrlFor(version),
                publishedAt = publishedAt
            )
        }
    } catch (t: Throwable) {
        null
    }

    // ------------------------------------------------------------------ source 2

    private fun fetchFromWeb(attempts: MutableList<String>): UpdateInfo? {
        val url = "https://github.com/$owner/$repo/releases/latest"
        val (code, body, location) = getWithLocation(url, accept = "text/html")
        attempts += "github.com → HTTP $code" + (location?.let { " → $it" } ?: "")

        val version = extractVersion(location) ?: body?.let { extractVersion(it) } ?: return null
        attempts += "github.com → tag v$version"

        return UpdateInfo(
            versionName = version,
            title = "PocketScan $version",
            // The web page is not parsed for notes; the popup simply omits that section.
            notes = "",
            releaseUrl = tagUrl(version),
            downloadUrl = apkUrlFor(version),
            publishedAt = null
        )
    }

    // ------------------------------------------------------------------ plumbing

    private data class Response(
        val code: Int,
        val body: String?,
        val location: String?
    )

    private fun get(url: String, accept: String): Pair<Int, String?> =
        getWithLocation(url, accept).let { it.code to it.body }

    private fun getWithLocation(url: String, accept: String): Response {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 12_000
                instanceFollowRedirects = false
                setRequestProperty("Accept", accept)
                // GitHub rejects requests without a User-Agent.
                setRequestProperty("User-Agent", "PocketScan-Android")
            }
            val code = connection.responseCode
            val location = connection.getHeaderField("Location")

            // 2xx → body from the input stream; 3xx/4xx/5xx → whatever error body exists.
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }
            Response(code, body, location)
        } catch (t: Throwable) {
            Response(-1, null, null)
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    private fun tagUrl(version: String) =
        "https://github.com/$owner/$repo/releases/tag/v$version"

    /** The release workflow always names the asset `PocketScan-<version>.apk`. */
    private fun apkUrlFor(version: String) =
        "https://github.com/$owner/$repo/releases/download/v$version/PocketScan-$version.apk"

    companion object {
        private val TAG_IN_URL = Regex("""/releases/tag/(v?[0-9][^"'\s?#]*)""")

        fun normalize(tag: String): String =
            tag.trim().removePrefix("v").removePrefix("V")

        /**
         * Pulls the version out of a redirect location (`.../releases/tag/v1.2.0`) or out of
         * the release page HTML, whichever we got. Returns null when nothing matches.
         */
        fun extractVersion(text: String?): String? {
            if (text.isNullOrBlank()) return null
            val match = TAG_IN_URL.find(text) ?: return null
            val version = normalize(match.groupValues[1])
            return if (version.firstOrNull()?.isDigit() == true) version else null
        }
    }
}
