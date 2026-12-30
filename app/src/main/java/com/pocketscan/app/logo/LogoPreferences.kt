package com.pocketscan.app.logo

import android.content.Context

/**
 * The "use this logo on every new scan" setting, kept in SharedPreferences so it survives the
 * app being closed, the phone being restarted and the process being killed in the background.
 *
 * It records *which* logo, in *which* corner, at *what* size — so the automatic stamp is exactly
 * the one the user set up on the Logo screen, not a default guess.
 */
class LogoPreferences(context: Context) {

    data class AutoLogoSetting(
        val enabled: Boolean,
        val stampId: String,
        val corner: String,
        val size: Float
    ) {
        val cornerOr: LogoCorner get() = LogoCorner.fromName(corner)
    }

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The saved setting, or null when the user has never turned automatic logos on. */
    fun read(): AutoLogoSetting? {
        val stampId = prefs.getString(KEY_STAMP, null) ?: return null
        if (stampId.isBlank()) return null
        return AutoLogoSetting(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            stampId = stampId,
            corner = prefs.getString(KEY_CORNER, null) ?: LogoCorner.BOTTOM_RIGHT.name,
            size = prefs.getFloat(KEY_SIZE, 0.22f)
        )
    }

    /** True only when there is both an enabled setting and a logo to use. */
    fun isActive(): Boolean = read()?.enabled == true

    fun write(setting: AutoLogoSetting) {
        prefs.edit()
            .putBoolean(KEY_ENABLED, setting.enabled)
            .putString(KEY_STAMP, setting.stampId)
            .putString(KEY_CORNER, setting.corner)
            .putFloat(KEY_SIZE, setting.size.coerceIn(0.06f, 0.7f))
            .apply()
    }

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val PREFS = "pocketscan_logo"
        const val KEY_ENABLED = "auto_enabled"
        const val KEY_STAMP = "auto_stamp_id"
        const val KEY_CORNER = "auto_corner"
        const val KEY_SIZE = "auto_size"
    }
}
