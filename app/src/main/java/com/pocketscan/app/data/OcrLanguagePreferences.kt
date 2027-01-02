package com.pocketscan.app.data

import android.content.Context
import com.pocketscan.app.ocr.OcrModel
import com.pocketscan.app.ocr.OcrScript
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which script the text reader should read (Profile → Text recognition).
 *
 * One answer for the whole app, stored as a stable id. It is a `StateFlow` so the Profile card,
 * the text screen and the recogniser all see a change immediately — the next page recognised
 * uses the new script, without a restart and without re-reading pages that already have text.
 *
 * Changing it also queues that script's model download through [OcrModel], which means the same
 * deal as the first one: silent, in the background, on Wi-Fi only.
 */
class OcrLanguagePreferences(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _script = MutableStateFlow(current(appContext))

    val script: StateFlow<OcrScript> = _script.asStateFlow()

    fun setScript(script: OcrScript) {
        if (_script.value == script) return
        prefs.edit().putString(KEY_SCRIPT, script.id).apply()
        _script.value = script
        // Whatever this script's module is, it arrives the same way: silently, on an unmetered
        // connection, while the phone is idle. Nothing to answer, nothing to watch.
        runCatching { OcrModel.schedule(appContext) }
    }

    companion object {
        private const val PREFS = "pocketscan_ocr_language"
        private const val KEY_SCRIPT = "script"

        /**
         * The chosen script, read straight from disk — used by the recogniser and the download
         * worker, which both run outside any screen and cannot collect a flow.
         */
        fun current(context: Context): OcrScript = OcrScript.fromId(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SCRIPT, null)
        )
    }
}
