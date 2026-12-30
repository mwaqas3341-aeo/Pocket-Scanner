package com.pocketscan.app.update

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * An invisible hop between the "ready to install" notification and the system installer.
 *
 * A notification can't launch the installer directly (the intent needs a real activity behind
 * it), and starting activities from the worker in the background is blocked on Android 10+, so
 * the notification points here: this activity starts the installer and finishes immediately.
 */
class UpdateInstallActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val version = intent?.getStringExtra(UpdateDownloads.KEY_VERSION).orEmpty()
        val started = UpdateDownloads.launchInstaller(this, version)
        if (!started) {
            Toast.makeText(
                this,
                "Allow PocketScan to install unknown apps, then tap the notification again",
                Toast.LENGTH_LONG
            ).show()
        }
        finish()
    }

    companion object {
        fun intent(context: android.content.Context, versionName: String): Intent =
            Intent(context, UpdateInstallActivity::class.java).apply {
                putExtra(UpdateDownloads.KEY_VERSION, versionName)
            }
    }
}
