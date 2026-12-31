package com.pocketscan.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val pageCount: Int = 0,
    /** Absolute path to a small preview jpg used in the library list. */
    val thumbnailPath: String? = null,
    /** Concatenated OCR text of every page — powers library search. */
    val ocrText: String? = null,
    /** Which folder it sits in, null = unfiled. */
    val folderId: String? = null,
    /**
     * When it was moved to the trash. Null means it is a live document.
     *
     * Deleting is a two-step affair on purpose: the row and its files survive until the trash
     * is emptied (or the row is deleted for good), so a mistaken tap is recoverable.
     */
    val deletedAt: Long? = null
)

/**
 * A folder on the phone. Mirrored into Google Drive as a real Drive folder, which is why the
 * Drive id is kept: it is created once, then reused.
 */
@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
    val sortOrder: Int = 0,
    /** Id of the matching folder in Google Drive, once it exists there. */
    val driveFolderId: String? = null
)

@Entity(
    tableName = "pages",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("documentId")]
)
data class PageEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val position: Int,
    /** Path of the untouched capture. */
    val originalPath: String,
    /** Path of the cropped/filtered version, null until the user edits the page. */
    val processedPath: String? = null,
    /** Encoded NormQuad, null means "full frame". */
    val quad: String? = null,
    val filter: String = "original",
    /** Recognised text of this single page — this is what makes each JPG searchable. */
    val ocrText: String? = null,
    /** Encoded [com.pocketscan.app.ocr.OcrWordCodec] word boxes for the PDF text layer. */
    val ocrWords: String? = null,
    /** Which image file the OCR was run against; used to invalidate the cache. */
    val ocrSourcePath: String? = null,
    /**
     * Manual equaliser, applied after the filter. -100..100, 0 = untouched.
     *
     * The explicit SQL default matters: the v2→v3 migration adds these columns with
     * `DEFAULT 0`, and Room compares column defaults when it validates a migration.
     * Declaring the same default here keeps a fresh install and an upgraded install
     * byte-identical, so the upgrade doesn't trip schema validation (and doesn't fall
     * back to a destructive migration).
     */
    @ColumnInfo(defaultValue = "0") val brightness: Int = 0,
    @ColumnInfo(defaultValue = "0") val contrast: Int = 0,
    @ColumnInfo(defaultValue = "0") val detail: Int = 0
) {
    /** What should be shown / exported for this page. */
    val displayPath: String get() = processedPath ?: originalPath

    /** True when cached OCR matches the current image. */
    val hasFreshOcr: Boolean
        get() = ocrText != null && ocrSourcePath == displayPath

    /**
     * True when the text was corrected by hand. Such a page keeps its text but has no word
     * boxes any more, which is exactly how it is told apart from a freshly recognised page
     * (recognition always writes boxes, even for an empty result).
     */
    val isTextEdited: Boolean
        get() = ocrText != null && ocrWords == null
}

/**
 * A page hit returned by full-text search, joined with its document name so the
 * library can show "found this word on page 3 of Invoice".
 */
data class PageMatch(
    @Embedded val page: PageEntity,
    val documentName: String
)
