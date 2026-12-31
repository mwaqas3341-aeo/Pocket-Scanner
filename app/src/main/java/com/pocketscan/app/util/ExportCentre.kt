package com.pocketscan.app.util

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.io.File

/**
 * Long jobs (building a searchable PDF, writing a batch of pages to the gallery) report here.
 *
 * The reason this exists: an export used to run inside the screen that started it, so switching
 * to WhatsApp while it worked — the most natural thing in the world — killed it. Now the work
 * runs in an app-wide scope and this object tells the user what is happening, whether or not the
 * app is on screen, with a finished notification that can share the file directly.
 */
object ExportCentre {

    private const val CHANNEL_ID = "pocketscan_exports"
    private const val PROGRESS_ID = 4001
    private const val DONE_ID = 4002

    /** True while any activity of the app is visible; set by [PocketScanApp]. */
    @Volatile
    var isForeground: Boolean = false

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Exports",
                // Low: progress is information, not an interruption.
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Building PDFs and saving pages to the gallery"
                setShowBadge(false)
            }
        )
    }

    /** A quiet progress line. A no-op when the app is on screen, where the UI already says this. */
    fun progress(context: Context, text: String, done: Int, total: Int) {
        if (isForeground) return
        runCatching {
            ensureChannel(context)
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("PocketScan is working")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(total.coerceAtLeast(1), done, total <= 0)
                .build()
            NotificationManagerCompat.from(context).notify(PROGRESS_ID, notification)
        }
    }

    /**
     * The finished article: tapping the action shares the file itself, so the user does not have
     * to find their way back to the scan they started from.
     */
    fun finish(
        context: Context,
        file: File,
        mimeType: String,
        title: String
    ) {
        if (isForeground) return
        runCatching {
            ensureChannel(context)
            val manager = NotificationManagerCompat.from(context)
            manager.cancel(PROGRESS_ID)

            val uri = ShareUtils.fileUri(context, file)
            val share = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val sharePending = PendingIntent.getActivity(
                context,
                1,
                Intent.createChooser(share, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            val openPending = open?.let {
                PendingIntent.getActivity(
                    context,
                    2,
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText("${file.name} \u00b7 ${humanSize(file.length())}")
                .setAutoCancel(true)
                .addAction(0, "Share", sharePending)
                .apply { openPending?.let { setContentIntent(it) } }
                .build()
            manager.notify(DONE_ID, notification)
        }
    }

    /** Called when a job ends badly (or is cancelled) so no spinner is left behind. */
    fun cancel(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(PROGRESS_ID)
        }
    }

    fun humanSize(bytes: Long): String = when {
        bytes >= 1_048_576 ->
            String.format(java.util.Locale.getDefault(), "%.1f MB", bytes / 1_048_576f)
        bytes >= 1_024 -> "${bytes / 1_024} KB"
        else -> "$bytes B"
    }

    /** Registered by the Application so [isForeground] is always up to date. */
    fun trackLifecycle(application: android.app.Application) {
        application.registerActivityLifecycleCallbacks(
            object : android.app.Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    isForeground = true
                }

                override fun onActivityStopped(activity: Activity) {
                    isForeground = false
                }

                override fun onActivityCreated(activity: Activity, bundle: android.os.Bundle?) = Unit
                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(
                    activity: Activity,
                    bundle: android.os.Bundle
                ) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            }
        )
    }
}
