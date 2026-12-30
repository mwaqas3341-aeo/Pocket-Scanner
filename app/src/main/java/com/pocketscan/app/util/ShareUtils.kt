package com.pocketscan.app.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * Opening the system share sheet.
 *
 * Two rules that keep this from crashing:
 *  1. The [Context] is often the **application** context (our ViewModels are built from
 *     `AppContainer`, not from an Activity). Starting an Activity from an application
 *     context without [Intent.FLAG_ACTIVITY_NEW_TASK] throws
 *     `AndroidRuntimeException: Calling startActivity() from outside of an Activity context
 *     requires the FLAG_ACTIVITY_NEW_TASK flag`, which is an instant process death — the
 *     "share a PDF and the app disappears" bug.
 *  2. A device with no app that can receive the file, or a file outside the
 *     `file_paths.xml` roots, throws as well. Every launch is therefore wrapped and reported
 *     as a toast instead of taking the app down with it.
 */
object ShareUtils {

    fun fileUri(context: Context, file: File): android.net.Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    /** Returns true when the share sheet actually opened. */
    fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String): Boolean {
        val uri = runCatching { fileUri(context, file) }.getOrNull() ?: run {
            toast(context, "Couldn't prepare ${file.name} for sharing")
            return false
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return launch(context, intent, chooserTitle)
    }

    /**
     * Shares several files at once — this is also the "send to Drive" path: the
     * chooser lists Google Drive, and Drive will happily index the images.
     */
    fun shareFiles(
        context: Context,
        files: List<File>,
        mimeType: String,
        chooserTitle: String
    ): Boolean {
        if (files.isEmpty()) return false
        if (files.size == 1) return shareFile(context, files.first(), mimeType, chooserTitle)

        val uris = ArrayList<android.net.Uri>(files.size)
        for (file in files) {
            val uri = runCatching { fileUri(context, file) }.getOrNull() ?: continue
            uris += uri
        }
        if (uris.isEmpty()) {
            toast(context, "Couldn't prepare the files for sharing")
            return false
        }

        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = mimeType
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            clipData = android.content.ClipData.newRawUri(files.first().name, uris.first())
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return launch(context, intent, chooserTitle)
    }

    fun shareText(context: Context, text: String, chooserTitle: String): Boolean {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        return launch(context, intent, chooserTitle)
    }

    private fun launch(context: Context, intent: Intent, chooserTitle: String): Boolean {
        val chooser = Intent.createChooser(intent, chooserTitle)
        if (context !is Activity) {
            // Application context: the chooser needs its own task, or startActivity throws.
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val result = runCatching { context.startActivity(chooser) }
        if (result.isFailure) {
            toast(context, "No app available to share this")
            return false
        }
        return true
    }

    private fun toast(context: Context, message: String) {
        runCatching {
            Toast.makeText(
                if (context is Activity) context else context.applicationContext,
                message,
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
