package com.pocketscan.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Light, dark, or whatever the phone is set to.
 *
 * The app follows the system theme by default, which is right for most people — but a scanner
 * is often used in bed or in a dim office, and "make this app dark" is a reasonable thing to
 * want even when the system is light. The choice is kept as a [StateFlow] so switching it
 * repaints the app immediately instead of waiting for the next launch.
 */
class AppearancePreferences(context: Context) {

    enum class Mode(val id: String, val label: String, val hint: String) {
        SYSTEM("system", "Follow the phone", "Light or dark, matching your phone's settings"),
        LIGHT("light", "Always light", "White pages, dark text"),
        DARK("dark", "Always dark", "Easier on the eyes in a dark room")
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _mode = MutableStateFlow(read())
    val mode: StateFlow<Mode> = _mode.asStateFlow()

    var current: Mode
        get() = _mode.value
        set(value) {
            if (_mode.value == value) return
            prefs.edit().putString(KEY_MODE, value.id).apply()
            _mode.value = value
        }

    private fun read(): Mode =
        Mode.entries.firstOrNull { it.id == prefs.getString(KEY_MODE, null) } ?: Mode.SYSTEM

    companion object {
        private const val PREFS = "pocketscan_appearance"
        private const val KEY_MODE = "mode"
    }
}
