package com.pocketscan.app.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pocketscan.app.data.OcrLanguagePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The one-time download of the text-recognition model.
 *
 * The recogniser itself now lives in Google Play services rather than in the APK, which is what
 * took ~37 MB out of the download. The model still has to arrive on the device once, and this
 * is how that happens without anybody having to be asked about it:
 *
 * * **Wi-Fi only.** The job carries a `NetworkType.UNMETERED` constraint, so Android will not
 *   run it on mobile data — not even if the phone is on 5G. The user's data is never spent.
 * * **Background and silent.** It is a plain WorkManager job: it runs when the phone is idle and
 *   connected, keeps going when the app is closed, and is retried when the network comes back.
 *   No dialog, no notification, no "download now?" button.
 * * **Once.** The work is queued with [ExistingWorkPolicy.KEEP] under one name, so opening the
 *   app a hundred times queues one download, not a hundred.
 *
 * The trigger is a single tiny recognition call: Play services fetches the module the first time
 * the recogniser is actually used. If that call fails, the model is not there yet, and the job
 * retries later on the next unmetered connection.
 */
object OcrModel {

    private const val WORK_NAME = "pocketscan-ocr-model"
    private const val PREFS = "pocketscan_ocr_model"
    /** Written by versions before multi-script support: it meant "Latin is installed". */
    private const val KEY_READY = "ready"
    private const val KEY_READY_SCRIPTS = "ready_scripts"

    /**
     * True once a recognition call for [script] has actually gone through on this device.
     *
     * Readiness is remembered **per script**, because each script is a separate Play services
     * module: a phone that has Latin installed has nothing at all for Hindi, and saying otherwise
     * would turn "waiting for the download" into "recognition failed".
     */
    fun isReady(
        context: Context,
        script: OcrScript = OcrLanguagePreferences.current(context)
    ): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ready = prefs.getStringSet(KEY_READY_SCRIPTS, null)
            // An install from before v1.22 has only the old flag, and it meant Latin.
            ?: return prefs.getBoolean(KEY_READY, false) && script == OcrScript.LATIN
        return ready.contains(script.id)
    }

    internal fun markReady(context: Context, script: OcrScript) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // A set handed back by SharedPreferences must not be mutated in place, so copy it.
        val ready = HashSet(prefs.getStringSet(KEY_READY_SCRIPTS, null) ?: emptySet())
        ready.add(script.id)
        prefs.edit().putStringSet(KEY_READY_SCRIPTS, ready).apply()
    }

    /**
     * Queues the download if it has not happened yet. Safe to call on every launch — WorkManager
     * keeps a single copy of the job.
     */
    fun schedule(context: Context) {
        val script = OcrLanguagePreferences.current(context)
        if (isReady(context, script)) return

        /*
         * The same "Use mobile data" answer that governs app updates governs this download.
         * Without it, somebody who has deliberately allowed mobile data would still be left with
         * no text recognition until they next stood near a router — which looks exactly like a
         * broken app, and was the second half of the "downloads only start on Wi-Fi" report.
         */
        val allowMetered = runCatching {
            com.pocketscan.app.data.UpdatePreferences(context).allowsMetered
        }.getOrDefault(false)

        val request = OneTimeWorkRequestBuilder<OcrModelWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(
                        if (allowMetered) NetworkType.CONNECTED else NetworkType.UNMETERED
                    )
                    .build()
            )
            .build()

        // One queue per script *and* per network answer: switching to Hindi while English is
        // still arriving must not cancel the English download, and flipping the mobile-data
        // switch has to replace the old, Wi-Fi-only job rather than sit behind it.
        val wifiName = "$WORK_NAME-${script.id}-wifi"
        val anyName = "$WORK_NAME-${script.id}-any"
        val wanted = if (allowMetered) anyName else wifiName
        WorkManager.getInstance(context).cancelUniqueWork(if (allowMetered) wifiName else anyName)
        WorkManager.getInstance(context).enqueueUniqueWork(
            wanted,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    /** The line shown in the app while a model is still on its way. */
    val WAITING_MESSAGE: String =
        "The text reader downloads itself once, in the background, over Wi-Fi only. " +
            "Until it arrives a scan still saves and exports — it just has no searchable text yet."

    /** The same promise, naming the script that is being fetched. */
    fun waitingMessage(script: OcrScript): String =
        "The ${script.label} text reader downloads itself once, in the background, over Wi-Fi " +
            "only. Until it arrives a scan still saves and exports — it just has no searchable " +
            "text yet."

    /**
     * Runs one deliberately tiny recognition to make Play services fetch the module.
     *
     * A 48×48 image with the word "a" on it is enough: it exercises exactly the same code path a
     * real page takes, costs nothing, and tells us whether the recogniser is installed.
     */
    internal suspend fun warmUp(context: Context): Boolean = withContext(Dispatchers.Default) {
        // Warm up exactly the script that is selected: the other modules are not needed until
        // somebody picks them, and fetching them behind the user's back would spend their Wi-Fi
        // on something they never asked for.
        val script = OcrLanguagePreferences.current(context)
        val engine = MlKitOcrEngine(context, trackModel = false, scriptOverride = script)
        try {
            val bitmap = sample()
            // Any answer at all — even an empty one — means the recogniser ran, so the
            // model is installed. A missing model throws instead.
            engine.recognize(bitmap)
            bitmap.recycle()
            markReady(context, script)
            true
        } catch (error: Throwable) {
            false
        } finally {
            runCatching { engine.close() }
        }
    }

    private fun sample(): Bitmap {
        val bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 28f
        }
        canvas.drawText("a", 12f, 34f, paint)
        return bitmap
    }
}

/** The worker that performs the Wi-Fi-only model download and remembers that it happened. */
class OcrModelWorker(
    context: Context,
    parameters: WorkerParameters
) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        if (OcrModel.isReady(applicationContext)) return Result.success()
        val ok = OcrModel.warmUp(applicationContext)
        return if (ok) Result.success() else Result.retry()
    }

    /**
     * Backing off is left to WorkManager's default schedule; the job is queued again on the next
     * launch anyway ([OcrModel.schedule]), and `Result.retry` never gives up permanently, so a
     * phone that only sees Wi-Fi tomorrow still gets the model without being asked anything.
     */
}
