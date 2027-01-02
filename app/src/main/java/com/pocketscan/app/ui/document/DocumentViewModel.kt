package com.pocketscan.app.ui.document

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.data.db.DocumentEntity
import com.pocketscan.app.data.db.PageEntity
import com.pocketscan.app.ocr.OcrEngine
import com.pocketscan.app.scan.ShareQuality
import com.pocketscan.app.util.GallerySaver
import com.pocketscan.app.util.ImageUtils
import com.pocketscan.app.util.ShareUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import com.pocketscan.app.scan.PdfProtector
import com.pocketscan.app.util.ExportCentre
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DocumentViewModel(
    private val repository: DocumentRepository,
    private val context: Context,
    private val ocrEngine: OcrEngine,
    private val documentId: String,
    /**
     * Work runs here rather than in [viewModelScope] so leaving the screen — to WhatsApp, to
     * the gallery — does not cancel an export halfway through.
     */
    private val workScope: CoroutineScope? = null
) : ViewModel() {

    /** Where exports run: the app-wide scope when one was given, else this screen's. */
    private val scope: CoroutineScope get() = workScope ?: viewModelScope

    data class UiState(
        val busy: Boolean = false,
        val status: String? = null,
        val message: String? = null
    )

    val document: StateFlow<DocumentEntity?> = repository.document(documentId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val pages: StateFlow<List<PageEntity>> = repository.pages(documentId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Every tag already in use, so the dialog offers them instead of making the user type them. */
    val allTags: StateFlow<List<String>> = repository.tags()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    fun rename(name: String) {
        viewModelScope.launch { repository.renameDocument(documentId, name) }
    }

    /** Replaces this scan's tags. Filing a scan deliberately does not touch its date. */
    fun setTags(tags: List<String>) {
        viewModelScope.launch {
            repository.setDocumentTags(documentId, tags)
            _uiState.value = UiState(
                message = if (tags.isEmpty()) {
                    "Tags removed"
                } else {
                    "Tagged with ${tags.joinToString(", ")}"
                }
            )
        }
    }

    fun deleteDocument(onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.deleteDocument(documentId)
            onDeleted()
        }
    }

    fun deletePage(pageId: String) {
        viewModelScope.launch { repository.deletePage(pageId) }
    }

    fun insertBlankAfter(pageId: String) {
        viewModelScope.launch { repository.insertBlankPage(documentId, pageId) }
    }

    fun duplicatePage(pageId: String) {
        viewModelScope.launch { repository.duplicatePage(pageId) }
    }

    /** Writes the order that came out of the drag sheet. */
    fun reorder(orderedIds: List<String>) {
        viewModelScope.launch { repository.reorderPages(documentId, orderedIds) }
    }

    fun movePage(pageId: String, direction: Int) {
        viewModelScope.launch { repository.movePage(pageId, direction) }
    }

    /** Imports into this document and reports the first new page, so the caller can open it. */
    fun importPages(uris: List<Uri>, onImported: (firstPageId: String?) -> Unit = {}) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.value = UiState(busy = true, status = "Importing ${uris.size} image(s)…")
            val bitmaps = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri -> ImageUtils.loadFromUri(context, uri) }
            }
            if (bitmaps.isEmpty()) {
                _uiState.value = UiState(message = "Those images could not be opened")
                return@launch
            }
            val pageIds = repository.addPages(documentId, bitmaps)
            _uiState.value = UiState()
            onImported(pageIds.firstOrNull())
        }
    }

    /**
     * Builds a PDF with an invisible text layer, so every page stays searchable
     * (Ctrl+F, Acrobat, Drive preview, Spotlight).
     */
    fun exportSearchablePdf(quality: ShareQuality = ShareQuality.EXCELLENT) {
        if (_uiState.value.busy) return
        scope.launch {
            _uiState.value = UiState(busy = true, status = "Preparing pages…")
            try {
                val file = repository.exportSearchablePdf(documentId, ocrEngine, quality) { progress ->
                    _uiState.value = UiState(busy = true, status = progress.label)
                    ExportCentre.progress(
                        context = context,
                        text = progress.label,
                        done = progress.current,
                        total = progress.total
                    )
                }
                ExportCentre.cancel(context)
                _uiState.value = when {
                    file == null -> UiState(message = "Nothing to export yet")
                    ShareUtils.shareFile(context, file, "application/pdf", "Share searchable PDF") ->
                        // Telling the user the size they got back is what makes the
                        // Good / Best / Excellent choice meaningful.
                        UiState(message = "PDF ready \u00b7 ${humanSize(file.length())}")
                    else -> UiState(message = "The PDF was built, but no app could open the share sheet")
                }
                if (file != null) ExportCentre.finish(context, file, "application/pdf", "Searchable PDF ready")
            } catch (t: Throwable) {
                // A failed export must never look like a crash: the OS would close the app.
                _uiState.value = UiState(message = "Couldn't build the PDF: ${t.friendly()}")
            }
        }
    }

    /**
     * Exports every page as a JPG with its OCR text embedded in the file metadata,
     * plus `.txt` sidecars, then opens the share sheet (Drive, Files, email…).
     */
    fun exportSearchableImages(quality: ShareQuality = ShareQuality.EXCELLENT) {
        if (_uiState.value.busy) return
        viewModelScope.launch {
            _uiState.value = UiState(busy = true, status = "Preparing pages…")
            try {
                val export = repository.exportSearchableImages(documentId, ocrEngine, quality) { progress ->
                    _uiState.value = UiState(busy = true, status = progress.label)
                }
                if (export == null || export.images.isEmpty()) {
                    _uiState.value = UiState(message = "Nothing to export yet")
                    return@launch
                }

                val shared = ShareUtils.shareFiles(
                    context,
                    export.images,
                    "image/jpeg",
                    "Save searchable pages to…"
                )
                _uiState.value = UiState(
                    message = if (shared) {
                        "Exported ${export.images.size} searchable JPG(s) · text saved as .txt"
                    } else {
                        "Exported ${export.images.size} JPG(s), but no app could open the share sheet"
                    }
                )
            } catch (t: Throwable) {
                _uiState.value = UiState(message = "Couldn't export the images: ${t.friendly()}")
            }
        }
    }

    /**
     * Puts the recognised text into a Word file, so it can be edited on a computer.
     *
     * No size question: a `.docx` of plain text is a few kilobytes, so there is nothing to
     * choose between Good and Excellent here.
     */
    fun exportWord() {
        if (_uiState.value.busy) return
        scope.launch {
            _uiState.value = UiState(busy = true, status = "Reading the pages…")
            try {
                val file = repository.exportWord(documentId, ocrEngine) { progress ->
                    _uiState.value = UiState(busy = true, status = progress.label)
                    ExportCentre.progress(
                        context = context,
                        text = progress.label,
                        done = progress.current,
                        total = progress.total
                    )
                }
                ExportCentre.cancel(context)
                _uiState.value = when {
                    file == null -> UiState(
                        message = "No text to put in a Word file yet — run Extract text first"
                    )
                    ShareUtils.shareFile(
                        context,
                        file,
                        DOCX_MIME,
                        "Share the Word document"
                    ) -> UiState(message = "Word document ready · ${humanSize(file.length())}")
                    else -> UiState(
                        message = "The Word file was written, but no app could open the share sheet"
                    )
                }
                if (file != null) {
                    ExportCentre.finish(context, file, DOCX_MIME, "Word document ready")
                }
            } catch (t: Throwable) {
                _uiState.value = UiState(message = "Couldn't build the Word file: ${t.friendly()}")
            }
        }
    }

    /** Every page as one tall JPG, for chats and forms where page breaks are in the way. */
    fun exportLongImage(quality: ShareQuality = ShareQuality.GOOD) {
        if (_uiState.value.busy) return
        scope.launch {
            _uiState.value = UiState(busy = true, status = "Preparing pages…")
            try {
                val export = repository.exportLongImage(documentId, ocrEngine, quality) { progress ->
                    _uiState.value = UiState(busy = true, status = progress.label)
                    ExportCentre.progress(
                        context = context,
                        text = progress.label,
                        done = progress.current,
                        total = progress.total
                    )
                }
                ExportCentre.cancel(context)
                val file = export?.images?.firstOrNull()
                if (file == null) {
                    _uiState.value = UiState(message = "Nothing to export yet")
                    return@launch
                }
                val shared = ShareUtils.shareFile(
                    context,
                    file,
                    "image/jpeg",
                    "Share the long image"
                )
                _uiState.value = UiState(
                    message = if (shared) {
                        "One long image ready · ${humanSize(file.length())}"
                    } else {
                        "The image was saved, but no app could open the share sheet"
                    }
                )
                ExportCentre.finish(context, file, "image/jpeg", "Long image ready")
            } catch (t: Throwable) {
                _uiState.value = UiState(message = "Couldn't join the pages: ${t.friendly()}")
            }
        }
    }

    /**
     * Builds the searchable PDF and puts a password on it, then offers it for sharing.
     *
     * Two steps on purpose: the exporter stays the single place that draws pages and text, and
     * encryption is a separate pass over the finished file.
     */
    fun exportProtectedPdf(password: String) {
        if (_uiState.value.busy) return
        scope.launch {
            _uiState.value = UiState(busy = true, status = "Preparing pages…")
            try {
                val plain = repository.exportSearchablePdf(
                    documentId,
                    ocrEngine,
                    // Fitting a whole document into a password-protected email is the point,
                    // so the middle quality is the sensible default.
                    ShareQuality.BEST
                ) { progress ->
                    _uiState.value = UiState(busy = true, status = progress.label)
                    ExportCentre.progress(context, progress.label, progress.current, progress.total)
                }
                ExportCentre.cancel(context)

                if (plain == null) {
                    _uiState.value = UiState(message = "Nothing to export yet")
                    return@launch
                }

                _uiState.value = UiState(busy = true, status = "Locking the PDF…")
                val target = PdfProtector.protectedTarget(plain)
                val protected = PdfProtector.protect(context, plain, target, password)

                protected.fold(
                    onSuccess = { file ->
                        ShareUtils.shareFile(context, file, "application/pdf", "Share protected PDF")
                        _uiState.value = UiState(
                            message = "Protected PDF ready \u00b7 ${ExportCentre.humanSize(file.length())}"
                        )
                        ExportCentre.finish(context, file, "application/pdf", "Protected PDF ready")
                    },
                    onFailure = { error ->
                        _uiState.value = UiState(
                            message = "Couldn't lock the PDF: " +
                                (error.message?.takeIf { it.isNotBlank() } ?: "unknown error")
                        )
                    }
                )
            } catch (t: Throwable) {
                _uiState.value = UiState(message = "Couldn't build the PDF: ${t.friendly()}")
            }
        }
    }

    /**
     * Copies every page into the phone's gallery (Pictures/PocketScan) at the chosen size.
     * On Android 9 and older the screen asks for WRITE_EXTERNAL_STORAGE first.
     */
    fun saveToGallery(quality: ShareQuality = ShareQuality.BEST) {
        if (_uiState.value.busy) return
        scope.launch {
            _uiState.value = UiState(busy = true, status = "Preparing pages…")
            try {
                val staged = repository.stageGalleryPages(documentId, quality, ocrEngine) { progress ->
                    _uiState.value = UiState(busy = true, status = progress.label)
                    ExportCentre.progress(context, progress.label, progress.current, progress.total)
                }
                ExportCentre.cancel(context)
                if (staged.isEmpty()) {
                    _uiState.value = UiState(message = "Nothing to save yet")
                    return@launch
                }
                var saved = 0
                withContext(Dispatchers.IO) {
                    staged.forEach { page ->
                        if (GallerySaver.saveFile(context, page.file, page.displayName) != null) {
                            saved++
                        }
                    }
                }
                _uiState.value = UiState(
                    message = if (saved == staged.size) {
                        "Saved $saved page(s) to Pictures/PocketScan"
                    } else {
                        "Saved $saved of ${staged.size} page(s) to Pictures/PocketScan"
                    }
                )
            } catch (t: Throwable) {
                _uiState.value = UiState(
                    message = "Couldn't save to the gallery: " +
                        (t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName)
                )
            }
        }
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }

    /** Short, human-size explanation for the status bar — no stack traces in the UI. */
    private fun Throwable.friendly(): String =
        message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName

    private companion object {
        /**
         * Word's official MIME type for `.docx`. Named here rather than inline so the share sheet
         * and the notification cannot drift apart, and so a reader sees there is nothing exotic
         * about a "Word document" — it is a zip of XML.
         */
        const val DOCX_MIME =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    }

    /** "1.4 MB", for the message after an export. */
    private fun humanSize(bytes: Long): String = when {
        bytes >= 1_048_576 -> String.format(java.util.Locale.getDefault(), "%.1f MB", bytes / 1_048_576f)
        bytes >= 1_024 -> "${bytes / 1_024} KB"
        else -> "$bytes B"
    }
}
