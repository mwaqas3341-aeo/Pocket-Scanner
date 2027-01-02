package com.pocketscan.app.scan

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File

/**
 * Makes an imported PDF readable, including the ones with a password on them.
 *
 * Two tools are involved, used in the order that costs least:
 *
 * 1. **Android's own `PdfRenderer`** renders almost every PDF with no library at all — but it
 *    refuses an encrypted file with a `SecurityException`, and the platform API has no parameter
 *    for a password.
 * 2. **pdfbox-android**, already inside the app for "Protect PDF with a password", *can* be told
 *    the password. It is slower and heavier, so it is used only to produce a decrypted copy of an
 *    encrypted file; rendering still happens in `PdfRenderer`.
 *
 * The user-visible difference matters: before this, a protected PDF produced "That PDF could not
 * be opened. It may be password protected or damaged" and stopped there, with no way to type the
 * password the person obviously already knew.
 */
object PdfUnlocker {

    /** What happened to the file that was picked. */
    sealed interface Outcome {

        /** Readable as-is; render this file. */
        data class Opened(val file: File) : Outcome

        /** Encrypted and no password has been supplied yet — ask for one. */
        data object NeedsPassword : Outcome

        /** A password was tried and it did not open the file. */
        data object WrongPassword : Outcome

        /** Not a PDF, or damaged beyond reading. */
        data object Unreadable : Outcome
    }

    /**
     * Copies [uri] into the cache and reports how it can be read.
     *
     * [password] is null on the first attempt: most files are not protected, so the cheap path
     * (plain `PdfRenderer`) is tried first and only its failure leads to asking for anything.
     */
    fun prepare(context: Context, uri: Uri, password: String?): Outcome {
        val copy = copyToCache(context, uri) ?: return Outcome.Unreadable

        if (password == null) {
            if (isReadable(copy)) return Outcome.Opened(copy)
            val encrypted = looksEncrypted(context, copy)
            copy.delete()
            return if (encrypted) Outcome.NeedsPassword else Outcome.Unreadable
        }

        val opened = decrypt(context, copy, password)
        val rejection = if (opened == null) passwordRejected(context, copy, password) else false
        copy.delete()
        return when {
            opened != null -> Outcome.Opened(opened)
            rejection -> Outcome.WrongPassword
            else -> Outcome.Unreadable
        }
    }

    /** Removes the temporary copies this object makes, so the cache never grows. */
    fun clearCache(context: Context) {
        runCatching { cacheDir(context).listFiles()?.forEach { file -> file.delete() } }
    }

    // --------------------------------------------------------------- internals

    /** True when plain `PdfRenderer` can open the file and it has at least one page. */
    private fun isReadable(file: File): Boolean = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer -> renderer.pageCount > 0 }
        }
    }.getOrDefault(false)

    /**
     * True when the file refuses to open *because it is encrypted*.
     *
     * Every other failure means "damaged": only `InvalidPasswordException` means there is
     * something to ask the user.
     */
    private fun looksEncrypted(context: Context, file: File): Boolean = runCatching {
        PdfProtector.init(context)
        PDDocument.load(file).close()
        false
    }.getOrElse { error -> error is InvalidPasswordException }

    /** True when pdfbox says the file itself is fine but the password was not the right one. */
    private fun passwordRejected(context: Context, file: File, password: String): Boolean =
        runCatching {
            PdfProtector.init(context)
            PDDocument.load(file, password).close()
            false
        }.getOrElse { error -> error is InvalidPasswordException }

    /** Saves an unencrypted copy using the given password, or null when it did not work. */
    private fun decrypt(context: Context, source: File, password: String): File? = runCatching {
        PdfProtector.init(context)
        PDDocument.load(source, password).use { document ->
            document.isAllSecurityToBeRemoved = true
            val target = File(cacheDir(context), "import-unlocked-${System.nanoTime()}.pdf")
            document.save(target)
            target.takeIf { it.length() > 0 }
        }
    }.getOrNull()

    private fun copyToCache(context: Context, uri: Uri): File? = runCatching {
        val target = File(cacheDir(context), "import-${System.nanoTime()}.pdf")
        val stream = context.contentResolver.openInputStream(uri) ?: return null
        stream.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
        target.takeIf { it.length() > 0 }
    }.getOrNull()

    private fun cacheDir(context: Context): File =
        File(context.cacheDir, "pdf-import").apply { if (!exists()) mkdirs() }
}
