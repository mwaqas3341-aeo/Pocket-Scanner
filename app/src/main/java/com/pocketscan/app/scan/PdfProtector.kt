package com.pocketscan.app.scan

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import java.io.File

/**
 * Puts a password on a PDF.
 *
 * Android's built-in `PdfDocument` can only *write* PDFs — it has no encryption — so this is the
 * one job that needs a real PDF library (pdfbox-android). The file is written twice: once by the
 * normal exporter, then re-saved encrypted. That keeps the searchable text layer and the page
 * images exactly as they were and only adds the lock.
 *
 * Everything returns a [Result] and never throws: a password mistake must show a message, not
 * close the app.
 */
object PdfProtector {

    @Volatile
    private var initialised = false

    /** pdfbox needs its font/CMap resources unpacked once per process. */
    fun init(context: Context) {
        if (initialised) return
        runCatching { PDFBoxResourceLoader.init(context.applicationContext) }
        initialised = true
    }

    /**
     * Encrypts [source] into [target].
     *
     * [password] is what the recipient has to type. The owner password is generated from it, so
     * the document can be opened but not re-saved without the password — which is the behaviour
     * people expect from "protect this file".
     */
    fun protect(
        context: Context,
        source: File,
        target: File,
        password: String
    ): Result<File> = runCatching {
        init(context)
        require(password.isNotBlank()) { "The password cannot be empty" }
        require(source.exists()) { "The PDF was not built" }

        PDDocument.load(source).use { document ->
            val permissions = AccessPermission().apply {
                // Reading, printing and copy/paste stay allowed; editing does not. The setters
                // are called explicitly because PDFBox's primitive getters/setters do not form
                // a Kotlin property.
                setCanPrint(true)
                setCanExtractContent(true)
                setCanModifyAnnotations(false)
                setCanModify(false)
                setCanFillInForm(false)
            }
            val policy = StandardProtectionPolicy(
                password + "#owner",
                password,
                permissions
            ).apply {
                // 128-bit AES is readable by every PDF viewer people actually use.
                encryptionKeyLength = 128
            }
            document.protect(policy)
            target.parentFile?.mkdirs()
            document.save(target)
        }
        require(target.length() > 0) { "The protected file came out empty" }
        target
    }

    /** A sibling file name that cannot collide with the original. */
    fun protectedTarget(source: File): File =
        File(source.parentFile, source.nameWithoutExtension + "-protected.pdf")
}
