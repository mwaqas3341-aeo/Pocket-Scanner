package com.pocketscan.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the app is allowed to look after itself.
 *
 * Three separate questions, because they are three different things to agree to:
 *
 * 1. **Check for updates at all** — reading a small public list of releases from the developer.
 * 2. **Download them without being asked** — spending storage and bandwidth in the background.
 * 3. **Do that on mobile data too** — the one that can cost someone money, so it starts off and
 *    stays off unless the person explicitly turns it on, with the cost spelled out first.
 *
 * All three are exposed as [StateFlow]s so a switch in Profile takes effect immediately instead
 * of after the next launch.
 */
class UpdatePreferences(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _autoCheck = MutableStateFlow(prefs.getBoolean(KEY_AUTO_CHECK, DEFAULT_AUTO_CHECK))
    private val _autoDownload =
        MutableStateFlow(prefs.getBoolean(KEY_AUTO_DOWNLOAD, DEFAULT_AUTO_DOWNLOAD))
    private val _allowMetered = MutableStateFlow(prefs.getBoolean(KEY_ALLOW_METERED, false))

    /** "Look for new versions by itself." */
    val autoCheck: StateFlow<Boolean> = _autoCheck.asStateFlow()

    /** "Fetch a new version once it exists, in the background." */
    val autoDownload: StateFlow<Boolean> = _autoDownload.asStateFlow()

    /** "…and it may use mobile data." Off by default, and only ever turned on by hand. */
    val allowMetered: StateFlow<Boolean> = _allowMetered.asStateFlow()

    /** Values read at the moment the work is queued, not collected. */
    val shouldAutoCheck: Boolean get() = _autoCheck.value
    val shouldAutoDownload: Boolean get() = _autoDownload.value
    val allowsMetered: Boolean get() = _allowMetered.value

    fun setAutoCheck(value: Boolean) {
        if (_autoCheck.value == value) return
        prefs.edit().putBoolean(KEY_AUTO_CHECK, value).apply()
        _autoCheck.value = value
        // Turning the check off also stops any download that was waiting for Wi-Fi: nothing
        // should arrive that the user has just said they don't want to hear about.
        if (!value && _autoDownload.value) setAutoDownload(false)
    }

    fun setAutoDownload(value: Boolean) {
        if (_autoDownload.value == value) return
        prefs.edit().putBoolean(KEY_AUTO_DOWNLOAD, value).apply()
        _autoDownload.value = value
        if (value && !_autoCheck.value) setAutoCheck(true)
    }

    fun setAllowMetered(value: Boolean) {
        if (_allowMetered.value == value) return
        prefs.edit().putBoolean(KEY_ALLOW_METERED, value).apply()
        _allowMetered.value = value
    }

    private companion object {
        const val PREFS = "pocketscan_update_prefs"
        const val KEY_AUTO_CHECK = "auto_check"
        const val KEY_AUTO_DOWNLOAD = "auto_download"
        const val KEY_ALLOW_METERED = "allow_metered"

        /** On by default: a scanner that silently gets security fixes is the safer default. */
        const val DEFAULT_AUTO_CHECK = true

        /** Also on — but only ever on an unmetered connection until told otherwise. */
        const val DEFAULT_AUTO_DOWNLOAD = true
    }
}
