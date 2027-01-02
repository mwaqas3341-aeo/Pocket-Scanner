package com.pocketscan.app.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File

/**
 * The background update download.
 *
 * Why a WorkManager job instead of the old in-app download: the previous version polled
 * `DownloadManager` from the ViewModel, so **closing the app lost the finish line** — the APK
 * arrived but nothing ever offered to install it. A `OneTimeWorkRequest` keeps running when the
 * app is closed, survives a phone restart (WorkManager re-schedules it), resumes a partial file
 * with an HTTP `Range` request, and retries when the network comes back.
 *
 * The download is visible: a progress notification with a **Cancel** action, and a
 * "ready to install" notification when it finishes.
 */
object UpdateDownloads {

    const val KEY_VERSION = "version"
    const val KEY_URL = "url"
    const val KEY_PERCENT = "percent"
    const val KEY_BYTES = "bytes"
    const val KEY_TOTAL = "total"

    const val CHANNEL_PROGRESS = "pocketscan_update_progress"
    const val CHANNEL_READY = "pocketscan_update_ready"
    private const val NOTIFICATION_PROGRESS_ID = 4201
    private const val NOTIFICATION_READY_ID = 4202

    private const val PREFS = "pocketscan_update_download"
    private const val READY_VERSION = "ready_version"
    // What was actually queued, so the job can be rebuilt when the mobile-data answer changes.
    private const val QUEUED_VERSION = "queued_version"
    private const val QUEUED_URL = "queued_url"
    private const val QUEUED_METERED = "queued_metered"

    fun workName(versionName: String) = "update-apk-$versionName"

    /** Where the APK is assembled — the same path the FileProvider exposes to the installer. */
    fun apkFile(context: Context, versionName: String): File? {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
        return File(dir, "updates/PocketScan-$versionName.apk")
    }

    fun isReady(context: Context, versionName: String): Boolean {
        val file = apkFile(context, versionName) ?: return false
        return file.exists() && file.length() > MIN_APK_BYTES
    }

    fun rememberVersion(context: Context, versionName: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_VERSION, versionName).apply()
    }

    /** Called by the worker once the file is whole, so the UI can say "ready" after a restart. */
    fun markReady(context: Context, versionName: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(READY_VERSION, versionName).apply()
    }

    fun rememberedVersion(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_VERSION, null)

    /**
     * Queues the download. `KEEP` means it can be started from two places — the automatic check
     * and the "Update now" button — without ever running twice.
     *
     * The constraint is `UNMETERED` unless the person has allowed mobile data, and it is baked
     * into the queued job **at that moment**. Changing the answer later therefore cannot work by
     * itself: the job has to be replaced ([requeue], and the `REPLACE` policy below), which is
     * exactly the case that used to leave a download waiting for Wi-Fi with the switch turned on.
     */
    fun enqueue(context: Context, info: UpdateInfo, allowMetered: Boolean = false) {
        val url = info.downloadUrl
        rememberVersion(context, info.versionName)
        if (url.isNullOrBlank()) return

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val sameVersion = prefs.getString(QUEUED_VERSION, null) == info.versionName
        val queuedAsMetered = if (sameVersion && prefs.contains(QUEUED_METERED)) {
            prefs.getBoolean(QUEUED_METERED, false)
        } else {
            null
        }

        /*
         * `KEEP` stops two callers (the automatic check and "Update now") from fetching the same
         * APK twice — but it also freezes the network constraint the job was created with. When
         * the mobile-data answer has changed since, the job is replaced instead, or the download
         * would wait for Wi-Fi forever while the setting says otherwise.
         */
        val policy = if (UpdateQueue.needsReplace(queuedAsMetered, allowMetered)) {
            ExistingWorkPolicy.REPLACE
        } else {
            ExistingWorkPolicy.KEEP
        }

        WorkManager.getInstance(context).enqueueUniqueWork(
            workName(info.versionName),
            policy,
            request(url = url, versionName = info.versionName, allowMetered = allowMetered)
        )

        prefs.edit()
            .putString(QUEUED_VERSION, info.versionName)
            .putString(QUEUED_URL, url)
            .putBoolean(QUEUED_METERED, allowMetered)
            .apply()
    }

    /**
     * Applies the current mobile-data answer to a queued download without waiting for the next
     * launch. Called the moment the switch is turned on in Profile — the whole point of allowing
     * mobile data is that the update that has been waiting for Wi-Fi starts on mobile data, not
     * that the *next* one will.
     */
    fun requeue(context: Context, allowMetered: Boolean) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val version = prefs.getString(QUEUED_VERSION, null) ?: return
        val url = prefs.getString(QUEUED_URL, null) ?: return
        if (isReady(context, version)) return

        WorkManager.getInstance(context).enqueueUniqueWork(
            workName(version),
            ExistingWorkPolicy.REPLACE,
            request(url = url, versionName = version, allowMetered = allowMetered)
        )
        prefs.edit().putBoolean(QUEUED_METERED, allowMetered).apply()
    }

    /** True when the queued job is allowed to use mobile data. */
    fun queuedForMobileData(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(QUEUED_METERED, false)

    /** The single place a download request is built, so both paths cannot drift apart. */
    private fun request(url: String, versionName: String, allowMetered: Boolean) =
        OneTimeWorkRequestBuilder<UpdateDownloadWorker>()
            .setInputData(
                Data.Builder()
                    .putString(KEY_URL, url)
                    .putString(KEY_VERSION, versionName)
                    .build()
            )
            .setConstraints(
                Constraints.Builder()
                    /*
                     * Unmetered unless the person has explicitly agreed to mobile data
                     * (Profile → Updates → "Use mobile data"). An update is never urgent
                     * enough to spend someone's data without being asked.
                     */
                    .setRequiredNetworkType(
                        if (allowMetered) NetworkType.CONNECTED else NetworkType.UNMETERED
                    )
                    .build()
            )
            .addTag(workName(versionName))
            .build()

    fun cancel(context: Context, versionName: String) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(versionName))
    }

    /** Live state of the download for the UI. */
    fun observe(context: Context, versionName: String): Flow<DownloadState> =
        WorkManager.getInstance(context)
            .getWorkInfosForUniqueWorkFlow(workName(versionName))
            .map { infos -> infos.firstOrNull().toDownloadState(context, versionName) }

    private fun WorkInfo?.toDownloadState(context: Context, versionName: String): DownloadState {
        if (this == null) {
            return if (isReady(context, versionName)) DownloadState.Ready else DownloadState.Idle
        }
        return when (state) {
            // Queued and waiting for the network to qualify. That is not the same as "nothing is
            // happening": it is exactly the state in which someone needs to be told that Wi-Fi is
            // the thing being waited for, and offered mobile data.
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED ->
                DownloadState.Waiting(queuedForMobileData(context))
            WorkInfo.State.RUNNING -> DownloadState.InProgress(
                percent = progress.getInt(KEY_PERCENT, 0),
                bytes = progress.getLong(KEY_BYTES, 0L),
                total = progress.getLong(KEY_TOTAL, 0L)
            )
            WorkInfo.State.SUCCEEDED ->
                if (isReady(context, versionName)) DownloadState.Ready
                else DownloadState.Failed("The download finished but the file is incomplete")
            WorkInfo.State.FAILED -> DownloadState.Failed("The download failed")
            WorkInfo.State.CANCELLED ->
                if (isReady(context, versionName)) DownloadState.Ready else DownloadState.Idle
        }
    }

    // ------------------------------------------------------------------ notifications

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PROGRESS,
                "Update download",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Progress of the PocketScan update download" }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_READY,
                "Update ready",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "Tells you when a downloaded update is ready to install" }
        )
    }

    fun progressNotificationId() = NOTIFICATION_PROGRESS_ID
    fun readyNotificationId() = NOTIFICATION_READY_ID

    /**
     * Hands the APK to the system installer. Returns false when Android refuses (no installer, or
     * "install unknown apps" not allowed for PocketScan) so the caller can offer the browser.
     */
    fun launchInstaller(context: Context, versionName: String): Boolean {
        val file = apkFile(context, versionName) ?: return false
        if (!file.exists()) return false
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull() ?: return false

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    fun readyPendingIntent(context: Context, versionName: String): PendingIntent? {
        val intent = Intent(context, UpdateInstallActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(KEY_VERSION, versionName)
        }
        return PendingIntent.getActivity(
            context,
            versionName.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun notificationPendingIntent(context: Context): PendingIntent? {
        val intent = context.packageManager
            .getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return null
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun cancelPendingIntent(context: Context, versionName: String): PendingIntent {
        val intent = Intent(context, CancelUpdateReceiver::class.java).apply {
            action = CancelUpdateReceiver.ACTION_CANCEL
            putExtra(KEY_VERSION, versionName)
        }
        return PendingIntent.getBroadcast(
            context,
            versionName.hashCode() + 1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Parses "content-length" style values safely. */
    fun uriForFile(context: Context, file: File): Uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )

    /** Anything smaller than this is not a real APK — used to catch truncated downloads. */
    const val MIN_APK_BYTES = 1_000_000L
}
