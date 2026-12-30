package com.pocketscan.app.update

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads a release APK in the background.
 *
 * Runs as a WorkManager foreground job, so it keeps going when the app is closed and resumes
 * after a reboot. A partial file is continued with `Range: bytes=<size>-` instead of starting
 * over, and a network failure returns [Result.retry] so WorkManager tries again when the phone
 * is back online.
 */
class UpdateDownloadWorker(
    context: Context,
    parameters: WorkerParameters
) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        val version = inputData.getString(UpdateDownloads.KEY_VERSION) ?: return Result.failure()
        val url = inputData.getString(UpdateDownloads.KEY_URL) ?: return Result.failure()
        val target = UpdateDownloads.apkFile(applicationContext, version)
            ?: return Result.failure()

        UpdateDownloads.ensureChannels(applicationContext)
        setForeground(foregroundInfo(version, 0, 0))

        val existing = if (target.exists()) target.length() else 0L
        val connection = try {
            open(url, existing)
        } catch (error: Exception) {
            return Result.retry()
        }

        val code = try {
            connection.responseCode
        } catch (error: Exception) {
            connection.disconnect()
            return Result.retry()
        }

        var resume = code == HTTP_PARTIAL && existing > 0
        if (code !in 200..299) {
            connection.disconnect()
            // 416: the server thinks our partial file is already whole — start clean next time.
            if (code == 416) target.delete()
            return Result.retry()
        }
        if (!resume) {
            target.parentFile?.mkdirs()
            target.delete()
        }

        val total = connection.contentLengthLong.let { length ->
            if (length <= 0) 0L else if (resume) existing + length else length
        }

        var downloaded = if (resume) existing else 0L
        var lastNotified = 0L

        try {
            connection.inputStream.use { input ->
                FileOutputStream(target, resume).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        if (isStopped) {
                            // Cancelled by the user: keep the partial file for a later resume.
                            connection.disconnect()
                            return Result.failure()
                        }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        if (downloaded - lastNotified >= NOTIFY_EVERY_BYTES) {
                            lastNotified = downloaded
                            val percent = if (total > 0) {
                                ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                            setProgress(
                                workDataOf(
                                    UpdateDownloads.KEY_PERCENT to percent,
                                    UpdateDownloads.KEY_BYTES to downloaded,
                                    UpdateDownloads.KEY_TOTAL to total
                                )
                            )
                            setForeground(foregroundInfo(version, percent, downloaded))
                        }
                    }
                }
            }
        } catch (error: Exception) {
            connection.disconnect()
            return Result.retry()
        }
        connection.disconnect()

        if (target.length() < UpdateDownloads.MIN_APK_BYTES) {
            target.delete()
            return Result.retry()
        }

        UpdateDownloads.markReady(applicationContext, version)
        showReadyNotification(version)
        return Result.success()
    }

    // ------------------------------------------------------------------ plumbing

    private fun open(url: String, existing: Long): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 30_000
            readTimeout = 120_000
            setRequestProperty("User-Agent", "PocketScan-Android")
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }

    private fun foregroundInfo(version: String, percent: Int, downloaded: Long): ForegroundInfo {
        val notification = buildProgressNotification(version, percent, downloaded)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                UpdateDownloads.progressNotificationId(),
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(UpdateDownloads.progressNotificationId(), notification)
        }
    }

    private fun buildProgressNotification(
        version: String,
        percent: Int,
        downloaded: Long
    ): Notification {
        val builder = NotificationCompat.Builder(
            applicationContext,
            UpdateDownloads.CHANNEL_PROGRESS
        )
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading PocketScan $version")
            .setContentText(
                if (percent > 0) "$percent% · ${downloaded / 1_048_576} MB"
                else "Starting…"
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, percent, percent <= 0)

        UpdateDownloads.notificationPendingIntent(applicationContext)?.let {
            builder.setContentIntent(it)
        }
        builder.addAction(
            0,
            "Cancel",
            UpdateDownloads.cancelPendingIntent(applicationContext, version)
        )
        return builder.build()
    }

    private fun showReadyNotification(version: String) {
        val builder = NotificationCompat.Builder(
            applicationContext,
            UpdateDownloads.CHANNEL_READY
        )
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("PocketScan $version is ready to install")
            .setContentText("Tap to finish the update. Your scans stay on this device.")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        UpdateDownloads.readyPendingIntent(applicationContext, version)?.let {
            builder.setContentIntent(it)
        }
        runCatching {
            androidx.core.app.NotificationManagerCompat
                .from(applicationContext)
                .notify(UpdateDownloads.readyNotificationId(), builder.build())
        }
    }

    companion object {
        private const val HTTP_PARTIAL = 206
        private const val BUFFER_SIZE = 64 * 1024
        private const val NOTIFY_EVERY_BYTES = 512 * 1024L
    }
}

/** Kept here so the worker and the UI agree on what "ready" means. */
internal fun File.isCompleteApk(): Boolean =
    exists() && length() > UpdateDownloads.MIN_APK_BYTES
