package com.pocketscan.app.data

import android.graphics.Bitmap
import com.pocketscan.app.data.db.DocumentDao
import com.pocketscan.app.data.db.DocumentEntity
import com.pocketscan.app.data.db.FolderEntity
import com.pocketscan.app.data.db.PageEntity
import com.pocketscan.app.data.db.PageMatch
import com.pocketscan.app.ocr.OcrEngine
import com.pocketscan.app.ocr.OcrResult
import com.pocketscan.app.ocr.OcrWordCodec
import com.pocketscan.app.scan.DocumentProcessor
import com.pocketscan.app.scan.ImageStore
import com.pocketscan.app.scan.Adjustments
import com.pocketscan.app.scan.AnnotationOp
import com.pocketscan.app.scan.PageAnnotator
import com.pocketscan.app.scan.TableDetector
import com.pocketscan.app.scan.WordExporter
import com.pocketscan.app.scan.NormQuad
import com.pocketscan.app.scan.PdfExporter
import com.pocketscan.app.scan.PdfPage
import com.pocketscan.app.scan.ScanFilter
import com.pocketscan.app.backup.DocumentArchive
import com.pocketscan.app.scan.ShareQuality
import com.pocketscan.app.stamp.StampPlacement
import com.pocketscan.app.stamp.StampRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Progress callback payload for long OCR/export jobs. */
data class OcrProgress(
    val current: Int,
    val total: Int,
    val label: String = ""
)

/** Result of exporting every page as a searchable JPG. */
data class ImageExport(
    val images: List<File>,
    val textFile: File?,
    val folder: File
)

/**
 * Single source of truth for documents + pages.
 * All heavy bitmap work happens on Dispatchers.IO / Default.
 */
class DocumentRepository(
    private val dao: DocumentDao,
    private val imageStore: ImageStore,
    private val processor: DocumentProcessor,
    private val pdfExporter: PdfExporter,
    /** How new scans are named — set in Profile → File naming. */
    private val namer: NamePreferences
) {

    /**
     * The library list. [query] matches the name, the recognised text **and the labels**;
     * [tag] narrows to one label without touching the search box, so a filter survives a search.
     */
    fun documents(
        query: String,
        folderId: String? = null,
        tag: String? = null
    ): Flow<List<DocumentEntity>> = dao.observeDocuments(query, folderId, tag)

    /** Every label in use, alphabetical and de-duplicated regardless of case. */
    fun tags(): Flow<List<String>> = dao.observeTagRows().map { rows -> TagCodec.merge(rows) }

    /** Everything in the trash, newest deletion first. */
    fun trash(): Flow<List<DocumentEntity>> = dao.observeTrash()

    fun trashCount(): Flow<Int> = dao.observeTrashCount()

    fun folders(): Flow<List<FolderEntity>> = dao.observeFolders()

    /** Page-level search hits: every JPG is individually searchable. */
    fun pageMatches(query: String): Flow<List<PageMatch>> = dao.observePageMatches(query)

    fun document(id: String): Flow<DocumentEntity?> = dao.observeDocument(id)

    fun pages(documentId: String): Flow<List<PageEntity>> = dao.observePages(documentId)

    suspend fun getDocument(id: String): DocumentEntity? = dao.getDocument(id)

    suspend fun getPage(id: String): PageEntity? = dao.getPage(id)

    // ------------------------------------------------------------------ create

    /**
     * What a create/add produces: the document to show, and the pages that were just
     * added (in order) so the caller can open the first one in the crop editor straight
     * away — no detour through the document thumbnail grid.
     */
    data class Created(val documentId: String, val pageIds: List<String>) {
        val firstPageId: String? get() = pageIds.firstOrNull()
    }

    suspend fun createDocument(name: String?, bitmaps: List<Bitmap>): String =
        createDocumentWithPages(name, bitmaps).documentId

    suspend fun createDocumentWithPages(name: String?, bitmaps: List<Bitmap>): Created =
        withContext(Dispatchers.IO) {
            val documentId = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            dao.upsertDocument(
                DocumentEntity(
                    id = documentId,
                    name = name?.takeIf { it.isNotBlank() } ?: defaultName(now),
                    createdAt = now,
                    updatedAt = now
                )
            )
            val pageIds = bitmaps.mapIndexed { index, bitmap -> insertPage(documentId, index, bitmap) }
            refreshMeta(documentId)
            Created(documentId, pageIds)
        }

    suspend fun addPages(documentId: String, bitmaps: List<Bitmap>): List<String> =
        withContext(Dispatchers.IO) {
            var position = (dao.getPages(documentId).maxOfOrNull { it.position } ?: -1) + 1
            val pageIds = bitmaps.map { bitmap -> insertPage(documentId, position++, bitmap) }
            refreshMeta(documentId)
            pageIds
        }

    /**
     * The next page in [documentId] after [afterPosition] that the user has not cropped yet
     * — how a multi-shot capture walks the user through page after page, one at a time.
     */
    suspend fun nextUneditedPageId(documentId: String, afterPosition: Int): String? =
        withContext(Dispatchers.IO) {
            dao.getPages(documentId)
                .firstOrNull {
                    it.position > afterPosition && it.processedPath == null && it.quad == null
                }
                ?.id
        }

    private suspend fun insertPage(documentId: String, position: Int, bitmap: Bitmap): String {
        val pageId = UUID.randomUUID().toString()
        val path = imageStore.saveOriginal(documentId, pageId, bitmap)
        dao.upsertPage(
            PageEntity(
                id = pageId,
                documentId = documentId,
                position = position,
                originalPath = path,
                filter = ScanFilter.MAGIC_COLOR.id
            )
        )
        return pageId
    }

    // ------------------------------------------------------------------- edits

    /**
     * Applies rotation + perspective correction + filter + manual adjustments to a page
     * and stores the result. Passing [NormQuad.FULL], [ScanFilter.ORIGINAL] and neutral
     * adjustments resets the page to the raw capture.
     */
    suspend fun applyEdit(
        pageId: String,
        quad: NormQuad,
        filter: ScanFilter,
        rotationDegrees: Int = 0,
        adjustments: Adjustments = Adjustments.NONE
    ) = withContext(Dispatchers.Default) {
        val page = dao.getPage(pageId) ?: return@withContext
        // 2600 px on the long edge still prints at 300 dpi on A4, and warping it costs a
        // fraction of what a full 12 MP original does — the difference is felt on every save.
        val original = imageStore.loadBitmap(page.originalPath, CROP_SOURCE_DIM)
            ?: return@withContext

        val rotated = processor.rotate(original, rotationDegrees)
        val adj = adjustments.clamped()
        val shouldReset = quad.isFull() && filter == ScanFilter.ORIGINAL &&
            rotationDegrees % 360 == 0 && adj.isIdentity

        if (shouldReset) {
            imageStore.deleteFile(page.processedPath)
            dao.updatePage(
                page.copy(
                    processedPath = null,
                    quad = null,
                    filter = ScanFilter.ORIGINAL.id,
                    brightness = 0,
                    contrast = 0,
                    detail = 0
                // The image changed, so cached OCR is stale — but a hand-typed
                // correction is the user's wording and is kept (see the helper).
                ).withImageChangedOcr()
            )
            refreshMeta(page.documentId)
            refreshDocumentText(page.documentId)
            return@withContext
        }

        // Rotate the stored original too, so future edits start from a corrected base.
        val rotatedOriginalPath =
            if (rotationDegrees % 360 != 0) {
                imageStore.saveOriginal(page.documentId, page.id, rotated)
            } else {
                page.originalPath
            }

        val processed = processor.process(rotated, quad, filter, adjustments = adj)
        val processedPath = imageStore.saveProcessed(page.documentId, page.id, processed)

        dao.updatePage(
            page.copy(
                originalPath = rotatedOriginalPath,
                processedPath = processedPath,
                quad = quad.encode(),
                filter = filter.id,
                brightness = adj.brightness,
                contrast = adj.contrast,
                detail = adj.detail
            ).withImageChangedOcr()
        )
        refreshMeta(page.documentId)
        refreshDocumentText(page.documentId)
    }

    suspend fun renameDocument(id: String, name: String) = withContext(Dispatchers.IO) {
        if (name.isBlank()) return@withContext
        dao.rename(id, name.trim(), System.currentTimeMillis())
    }

    /**
     * Moves a scan to the trash. Nothing is erased yet — the row and its files stay on the
     * phone so [restoreDocument] can bring it back, and the library (and search, and the
     * Tools page picker) stop showing it immediately.
     */
    suspend fun trashDocument(id: String): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        dao.trash(id, now)
        now
    }

    suspend fun restoreDocument(id: String) = withContext(Dispatchers.IO) {
        dao.restore(id)
        refreshMeta(id)
    }

    /** Really deletes a scan — files included. Used from the trash, never from the library. */
    suspend fun deleteDocument(id: String) = withContext(Dispatchers.IO) {
        dao.deleteDocument(id) // cascade removes pages
        imageStore.deleteDocument(id)
    }

    suspend fun emptyTrash(): Int = withContext(Dispatchers.IO) {
        val doomed = dao.getTrash()
        dao.purgeTrash()
        doomed.forEach { imageStore.deleteDocument(it.id) }
        doomed.size
    }

    /** Deletes anything that has been in the trash for longer than [days] days. */
    suspend fun purgeOldTrash(days: Int = 30): Int = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - days * 24L * 60L * 60L * 1000L
        val doomed = dao.getTrash().filter { (it.deletedAt ?: 0L) < cutoff }
        doomed.forEach { deleteDocument(it.id) }
        doomed.size
    }

    // --------------------------------------------------------------------- tags

    /** Replaces the labels on one scan; the library order is left alone on purpose. */
    suspend fun setDocumentTags(documentId: String, tags: List<String>) =
        withContext(Dispatchers.IO) { dao.setTags(documentId, TagCodec.join(tags)) }

    /** Same, for a multi-select: every chosen scan ends up with exactly these labels. */
    suspend fun setDocumentTags(documentIds: List<String>, tags: List<String>) {
        val joined = TagCodec.join(tags)
        withContext(Dispatchers.IO) { documentIds.forEach { id -> dao.setTags(id, joined) } }
    }

    /** The labels on one scan, read from the row the screen already holds. */
    fun tagsOf(document: DocumentEntity): List<String> = TagCodec.parse(document.tags)

    // ------------------------------------------------------------------ folders

    suspend fun createFolder(name: String): FolderEntity = withContext(Dispatchers.IO) {
        val clean = name.trim().ifBlank { "Folder" }
        val folder = FolderEntity(
            id = UUID.randomUUID().toString(),
            name = clean.take(48),
            createdAt = System.currentTimeMillis(),
            sortOrder = (dao.getFolders().maxOfOrNull { it.sortOrder } ?: 0) + 1
        )
        dao.upsertFolder(folder)
        folder
    }

    suspend fun renameFolder(id: String, name: String) = withContext(Dispatchers.IO) {
        dao.renameFolder(id, name.trim().ifBlank { "Folder" }.take(48))
    }

    /** Removes a folder; its scans are kept and left unfiled, never deleted. */
    suspend fun deleteFolder(id: String) = withContext(Dispatchers.IO) {
        dao.clearFolder(id)
        dao.deleteFolder(id)
    }

    suspend fun moveToFolder(documentIds: List<String>, folderId: String?) =
        withContext(Dispatchers.IO) {
            documentIds.forEach { dao.setDocumentFolder(it, folderId) }
        }

    suspend fun getFolder(id: String): FolderEntity? = withContext(Dispatchers.IO) {
        dao.getFolder(id)
    }

    suspend fun getFolders(): List<FolderEntity> = withContext(Dispatchers.IO) { dao.getFolders() }

    suspend fun markFolderSynced(id: String, driveFolderId: String?) =
        withContext(Dispatchers.IO) { dao.setFolderDriveId(id, driveFolderId) }

    /** Writes a whole new page order in one go — what a drag-and-drop ends with. */
    suspend fun reorderPages(documentId: String, orderedIds: List<String>) =
        withContext(Dispatchers.IO) {
            val known = dao.getPages(documentId).map { it.id }.toSet()
            var position = 0
            orderedIds.forEach { pageId ->
                if (pageId in known) {
                    dao.setPosition(pageId, position)
                    position++
                }
            }
            reindex(documentId)
            refreshMeta(documentId)
            refreshDocumentText(documentId)
        }

    suspend fun deletePage(pageId: String) = withContext(Dispatchers.IO) {
        val page = dao.getPage(pageId) ?: return@withContext
        imageStore.deleteFile(page.originalPath)
        imageStore.deleteFile(page.processedPath)
        dao.deletePage(pageId)
        reindex(page.documentId)
        refreshMeta(page.documentId)
        refreshDocumentText(page.documentId)
    }

    /** Moves a page one slot earlier (-1) or later (+1). */
    suspend fun movePage(pageId: String, direction: Int) = withContext(Dispatchers.IO) {
        val page = dao.getPage(pageId) ?: return@withContext
        val pages = dao.getPages(page.documentId).toMutableList()
        val index = pages.indexOfFirst { it.id == pageId }
        val target = index + direction
        if (index < 0 || target < 0 || target >= pages.size) return@withContext
        val moved = pages.removeAt(index)
        pages.add(target, moved)
        pages.forEachIndexed { position, item -> dao.setPosition(item.id, position) }
        refreshMeta(page.documentId)
    }

    // ---------------------------------------------------------------- reading

    suspend fun userPages(documentId: String): List<PageEntity> = withContext(Dispatchers.IO) {
        dao.getPages(documentId)
    }

    suspend fun allDocuments(): List<DocumentEntity> = withContext(Dispatchers.IO) {
        dao.getAllDocuments()
    }

    /** Every page, newest document first — the grid behind the Tools tab. */
    fun recentPages(limit: Int = 200): Flow<List<PageMatch>> = dao.observeRecentPages(limit)

    data class LibraryStats(
        val documents: Int,
        val pages: Int,
        val storageBytes: Long
    )

    suspend fun stats(): LibraryStats = withContext(Dispatchers.IO) {
        LibraryStats(
            documents = dao.countDocuments(),
            pages = dao.countPages(),
            storageBytes = imageStore.storageBytes()
        )
    }

    suspend fun documentExists(documentId: String): Boolean = withContext(Dispatchers.IO) {
        dao.getDocument(documentId) != null
    }

    /**
     * Joins several scans into one new document, in the order given.
     *
     * The page files are **copied**, not moved: the sources stay readable (and untouched) until
     * [deleteSources] removes them at the end, so a merge that runs out of storage half-way
     * still leaves at least one intact document behind.
     */
    suspend fun mergeDocuments(
        sourceIds: List<String>,
        name: String?,
        deleteSources: Boolean = false
    ): Created? = withContext(Dispatchers.IO) {
        if (sourceIds.size < 2) return@withContext null

        val documentId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        dao.upsertDocument(
            DocumentEntity(
                id = documentId,
                name = name?.takeIf { it.isNotBlank() } ?: "Merged · ${defaultName(now)}",
                createdAt = now,
                updatedAt = now
            )
        )

        val newPageIds = ArrayList<String>()
        var position = 0
        for (sourceId in sourceIds) {
            for (page in dao.getPages(sourceId)) {
                val pageId = UUID.randomUUID().toString()
                val dir = imageStore.documentDir(documentId)
                val original = copyInto(File(page.originalPath), File(dir, "page_$pageId.jpg"))
                    ?: continue
                val processed = page.processedPath
                    ?.let { copyInto(File(it), File(dir, "page_${pageId}_processed.jpg")) }

                dao.upsertPage(
                    PageEntity(
                        id = pageId,
                        documentId = documentId,
                        position = position++,
                        originalPath = original,
                        processedPath = processed,
                        quad = page.quad,
                        filter = page.filter,
                        // The files moved, so the OCR still describes the new path —
                        // including the mark that says a human typed this text.
                        ocrText = page.ocrText,
                        ocrWords = page.ocrWords,
                        ocrSourcePath = (processed ?: original).let { path ->
                            if (page.isTextEdited) PageEntity.EDITED_PREFIX + path else path
                        },
                        brightness = page.brightness,
                        contrast = page.contrast,
                        detail = page.detail
                    )
                )
                newPageIds.add(pageId)
            }
        }

        if (newPageIds.isEmpty()) {
            dao.deleteDocument(documentId)
            imageStore.deleteDocument(documentId)
            return@withContext null
        }

        refreshMeta(documentId)
        refreshDocumentText(documentId)
        if (deleteSources) sourceIds.forEach { id -> deleteDocument(id) }
        Created(documentId, newPageIds)
    }

    private fun copyInto(source: File, target: File): String? = runCatching {
        if (!source.exists()) return@runCatching null
        target.parentFile?.mkdirs()
        source.copyTo(target, overwrite = true)
        target.absolutePath
    }.getOrNull()

    /**
     * Stores a page that was drawn on (text, eraser, watermark) as its new processed image.
     *
     * Same contract as [applyStamp]: the untouched capture is kept, so re-cropping still works,
     * and the cached OCR is dropped because the picture changed.
     */
    suspend fun replaceProcessed(pageId: String, bitmap: Bitmap): String? =
        withContext(Dispatchers.Default) {
            val page = dao.getPage(pageId) ?: return@withContext null
            val path = imageStore.saveProcessed(page.documentId, page.id, bitmap)
            dao.upsertPage(page.copy(processedPath = path).withImageChangedOcr())
            refreshMeta(page.documentId)
            refreshDocumentText(page.documentId)
            path
        }

    /**
     * Recreates one scan from a Drive backup.
     *
     * Document and page ids are **kept**, so a backup stays incremental: the next run compares
     * updatedAt values instead of re-uploading everything. [bytesFor] reads a page image out of
     * the unpacked archive by its entry name.
     */
    suspend fun restoreDocument(
        restored: DocumentArchive.RestoredDocument,
        bytesFor: (String) -> ByteArray?
    ): Boolean = withContext(Dispatchers.IO) {
        if (restored.id.isBlank() || restored.pages.isEmpty()) return@withContext false
        if (dao.getDocument(restored.id) != null) return@withContext false

        dao.upsertDocument(
            DocumentEntity(
                id = restored.id,
                name = restored.name.ifBlank { "Restored scan" },
                createdAt = restored.createdAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
                updatedAt = restored.updatedAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
                pageCount = restored.pages.size,
                thumbnailPath = null,
                ocrText = null,
                // Labels and the folder came in the archive (format v2). A v1 archive has
                // neither, and restoring one simply lands the scan unfiled and unlabelled.
                tags = TagCodec.join(TagCodec.parse(restored.tags))
            )
        )

        var written = 0
        restored.pages.forEach { page ->
            val originalBytes = bytesFor(page.originalEntry) ?: return@forEach
            val originalPath = imageStore.writeRaw(restored.id, page.originalEntry, originalBytes)
            val processedPath = page.processedEntry
                ?.let { entry -> bytesFor(entry)?.let { imageStore.writeRaw(restored.id, entry, it) } }

            dao.upsertPage(
                PageEntity(
                    id = page.id,
                    documentId = restored.id,
                    position = page.position,
                    originalPath = originalPath,
                    processedPath = processedPath,
                    quad = page.quad,
                    filter = page.filter,
                    ocrText = page.ocrText,
                    ocrWords = page.ocrWords,
                    ocrSourcePath = page.ocrSource,
                    brightness = page.brightness,
                    contrast = page.contrast,
                    detail = page.detail
                )
            )
            written++
        }

        if (written == 0) {
            dao.deleteDocument(restored.id)
            return@withContext false
        }
        folderNamed(restored.folderName)?.let { folder ->
            dao.setDocumentFolder(restored.id, folder.id)
        }
        refreshDocumentText(restored.id)
        refreshMeta(restored.id)
        true
    }

    /**
     * The local folder with this name, created if the phone does not have it yet.
     *
     * Matched ignoring case and surrounding spaces, because "Invoices" and "invoices " are the
     * same folder as far as a person is concerned, and a restore should not produce two.
     */
    private suspend fun folderNamed(name: String?): FolderEntity? {
        val wanted = name?.trim().orEmpty()
        if (wanted.isEmpty()) return null
        dao.getFolders().firstOrNull { folder -> folder.name.equals(wanted, ignoreCase = true) }
            ?.let { return it }
        return createFolder(wanted)
    }

    suspend fun page(pageId: String): PageEntity? = withContext(Dispatchers.IO) {
        dao.getPage(pageId)
    }

    suspend fun loadPageBitmap(page: PageEntity, maxDimension: Int = 0): Bitmap? =
        withContext(Dispatchers.IO) { imageStore.loadBitmap(page.displayPath, maxDimension) }

    // -------------------------------------------------------------------- OCR

    /**
     * Runs OCR for every page that doesn't have a fresh result yet (or all of them
     * when [force] is true), then rebuilds the document's aggregate text.
     *
     * Cached results are keyed by the image file, so re-cropping a page
     * automatically invalidates its text.
     */
    suspend fun recognizeDocument(
        documentId: String,
        engine: OcrEngine,
        force: Boolean = false,
        onProgress: (OcrProgress) -> Unit = {}
    ): String = withContext(Dispatchers.Default) {
        val pages = dao.getPages(documentId)
        if (pages.isEmpty()) return@withContext ""

        pages.forEachIndexed { index, page ->
            onProgress(
                OcrProgress(index + 1, pages.size, "Reading page ${index + 1} of ${pages.size}…")
            )
            val bitmap = imageStore.loadBitmap(
                page.displayPath,
                DocumentProcessor.MAX_OUTPUT_DIMENSION
            ) ?: return@forEachIndexed
            ensurePageOcr(page, bitmap, engine, force)
        }

        refreshDocumentText(documentId)
        dao.getDocument(documentId)?.ocrText.orEmpty()
    }

    /** One page's recognised text, for the editable text view. */
    data class PageText(
        val pageId: String,
        val position: Int,
        val text: String
    )

    suspend fun pageTexts(documentId: String): List<PageText> = withContext(Dispatchers.IO) {
        dao.getPages(documentId).map { page ->
            PageText(pageId = page.id, position = page.position, text = page.ocrText.orEmpty())
        }
    }

    /**
     * Replaces a page's recognised text with the user's correction.
     *
     * The word boxes are dropped on purpose — they describe the glyphs the recogniser saw,
     * not the words the user typed, so keeping them would put the *old* text into the PDF
     * layer. The PDF falls back to writing the edited text (see [PdfExporter]). The
     * document's aggregate text is rebuilt straight away, so library search and the
     * document screen both show the corrected wording.
     */
    suspend fun updatePageText(pageId: String, text: String) = withContext(Dispatchers.IO) {
        val page = dao.getPage(pageId) ?: return@withContext
        val cleaned = text.trim()
        dao.setPageOcr(
            id = page.id,
            // An empty string, not null: "the user deleted this text" and "this page was
            // never read" are different facts, and only the second one may be re-read.
            text = cleaned,
            words = null,
            // The prefix is what keeps the edit alive: it marks the text as the user's own,
            // so no later OCR pass — and no re-crop, stamp or footer — can replace it.
            sourcePath = PageEntity.EDITED_PREFIX + page.displayPath
        )
        refreshDocumentText(page.documentId)
        refreshMeta(page.documentId)
    }

    /** Runs OCR for one page and returns the updated row. */
    suspend fun recognizePage(
        pageId: String,
        engine: OcrEngine,
        force: Boolean = false
    ): PageEntity? = withContext(Dispatchers.Default) {
        val page = dao.getPage(pageId) ?: return@withContext null
        val bitmap = imageStore.loadBitmap(
            page.displayPath,
            DocumentProcessor.MAX_OUTPUT_DIMENSION
        ) ?: return@withContext page
        ensurePageOcr(page, bitmap, engine, force)
        refreshDocumentText(page.documentId)
        dao.getPage(pageId)
    }

    private suspend fun ensurePageOcr(
        page: PageEntity,
        bitmap: Bitmap,
        engine: OcrEngine,
        force: Boolean = false
    ): OcrWordCodec.Decoded {
        if (!force && page.hasFreshOcr) {
            OcrWordCodec.decode(page.ocrWords)?.let { return it }
            // Fresh text with no boxes means the user hand-corrected this page. Returning
            // here keeps the correction — re-recognising would silently replace it.
            if (page.isTextEdited) {
                return OcrWordCodec.Decoded(bitmap.width, bitmap.height, emptyList())
            }
        }

        val result = runCatching { engine.recognize(bitmap) }.getOrElse { OcrResult.EMPTY }
        val encoded = OcrWordCodec.encode(bitmap.width, bitmap.height, result.words)
        dao.setPageOcr(page.id, result.text, encoded, page.displayPath)
        return OcrWordCodec.Decoded(bitmap.width, bitmap.height, result.words)
    }

    /** Rebuilds the searchable document text from the individual pages. */
    private suspend fun refreshDocumentText(documentId: String) {
        val pages = dao.getPages(documentId)
        val hasAny = pages.any { !it.ocrText.isNullOrBlank() }
        if (!hasAny) {
            dao.setDocumentOcrText(documentId, null, System.currentTimeMillis())
            return
        }
        val combined = if (pages.size == 1) {
            pages.first().ocrText.orEmpty()
        } else {
            pages.mapIndexed { index, page ->
                "--- Page ${index + 1} ---\n${page.ocrText.orEmpty()}"
            }.joinToString("\n\n")
        }
        dao.setDocumentOcrText(documentId, combined, System.currentTimeMillis())
    }

    // -----------------------------------------------------------------    PDF

    /**
     * Exports a **searchable PDF**: the page image plus an invisible text layer
     * built from the OCR word boxes.
     */
    /**
     * Recognises one page now and caches the text, so a later "share searchable PDF" has
     * nothing left to do. Called in the background right after a crop is saved.
     */
    suspend fun prefetchOcr(pageId: String, engine: OcrEngine): Boolean =
        withContext(Dispatchers.Default) {
            val page = dao.getPage(pageId) ?: return@withContext false
            if (page.hasFreshOcr) return@withContext true
            val bitmap = imageStore.loadBitmap(
                page.displayPath,
                DocumentProcessor.MAX_OUTPUT_DIMENSION
            ) ?: return@withContext false
            val ok = runCatching { ensurePageOcr(page, bitmap, engine) }.isSuccess
            if (ok) refreshDocumentText(page.documentId)
            ok
        }

    suspend fun exportSearchablePdf(
        documentId: String,
        engine: OcrEngine,
        quality: ShareQuality = ShareQuality.EXCELLENT,
        onProgress: (OcrProgress) -> Unit = {}
    ): File? = withContext(Dispatchers.Default) {
        val document = dao.getDocument(documentId) ?: return@withContext null
        val pages = dao.getPages(documentId)
        if (pages.isEmpty()) return@withContext null

        val pdfPages = ArrayList<PdfPage>(pages.size)
        pages.forEachIndexed { index, page ->
            onProgress(
                OcrProgress(index + 1, pages.size, "Reading page ${index + 1} of ${pages.size}…")
            )
            // OCR always reads the full-resolution page (better text), while the picture that
            // gets embedded follows the size the user picked — that is what changes the file size.
            val ocrBitmap = imageStore.loadBitmap(
                page.displayPath,
                DocumentProcessor.MAX_OUTPUT_DIMENSION
            ) ?: return@forEachIndexed
            val decoded = ensurePageOcr(page, ocrBitmap, engine)
            val drawBitmap = if (quality.maxDimension < DocumentProcessor.MAX_OUTPUT_DIMENSION) {
                imageStore.loadBitmap(page.displayPath, quality.maxDimension) ?: ocrBitmap
            } else {
                ocrBitmap
            }
            pdfPages += PdfPage(
                bitmap = drawBitmap,
                words = decoded.words,
                sourceWidth = decoded.width,
                sourceHeight = decoded.height,
                text = dao.getPage(page.id)?.ocrText.orEmpty()
            )
        }
        if (pdfPages.isEmpty()) return@withContext null

        refreshDocumentText(documentId)
        onProgress(OcrProgress(pages.size, pages.size, "Building searchable PDF…"))
        pdfExporter.export(pdfPages, sanitize(document.name), null)
    }

    // ------------------------------------------------------- word & long image

    /**
     * Writes the document's text into a real `.docx` that Word, Google Docs or Pages can open
     * and edit.
     *
     * The text used is the stored page text, not a fresh reading, so a correction the user typed
     * goes into the Word file — the same rule the PDF text layer follows.
     */
    suspend fun exportWord(
        documentId: String,
        engine: OcrEngine,
        onProgress: (OcrProgress) -> Unit = {}
    ): File? = withContext(Dispatchers.Default) {
        val document = dao.getDocument(documentId) ?: return@withContext null
        val pages = dao.getPages(documentId)
        if (pages.isEmpty()) return@withContext null

        val sections = ArrayList<WordExporter.Section>(pages.size)
        pages.forEachIndexed { index, page ->
            onProgress(
                OcrProgress(index + 1, pages.size, "Reading page ${index + 1} of ${pages.size}…")
            )
            val bitmap = imageStore.loadBitmap(
                page.displayPath,
                DocumentProcessor.MAX_OUTPUT_DIMENSION
            )
            if (bitmap != null) ensurePageOcr(page, bitmap, engine)
            val text = dao.getPage(page.id)?.ocrText.orEmpty()
            sections.add(
                WordExporter.Section(
                    title = if (pages.size == 1) document.name else "Page ${index + 1}",
                    text = text
                )
            )
        }

        onProgress(OcrProgress(pages.size, pages.size, "Writing the Word file…"))
        refreshDocumentText(documentId)
        val target = File(imageStore.exportsDir(), sanitize(document.name) + ".docx")
        WordExporter.write(target, document.name, sections)
    }

    /**
     * Stitches every page into **one tall JPG** — the format people actually want when a
     * document is going into a chat, a form, or a note and page breaks are just in the way.
     *
     * The width is chosen so the finished image fits a sane pixel budget: a 40-page scan would
     * otherwise need a gigabyte of bitmap. Text is embedded in the JPEG metadata as usual, so the
     * long image stays searchable outside the app.
     */
    suspend fun exportLongImage(
        documentId: String,
        engine: OcrEngine,
        quality: ShareQuality = ShareQuality.GOOD,
        onProgress: (OcrProgress) -> Unit = {}
    ): ImageExport? = withContext(Dispatchers.Default) {
        val document = dao.getDocument(documentId) ?: return@withContext null
        val pages = dao.getPages(documentId)
        if (pages.isEmpty()) return@withContext null

        val bitmaps = ArrayList<Bitmap>(pages.size)
        val texts = StringBuilder()

        try {
            pages.forEachIndexed { index, page ->
                onProgress(
                    OcrProgress(index + 1, pages.size, "Reading page ${index + 1} of ${pages.size}…")
                )
                val bitmap = imageStore.loadBitmap(page.displayPath, quality.maxDimension)
                    ?: return@forEachIndexed
                bitmaps.add(bitmap)
                ensurePageOcr(page, bitmap, engine)
                val text = dao.getPage(page.id)?.ocrText.orEmpty()
                texts.append(text).append("\n")
            }
            if (bitmaps.isEmpty()) return@withContext null

            onProgress(OcrProgress(pages.size, pages.size, "Joining the pages into one image…"))

            val aspectTotal = bitmaps.sumOf { bitmap -> bitmap.height.toDouble() / bitmap.width }
            // 12 megapixels at 16 bits a pixel is ~24 MB, which every phone can allocate for one
            // image; anything larger risks an OutOfMemoryError on an older device.
            val width = kotlin.math.sqrt(MAX_LONG_IMAGE_PIXELS / aspectTotal)
                .toInt()
                .coerceIn(480, LONG_IMAGE_MAX_WIDTH)
            val height = (width * aspectTotal).toInt().coerceIn(1, LONG_IMAGE_MAX_PIXELS)

            val joined = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
            val canvas = android.graphics.Canvas(joined)
            canvas.drawColor(android.graphics.Color.WHITE)
            val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)

            var top = 0f
            bitmaps.forEach { bitmap ->
                val drawnHeight = bitmap.height.toFloat() * width / bitmap.width
                canvas.drawBitmap(
                    bitmap,
                    null,
                    android.graphics.RectF(0f, top, width.toFloat(), top + drawnHeight),
                    paint
                )
                top += drawnHeight
            }

            val folder = imageStore.createExportFolder(document.name)
            val file = imageStore.writeSearchableJpeg(
                directory = folder,
                fileName = sanitize(document.name) + "_long.jpg",
                bitmap = joined,
                ocrText = texts.toString().trim(),
                jpegQuality = quality.jpegQuality
            )
            joined.recycle()
            refreshDocumentText(documentId)
            ImageExport(images = listOf(file), textFile = null, folder = folder)
        } finally {
            bitmaps.forEach { bitmap -> runCatching { bitmap.recycle() } }
        }
    }

    // ------------------------------------------------------------ table → sheets

    /** A table pulled out of a scan, with the CSV file that was written for it. */
    data class TableExport(
        val table: TableDetector.Table,
        val csv: File,
        val documentName: String
    ) {
        val rows: Int get() = table.rows.size
        val columns: Int get() = table.columns
    }

    /**
     * Finds the table in a document and writes it out as CSV.
     *
     * Word boxes are reused rather than re-read where possible, so a document that has already
     * been recognised costs nothing here. Pages that hold no table (a cover sheet, a signature
     * page) are skipped instead of being flattened into one column, and pages that do are
     * stacked into a single sheet with a blank row between them.
     */
    suspend fun extractTable(
        documentId: String,
        engine: OcrEngine,
        onProgress: (OcrProgress) -> Unit = {}
    ): TableExport? = withContext(Dispatchers.Default) {
        val document = dao.getDocument(documentId) ?: return@withContext null
        val pages = dao.getPages(documentId)
        if (pages.isEmpty()) return@withContext null

        val found = ArrayList<TableDetector.Table>()

        pages.forEachIndexed { index, page ->
            onProgress(
                OcrProgress(index + 1, pages.size, "Looking for a table on page ${index + 1}…")
            )
            val bitmap = imageStore.loadBitmap(
                page.displayPath,
                DocumentProcessor.MAX_OUTPUT_DIMENSION
            ) ?: return@forEachIndexed
            val decoded = ensurePageOcr(page, bitmap, engine)
            val table = TableDetector.detect(decoded.words, decoded.width, decoded.height)
            if (table != null) found.add(table)
        }

        val merged = TableDetector.merge(found) ?: return@withContext null
        if (!TableDetector.looksTabular(merged)) return@withContext null

        onProgress(OcrProgress(pages.size, pages.size, "Writing the CSV…"))
        val file = File(imageStore.exportsDir(), sanitize(document.name) + ".csv")
        runCatching {
            file.writeText(merged.csv(), Charsets.UTF_8)
        }.getOrElse { return@withContext null }

        TableExport(table = merged, csv = file, documentName = document.name)
    }

    // --------------------------------------------------------- searchable JPGs

    /**
     * Writes one JPG per page with the OCR text embedded in EXIF metadata, plus a
     * `.txt` sidecar per page and one for the whole document.
     *
     * The images can be shared straight into Google Drive / Files / email and stay
     * searchable once they leave the app.
     */
    suspend fun exportSearchableImages(
        documentId: String,
        engine: OcrEngine,
        quality: ShareQuality = ShareQuality.EXCELLENT,
        onProgress: (OcrProgress) -> Unit = {}
    ): ImageExport? = withContext(Dispatchers.Default) {
        val document = dao.getDocument(documentId) ?: return@withContext null
        val pages = dao.getPages(documentId)
        if (pages.isEmpty()) return@withContext null

        val folder = imageStore.createExportFolder(document.name)
        val baseName = sanitize(document.name)
        val images = ArrayList<File>(pages.size)
        val combined = StringBuilder()

        pages.forEachIndexed { index, page ->
            onProgress(
                OcrProgress(index + 1, pages.size, "Preparing page ${index + 1} of ${pages.size}…")
            )
            val bitmap = imageStore.loadBitmap(
                page.displayPath,
                DocumentProcessor.MAX_OUTPUT_DIMENSION
            ) ?: return@forEachIndexed

            ensurePageOcr(page, bitmap, engine)
            val pageText = dao.getPage(page.id)?.ocrText.orEmpty()
            val number = (index + 1).toString().padStart(2, '0')

            images += imageStore.writeSearchableJpeg(
                directory = folder,
                fileName = "${baseName}_p$number.jpg",
                bitmap = if (quality.maxDimension < DocumentProcessor.MAX_OUTPUT_DIMENSION) {
                    Bitmap.createScaledBitmap(
                        bitmap,
                        (bitmap.width * minOf(1f, quality.maxDimension.toFloat() / maxOf(bitmap.width, bitmap.height))).toInt().coerceAtLeast(1),
                        (bitmap.height * minOf(1f, quality.maxDimension.toFloat() / maxOf(bitmap.width, bitmap.height))).toInt().coerceAtLeast(1),
                        true
                    )
                } else {
                    bitmap
                },
                ocrText = pageText,
                jpegQuality = quality.jpegQuality
            )
            if (pageText.isNotBlank()) {
                File(folder, "${baseName}_p$number.txt").writeText(pageText)
            }
            combined.append("--- Page ${index + 1} ---\n").append(pageText).append("\n\n")
        }

        val textFile = if (combined.isNotBlank()) {
            File(folder, "$baseName.txt").apply { writeText(combined.toString().trim()) }
        } else {
            null
        }

        refreshDocumentText(documentId)
        ImageExport(images = images, textFile = textFile, folder = folder)
    }

    /** One page ready to be copied into the phone's gallery. */
    data class GalleryPage(val file: File, val displayName: String)

    /**
     * Renders every page as a JPG at the chosen size, ready for the gallery.
     *
     * Files are written to a staging folder (with the OCR text in their EXIF, so gallery
     * copies stay searchable) and the caller copies the bytes into MediaStore — keeping the
     * storage code out of the repository.
     */
    suspend fun stageGalleryPages(
        documentId: String,
        quality: ShareQuality,
        engine: OcrEngine? = null,
        onProgress: (OcrProgress) -> Unit = {}
    ): List<GalleryPage> = withContext(Dispatchers.Default) {
        val document = dao.getDocument(documentId) ?: return@withContext emptyList()
        val pages = dao.getPages(documentId)
        if (pages.isEmpty()) return@withContext emptyList()

        val folder = imageStore.createExportFolder("gallery-${document.id.take(8)}")
        val baseName = sanitize(document.name)
        val staged = ArrayList<GalleryPage>(pages.size)

        pages.forEachIndexed { index, page ->
            onProgress(
                OcrProgress(index + 1, pages.size, "Preparing page ${index + 1} of ${pages.size}…")
            )
            val bitmap = imageStore.loadBitmap(page.displayPath, quality.maxDimension)
                ?: return@forEachIndexed
            val text = if (engine != null) {
                // Gallery copies keep their text in the EXIF, so they stay searchable outside
                // the app (Photos search, Spotlight, Windows Search).
                runCatching { ensurePageOcr(page, bitmap, engine) }
                dao.getPage(page.id)?.ocrText.orEmpty()
            } else {
                ""
            }
            val number = (index + 1).toString().padStart(2, '0')
            val file = imageStore.writeSearchableJpeg(
                directory = folder,
                fileName = "${baseName}_$number.jpg",
                bitmap = bitmap,
                ocrText = text,
                jpegQuality = quality.jpegQuality
            )
            staged += GalleryPage(file, "${baseName}_$number.jpg")
        }
        staged
    }

    /**
     * Flattens a saved stamp or signature onto a page.
     *
     * The page's *processed* image is replaced (the original capture is left untouched, so a
     * re-crop is still possible) and the cached OCR is cleared: the picture changed, so the old
     * word boxes no longer describe it. Text is regenerated the next time it is needed.
     */
    suspend fun applyStamp(
        pageId: String,
        stampPath: String,
        placement: StampPlacement
    ): Boolean = withContext(Dispatchers.Default) {
        val page = dao.getPage(pageId) ?: return@withContext false
        val pageBitmap = imageStore.loadBitmap(page.displayPath, 0) ?: return@withContext false
        val stampBitmap = runCatching {
            android.graphics.BitmapFactory.decodeFile(stampPath)
        }.getOrNull() ?: return@withContext false

        val flattened = StampRenderer.flatten(pageBitmap, stampBitmap, StampRenderer.clamp(placement))
        val newPath = imageStore.saveProcessed(page.documentId, page.id, flattened)

        dao.upsertPage(page.copy(processedPath = newPath).withImageChangedOcr())
        refreshDocumentText(page.documentId)
        refreshMeta(page.documentId)
        true
    }

    /**
     * Puts a saved logo into the same corner of every page of a scan.
     *
     * Each page is flattened the same way a stamp is ([StampRenderer]), so the logo scales with
     * the page and never lands half off it. Cached OCR per page is dropped, because the picture
     * changed — the text is recognised again when it is next needed.
     */
    suspend fun applyLogoToPages(
        documentId: String,
        stampPath: String,
        placement: StampPlacement,
        onlyPageId: String? = null,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Int = withContext(Dispatchers.Default) {
        val logo = runCatching {
            android.graphics.BitmapFactory.decodeFile(stampPath)
        }.getOrNull() ?: return@withContext 0

        val pages = dao.getPages(documentId)
            .let { all -> if (onlyPageId == null) all else all.filter { it.id == onlyPageId } }
        if (pages.isEmpty()) return@withContext 0

        val clamped = StampRenderer.clamp(placement)
        var changed = 0

        pages.forEachIndexed { index, page ->
            onProgress(index + 1, pages.size)
            val bitmap = imageStore.loadBitmap(page.displayPath, 0) ?: return@forEachIndexed
            val flattened = StampRenderer.flatten(bitmap, logo, clamped)
            val path = imageStore.saveProcessed(page.documentId, page.id, flattened)
            dao.upsertPage(
                page.copy(processedPath = path).withImageChangedOcr()
            )
            changed++
        }

        logo.recycle()
        if (changed > 0) {
            refreshMeta(documentId)
            refreshDocumentText(documentId)
        }
        changed
    }

    // ------------------------------------------------------------- page tools

    /**
     * Burns a footer into every page: "Page 3 of 12", a date, or both.
     *
     * Drawn with [PageAnnotator], so the footer follows the page's own pixels and shows up
     * everywhere the page does — PDF, JPG, share, Drive, print.
     */
    suspend fun addPageNumbers(
        documentId: String,
        buildText: (index: Int, total: Int) -> String,
        alignment: Int = 1,
        sizeFraction: Float = 0.022f,
        color: Int = android.graphics.Color.BLACK,
        bold: Boolean = false,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Int = withContext(Dispatchers.Default) {
        val pages = dao.getPages(documentId)
        if (pages.isEmpty()) return@withContext 0
        var changed = 0

        pages.forEachIndexed { index, page ->
            onProgress(index + 1, pages.size)
            val bitmap = imageStore.loadBitmap(page.displayPath, 2400) ?: return@forEachIndexed
            val op = PageAnnotator.render(
                bitmap,
                listOf(
                    AnnotationOp.Footer(
                        text = buildText(index, pages.size),
                        color = color,
                        sizeFraction = sizeFraction,
                        alignment = alignment,
                        bold = bold
                    )
                )
            )
            val path = imageStore.saveProcessed(page.documentId, page.id, op)
            dao.upsertPage(
                page.copy(processedPath = path).withImageChangedOcr()
            )
            changed++
        }

        if (changed > 0) {
            refreshMeta(documentId)
            refreshDocumentText(documentId)
        }
        changed
    }

    /** Puts a white page into a scan — for double-sided forms and blank separators. */
    suspend fun insertBlankPage(documentId: String, afterPageId: String?): String? =
        withContext(Dispatchers.IO) {
            val pages = dao.getPages(documentId)
            val index = pages.indexOfFirst { it.id == afterPageId }
            val insertAt = if (index >= 0) index + 1 else pages.size

            // Match the size of an existing page (A4 at 200 dpi when there is nothing to copy).
            val reference = pages.firstOrNull()
                ?.let { page -> runCatching { imageStore.loadBitmap(page.displayPath, 600) }.getOrNull() }
            val width = (reference?.width ?: 1654)
            val height = (reference?.height ?: 2339)
            reference?.recycle()
            val blank = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            blank.eraseColor(android.graphics.Color.WHITE)

            val pageId = UUID.randomUUID().toString()
            val path = imageStore.saveOriginal(documentId, pageId, blank)
            blank.recycle()

            dao.upsertPage(
                PageEntity(
                    id = pageId,
                    documentId = documentId,
                    position = insertAt,
                    originalPath = path,
                    filter = ScanFilter.ORIGINAL.id
                )
            )
            reindex(documentId)
            refreshMeta(documentId)
            pageId
        }

    /** Copies a page (image and all) right after itself. */
    suspend fun duplicatePage(pageId: String): String? = withContext(Dispatchers.IO) {
        val page = dao.getPage(pageId) ?: return@withContext null
        val pages = dao.getPages(page.documentId)
        val insertAt = pages.indexOfFirst { it.id == pageId }.let { if (it >= 0) it + 1 else pages.size }

        val bitmap = imageStore.loadBitmap(page.displayPath, 0) ?: return@withContext null
        val newId = UUID.randomUUID().toString()
        val originalPath = imageStore.saveOriginal(page.documentId, newId, bitmap)
        val processedPath = page.processedPath?.let { imageStore.saveProcessed(page.documentId, newId, bitmap) }
        bitmap.recycle()

        dao.upsertPage(
            PageEntity(
                id = newId,
                documentId = page.documentId,
                position = insertAt,
                originalPath = originalPath,
                processedPath = processedPath,
                quad = page.quad,
                filter = page.filter,
                brightness = page.brightness,
                contrast = page.contrast,
                detail = page.detail
            )
        )
        reindex(page.documentId)
        refreshMeta(page.documentId)
        newId
    }

    /**
     * Copies a subset of pages into a brand-new scan — the "extract pages 3–5" job — and
     * optionally removes them from the original.
     */
    suspend fun extractPagesToNewDocument(
        documentId: String,
        pageIds: List<String>,
        name: String? = null,
        removeFromSource: Boolean = false
    ): String? = withContext(Dispatchers.IO) {
        val pages = dao.getPages(documentId).filter { it.id in pageIds }
        if (pages.isEmpty()) return@withContext null

        val bitmaps = pages.mapNotNull { page ->
            runCatching { imageStore.loadBitmap(page.displayPath, 0) }.getOrNull()
        }
        if (bitmaps.isEmpty()) return@withContext null

        val created = createDocumentWithPages(name, bitmaps)
        if (removeFromSource) {
            pages.forEach { deletePage(it.id) }
        }
        created.documentId
    }

    /** The single-page form, used by the automatic logo: one page, one save. */
    suspend fun applyLogoToPage(
        pageId: String,
        stampPath: String,
        placement: StampPlacement
    ): Boolean {
        val page = dao.getPage(pageId) ?: return false
        return applyLogoToPages(
            documentId = page.documentId,
            stampPath = stampPath,
            placement = placement,
            onlyPageId = pageId
        ) > 0
    }

    suspend fun saveTextFile(documentId: String, text: String): File? =
        withContext(Dispatchers.IO) {
            val document = dao.getDocument(documentId) ?: return@withContext null
            val file = File(imageStore.exportsDir(), "${sanitize(document.name)}.txt")
            file.writeText(text)
            file
        }

    // ---------------------------------------------------------------- internal

    private companion object {
        /** Long edge used when a crop is rendered. Big enough to print, small enough to be quick. */
        const val CROP_SOURCE_DIM = 2600

        /** Pixel ceiling for a stitched image (≈24 MB of RGB_565) — fits any phone's heap. */
        const val MAX_LONG_IMAGE_PIXELS = 12_000_000.0
        const val LONG_IMAGE_MAX_WIDTH = 1600

        /** Android bitmaps cannot exceed 32,767 px in either direction. */
        const val LONG_IMAGE_MAX_PIXELS = 30_000
    }

    private suspend fun reindex(documentId: String) {
        dao.getPages(documentId).forEachIndexed { position, page ->
            if (page.position != position) dao.setPosition(page.id, position)
        }
    }

    private suspend fun refreshMeta(documentId: String) {
        val first = dao.getPages(documentId).firstOrNull()
        val thumbnail = first?.let { page ->
            imageStore.loadBitmap(page.displayPath, 600)?.let { bitmap ->
                imageStore.saveThumbnail(documentId, processor.thumbnail(bitmap))
            }
        }
        dao.refreshMeta(documentId, thumbnail, System.currentTimeMillis())
    }

    /** The name a new scan gets, following the style chosen in Profile → File naming. */
    private suspend fun defaultName(timestamp: Long): String {
        val sequence = runCatching { dao.countDocuments() }.getOrDefault(0)
        return namer.nameFor(timestamp, sequence)
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "scan" }.take(48)
}
