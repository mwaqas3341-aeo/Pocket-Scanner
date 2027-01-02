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
     * Comma-separated labels ("tax,March"), written only through
     * [com.pocketscan.app.data.TagCodec] so the format cannot drift.
     *
     * The explicit SQL default keeps the v4→v5 ALTER and a fresh install identical; Room
     * compares column defaults when it validates a migration.
     */
    @ColumnInfo(defaultValue = "''") val tags: String = "",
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

    /**
     * True when the text on this page was typed by the user rather than read by the
     * recogniser.
     *
     * Kept as a prefix on [ocrSourcePath] instead of a new column: it needs no schema
     * migration, it travels with the row, and — unlike the old "text but no word boxes"
     * test — it still holds when the user clears the page completely. That matters,
     * because an edit that is only a *deletion* was previously indistinguishable from
     * "never recognised" and got silently re-filled by the next OCR pass.
     */
    val isTextEdited: Boolean
        get() = ocrSourcePath?.startsWith(EDITED_PREFIX) == true ||
            // Rows written before 1.17 have no prefix; they are still the user's words.
            (ocrText != null && ocrWords == null)

    /** True when cached OCR matches the current image. */
    val hasFreshOcr: Boolean
        get() = ocrText != null &&
            (ocrSourcePath == displayPath || ocrSourcePath?.startsWith(EDITED_PREFIX) == true)

    /**
     * The page after its image has been rewritten (crop, stamp, logo, footer, re-save).
     *
     * A hand-typed correction is *the user's wording*, not a guess at what the pixels say,
     * so it is carried over: only the "edited" mark is re-pointed at the new file so the
     * page still counts as fresh and OCR cannot quietly overwrite it. Everything else keeps
     * the old behaviour — drop the cache and let the next OCR pass re-read the new pixels.
     */
    fun withImageChangedOcr(): PageEntity =
        if (isTextEdited) {
            copy(ocrWords = null, ocrSourcePath = EDITED_PREFIX + displayPath)
        } else {
            copy(ocrText = null, ocrWords = null, ocrSourcePath = null)
        }

    companion object {
        /** Marks [ocrSourcePath] as "hand-edited"; the rest of the value is just the path. */
        const val EDITED_PREFIX = "edited:"
    }
}

/**
 * A page hit returned by full-text search, joined with its document name so the
 * library can show "found this word on page 3 of Invoice".
 */
data class PageMatch(
    @Embedded val page: PageEntity,
    val documentName: String
)
