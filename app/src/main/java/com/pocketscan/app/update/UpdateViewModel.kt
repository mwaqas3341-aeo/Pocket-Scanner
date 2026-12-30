package com.pocketscan.app.update

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** Where the in-app updater is in its little state machine. */
sealed interface DownloadState {
    data object Idle : DownloadState
    data class InProgress(val percent: Int) : DownloadState
    data object Ready : DownloadState
    data class Failed(val message: String) : DownloadState
}

/**
 * Drives the "update available" prompt.
 *
 * * Checks GitHub on launch and whenever the app comes back to the foreground, but at
 *   most once every [CHECK_INTERVAL_MS], so a fresh release is noticed the next time the
 *   user opens PocketScan instead of up to six hours later.
 * * Remembers the version the user chose to skip, so "Update later" isn't nagging them
 *   every time — only a *newer* release asks again.
 * * "Update now" downloads the APK with [DownloadManager] and hands it straight to the
 *   system installer (via our [FileProvider]); the browser is kept as a fallback for any
 *   step that the device refuses.
 * * Failures are silent: no update server reachable simply means no prompt.
 */
class UpdateViewModel(private val context: Context) : ViewModel() {

    data class UiState(
        val checking: Boolean = false,
        val available: UpdateInfo? = null,
        val installedVersion: String = BuildConfig.VERSION_NAME,
        val download: DownloadState = DownloadState.Idle,
        /** Set after a *manual* check so the user always sees an answer, success or not. */
        val manualReport: String? = null
    )

    private val prefs =
        context.getSharedPreferences("pocketscan_updates", Context.MODE_PRIVATE)

    private val checker = UpdateChecker(BuildConfig.GITHUB_OWNER, BuildConfig.GITHUB_REPO)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** Called when the app UI starts and every time it returns to the foreground. */
    fun checkIfDue() {
        val lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L)
        if (System.currentTimeMillis() - lastCheck < CHECK_INTERVAL_MS) return
        check(manual = false)
    }

    /** Called from the "Check for updates" menu item. */
    fun checkNow() {
        if (_state.value.checking) {
            Toast.makeText(context, "Already checking for updates…", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(context, CHECKING_MESSAGE, Toast.LENGTH_SHORT).show()
        check(manual = true)
    }

    private fun check(manual: Boolean) {
        if (_state.value.checking) return
        viewModelScope.launch {
            _state.update { it.copy(checking = true) }

            val result = checker.fetchLatest()
            val info = result.info
            prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()

            val newer = info != null && VersionCompare.isNewer(info.versionName, BuildConfig.VERSION_NAME)
            val skipped = prefs.getString(KEY_SKIPPED_VERSION, null)

            // A manual check ignores "Later": if the user explicitly asks, they get an answer.
            val shouldPrompt = newer && (manual || info?.versionName != skipped)

            _state.update {
                it.copy(
                    checking = false,
                    available = if (shouldPrompt) info else null,
                    manualReport = if (manual) buildReport(result) else it.manualReport
                )
            }
        }
    }

    /**
     * The text shown after a manual check.
     *
     * Wording is deliberately one-voiced: every line talks about "the developer's release
     * page" and only the *connection details* section mentions the site by name, so the check
     * no longer reads like two different things are happening ("checking GitHub" vs
     * "checking the developer"). The detail lines stay, because they are the only way to
     * diagnose "no popup appeared on my phone" without a cable.
     */
    private fun buildReport(result: UpdateCheckResult): String {
        val installed = BuildConfig.VERSION_NAME
        val info = result.info
        val versionLine = when {
            info == null -> "Latest from the developer: could not be read"
            else -> "Latest from the developer: ${info.versionName}"
        }
        val headline = when {
            info == null ->
                "The developer's release page could not be reached, so PocketScan can't tell " +
                    "whether a newer version exists."
            VersionCompare.isNewer(info.versionName, installed) ->
                "An update is available: version ${info.versionName}. You have $installed."
            else ->
                "You're up to date. Your $installed is the newest version the developer has " +
                    "published."
        }
        return buildString {
            appendLine("Installed: $installed")
            appendLine(versionLine)
            appendLine()
            appendLine(headline)
            appendLine()
            appendLine("Connection details:")
            result.attempts.forEach { appendLine("• $it") }
            if (info == null) {
                appendLine()
                append("HTTP -1 means the request never completed: the network blocked or")
                append(" timed out the connection. Wi-Fi and mobile data behave differently,")
                append(" so trying the other one is worth a shot.")
            }
        }
    }

    /** Copies the manual-check report so it can be pasted into a bug report. */
    fun copyReport() {
        val report = _state.value.manualReport ?: return
        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
        clipboard?.setPrimaryClip(
            android.content.ClipData.newPlainText("PocketScan update check", report)
        )
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }

    fun dismissReport() {
        _state.update { it.copy(manualReport = null) }
    }

    /** "Later" — remember this version so the dialog stays away until something newer ships. */
    fun remindLater() {
        _state.value.available?.versionName?.let { version ->
            prefs.edit().putString(KEY_SKIPPED_VERSION, version).apply()
        }
        _state.update { it.copy(available = null, download = DownloadState.Idle) }
    }

    /**
     * "Update now": download the release APK in the background, then open the installer.
     * Any failure (no DownloadManager, bad URL, permission) falls back to the browser.
     */
    fun startUpdate() {
        val info = _state.value.available ?: return

        // Already downloaded (the user dismissed the installer and came back) — just
        // hand the same file over again instead of downloading it twice.
        if (_state.value.download is DownloadState.Ready) {
            installDownloadedApk(info.versionName)
            return
        }

        val url = info.downloadUrl ?: return openInBrowser()

        val manager = context.getSystemService(DownloadManager::class.java)
            ?: return openInBrowser()

        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle("PocketScan ${info.versionName}")
            .setDescription("Downloading the update")
            .setMimeType(APK_MIME)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, apkRelativePath(info.versionName))

        val downloadId = runCatching { manager.enqueue(request) }.getOrNull()
            ?: return openInBrowser()

        _state.update { it.copy(download = DownloadState.InProgress(0)) }
        viewModelScope.launch { pollDownload(manager, downloadId, info.versionName) }
    }

    /** Retry after a failure, or the escape hatch from the dialog. */
    fun openInBrowser() {
        val info = _state.value.available ?: return
        val target = info.releaseUrl.ifBlank { null } ?: info.downloadUrl ?: return
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
        _state.update { it.copy(download = DownloadState.Idle) }
    }

    fun clearDownload() {
        _state.update { it.copy(download = DownloadState.Idle) }
    }

    private suspend fun pollDownload(
        manager: DownloadManager,
        downloadId: Long,
        versionName: String
    ) {
        while (true) {
            delay(POLL_INTERVAL_MS)
            val status = runCatching { queryStatus(manager, downloadId) }.getOrNull()
            when {
                status == null -> {
                    _state.update { it.copy(download = DownloadState.Failed("The download stopped")) }
                    return
                }

                status.status == DownloadManager.STATUS_SUCCESSFUL -> {
                    _state.update { it.copy(download = DownloadState.Ready) }
                    installDownloadedApk(versionName)
                    return
                }

                status.status == DownloadManager.STATUS_FAILED -> {
                    _state.update {
                        it.copy(download = DownloadState.Failed("The download failed"))
                    }
                    return
                }

                else -> {
                    val percent = if (status.total > 0) {
                        ((status.downloaded * 100) / status.total).toInt().coerceIn(0, 100)
                    } else {
                        0
                    }
                    _state.update { it.copy(download = DownloadState.InProgress(percent)) }
                }
            }
        }
    }

    private fun queryStatus(manager: DownloadManager, downloadId: Long): Status? {
        val query = DownloadManager.Query().setFilterById(downloadId)
        manager.query(query)?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            val statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val downloadedIndex = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val totalIndex = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            if (statusIndex < 0) return null
            return Status(
                status = cursor.getInt(statusIndex),
                downloaded = if (downloadedIndex >= 0) cursor.getLong(downloadedIndex) else 0L,
                total = if (totalIndex >= 0) cursor.getLong(totalIndex) else 0L
            )
        }
        return null
    }

    private fun installDownloadedApk(versionName: String) {
        val file = apkFile(versionName)
        if (file == null || !file.exists()) {
            openInBrowser()
            return
        }
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
        if (uri == null) {
            openInBrowser()
            return
        }

        val install = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val started = runCatching { context.startActivity(install) }.isSuccess
        if (!started) {
            // No installer available, or the user hasn't allowed installing apps from
            // PocketScan — the browser route always works.
            openInBrowser()
        }
    }

    private fun apkRelativePath(versionName: String) = "updates/PocketScan-$versionName.apk"

    private fun apkFile(versionName: String): File? {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
        return File(dir, apkRelativePath(versionName))
    }

    private data class Status(val status: Int, val downloaded: Long, val total: Long)

    private companion object {
        const val KEY_LAST_CHECK = "last_check"
        const val KEY_SKIPPED_VERSION = "skipped_version"
        const val CHECK_INTERVAL_MS = 30 * 60 * 1000L // 30 minutes
        const val POLL_INTERVAL_MS = 600L
        const val APK_MIME = "application/vnd.android.package-archive"
        const val CHECKING_MESSAGE = "Checking for updates from the developer…"
    }
}
