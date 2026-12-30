package com.pocketscan.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The notification's "Cancel" action. Cancels the WorkManager job for that version. */
class CancelUpdateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CANCEL) return
        val version = intent.getStringExtra(UpdateDownloads.KEY_VERSION).orEmpty()
        if (version.isBlank()) return
        UpdateDownloads.cancel(context, version)
    }

    companion object {
        const val ACTION_CANCEL = "com.pocketscan.app.CANCEL_UPDATE_DOWNLOAD"
    }
}
