package com.pocketscan.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.BuildConfig
import com.pocketscan.app.data.UpdatePreferences
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where the in-app updater is in its little state machine. */
sealed interface DownloadState {
    data object Idle : DownloadState

    data class InProgress(
        val percent: Int,
        val bytes: Long = 0L,
        val total: Long = 0L
    ) : DownloadState

    data object Ready : DownloadState
    data class Failed(val message: String) : DownloadState

    /**
     * Queued, but the network it is allowed to use is not there yet.
     *
     * [mobileDataAllowed] is the queued job's actual constraint, not the setting — they can differ
     * when the switch was flipped after the job was created, and showing the wrong one is how
     * "I allowed mobile data and nothing happened" gets reported.
     */
    data class Waiting(val mobileDataAllowed: Boolean) : DownloadState
}

/**
 * Drives the "update available" prompt.
 *
 * * Checks GitHub on launch and whenever the app comes back to the foreground, but at
 *   most once every [CHECK_INTERVAL_MS], so a fresh release is noticed the next time the
 *   user opens PocketScan instead of up to six hours later.
 * * Remembers the version the user chose to skip, so "Update later" isn't nagging them
 *   every time — only a *newer* release asks again.
 * * "Update now" queues a WorkManager job ([UpdateDownloads]) that keeps downloading when the
 *   app is closed, resumes a partial file, retries when the network returns, and finally hands
 *   the APK to the system installer; the browser stays as a fallback for any step the device
 *   refuses.
 * * Failures are silent: no update server reachable simply means no prompt.
 */
class UpdateViewModel(
    private val context: Context,
    /**
     * The choices from Profile → Updates. Null means "the defaults", which keeps the older
     * call sites (and previews) working.
     */
    private val settings: UpdatePreferences? = null
) : ViewModel() {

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
        // "Check automatically" off means exactly that — a manual check still works.
        if (settings?.shouldAutoCheck == false) return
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

            // Start the download by itself. No dialog, no "download now?", no asking twice for
            // the same release: the job waits for Wi-Fi and gets on with it. The prompt below is
            // only ever there to *tell* the user something new has arrived.
            if (newer) autoDownload(info)
            val skipped = prefs.getString(KEY_SKIPPED_VERSION, null)

            // A manual check ignores "Later": if the user explicitly asks, they get an answer.
            val shouldPrompt = newer && (manual || info?.versionName != skipped)

            _state.update {
                it.copy(
                    checking = false,
                    available = if (shouldPrompt) info else null,
                    // An APK that finished downloading while the app was closed is still on disk.
                    download = if (
                        shouldPrompt && info != null &&
                        UpdateDownloads.isReady(context, info.versionName)
                    ) {
                        DownloadState.Ready
                    } else {
                        it.download
                    },
                    manualReport = if (manual) buildReport(result) else it.manualReport
                )
            }
        }
    }

    /**
     * Downloads a new release without being asked, once per version.
     *
     * The record is kept in preferences so re-opening the app does not queue the job again —
     * WorkManager would ignore it anyway, but remembering it also means a failed attempt is not
     * retried on every launch. The job itself is Wi-Fi-only and resumes where it stopped.
     */
    private fun autoDownload(info: UpdateInfo) {
        // Downloading without being asked is a separate permission from checking.
        if (settings?.shouldAutoDownload == false) return
        if (info.downloadUrl.isNullOrBlank()) return
        if (UpdateDownloads.isReady(context, info.versionName)) return
        if (prefs.getString(KEY_AUTO_VERSION, null) == info.versionName) return
        prefs.edit().putString(KEY_AUTO_VERSION, info.versionName).apply()
        UpdateDownloads.enqueue(context, info, allowMetered = settings?.allowsMetered == true)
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
     * "Update now": queue the download in WorkManager.
     *
     * WorkManager owns it from here — it survives the app being closed and a phone restart, and
     * the screen simply observes the job's state.
     */
    fun startUpdate() {
        val info = _state.value.available ?: return
        UpdateDownloads.ensureChannels(context)

        if (UpdateDownloads.isReady(context, info.versionName)) {
            _state.update { it.copy(download = DownloadState.Ready) }
            launchInstaller(info.versionName)
            return
        }
        if (info.downloadUrl.isNullOrBlank()) {
            openInBrowser()
            return
        }

        installWhenDone = true
        // Pressing "Update now" is itself consent to fetch the file — but the mobile-data
        // question is still the user's, so the same preference applies.
        UpdateDownloads.enqueue(context, info, allowMetered = settings?.allowsMetered == true)
        observeDownload(info.versionName)
    }

    /** Stops a running download (the notification's Cancel action does the same). */
    fun cancelUpdate() {
        val info = _state.value.available ?: return
        installWhenDone = false
        UpdateDownloads.cancel(context, info.versionName)
        _state.update { it.copy(download = DownloadState.Idle) }
    }

    /**
     * "Use mobile data" from the update dialog.
     *
     * Tapping it is the explicit consent the switch in Profile asks for, so it sets the same
     * preference — and then immediately re-queues the job that has been waiting for Wi-Fi,
     * because otherwise the download would still be sitting on the old constraint.
     */
    fun allowMobileData() {
        settings?.setAllowMetered(true)
        UpdateDownloads.requeue(context, allowMetered = true)
        _state.value.available?.let { info -> observeDownload(info.versionName) }
    }

    /** For an APK that finished while the app was closed. */
    fun installDownloaded() {
        val info = _state.value.available ?: return
        launchInstaller(info.versionName)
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

    // ------------------------------------------------------------------ internals

    /** True when this session asked for the download, so it may open the installer by itself. */
    private var installWhenDone = false
    private var observeJob: Job? = null

    private fun observeDownload(versionName: String) {
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            UpdateDownloads.observe(context, versionName).collect { download ->
                _state.update { it.copy(download = download) }
                if (download is DownloadState.Ready && installWhenDone) {
                    installWhenDone = false
                    launchInstaller(versionName)
                }
            }
        }
    }

    private fun launchInstaller(versionName: String) {
        val started = UpdateDownloads.launchInstaller(context, versionName)
        if (started) return
        // No installer, or "install unknown apps" is off for PocketScan: the browser always works.
        _state.update {
            it.copy(download = DownloadState.Failed("Android blocked the installer"))
        }
        openInBrowser()
    }

    private companion object {
        const val KEY_LAST_CHECK = "last_check"
        const val KEY_AUTO_VERSION = "auto_version"
        const val KEY_SKIPPED_VERSION = "skipped_version"
        const val CHECK_INTERVAL_MS = 30 * 60 * 1000L // 30 minutes
        const val CHECKING_MESSAGE = "Checking for updates from the developer…"
    }
}
