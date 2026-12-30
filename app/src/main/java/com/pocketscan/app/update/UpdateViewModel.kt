package com.pocketscan.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Drives the "update available" prompt.
 *
 * * Checks GitHub on launch, but at most once every [CHECK_INTERVAL_MS].
 * * Remembers the version the user chose to skip, so "Update later" isn't nagging
 *   them every time they open the app — only a *newer* release asks again.
 * * Failures are silent: no update server reachable simply means no prompt.
 */
class UpdateViewModel(private val context: Context) : ViewModel() {

    data class UiState(
        val checking: Boolean = false,
        val available: UpdateInfo? = null,
        val installedVersion: String = BuildConfig.VERSION_NAME
    )

    private val prefs =
        context.getSharedPreferences("pocketscan_updates", Context.MODE_PRIVATE)

    private val checker = UpdateChecker(BuildConfig.GITHUB_OWNER, BuildConfig.GITHUB_REPO)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** Called once when the app UI starts. */
    fun checkIfDue() {
        val lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L)
        if (System.currentTimeMillis() - lastCheck < CHECK_INTERVAL_MS) return
        check(manual = false)
    }

    /** Called from the "Check for updates" menu item. */
    fun checkNow() = check(manual = true)

    private fun check(manual: Boolean) {
        if (_state.value.checking) return
        viewModelScope.launch {
            _state.update { it.copy(checking = true) }

            val info = checker.fetchLatest()
            prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()

            val newer = info != null && VersionCompare.isNewer(info.versionName, BuildConfig.VERSION_NAME)
            val skipped = prefs.getString(KEY_SKIPPED_VERSION, null)

            _state.update {
                it.copy(
                    checking = false,
                    available = if (newer && info?.versionName != skipped) info else null
                )
            }

            if (manual) {
                val message = when {
                    info == null -> "Couldn't reach GitHub — check your connection"
                    newer -> "PocketScan ${info.versionName} is available"
                    else -> "You're on the latest version (${BuildConfig.VERSION_NAME})"
                }
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** "Later" — remember this version so the dialog stays away until something newer ships. */
    fun remindLater() {
        _state.value.available?.versionName?.let { version ->
            prefs.edit().putString(KEY_SKIPPED_VERSION, version).apply()
        }
        _state.update { it.copy(available = null) }
    }

    /** "Update now" — hand off to the browser, which downloads and installs the APK. */
    fun openDownload() {
        val info = _state.value.available ?: return
        val target = info.downloadUrl ?: info.releaseUrl.ifBlank { null } ?: return
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    private companion object {
        const val KEY_LAST_CHECK = "last_check"
        const val KEY_SKIPPED_VERSION = "skipped_version"
        const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L // 6 hours
    }
}
