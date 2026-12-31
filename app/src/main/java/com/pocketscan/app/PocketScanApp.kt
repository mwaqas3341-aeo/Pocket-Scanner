package com.pocketscan.app

import android.app.Application
import com.pocketscan.app.util.ExportCentre

class PocketScanApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Needed so exports only put a notification up when nobody is looking at the app.
        ExportCentre.trackLifecycle(this)
        ExportCentre.ensureChannel(this)
        // The PDF library needs its resources unpacked before the first protected export.
        runCatching { com.pocketscan.app.scan.PdfProtector.init(this) }

        // The text model lives in Play services now and is fetched exactly once, silently, on
        // Wi-Fi only. Queueing it here means every user has it without ever being asked.
        runCatching { com.pocketscan.app.ocr.OcrModel.schedule(this) }
    }
}
