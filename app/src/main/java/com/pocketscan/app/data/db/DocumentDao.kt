package com.pocketscan.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {

    @Query(
        """
        SELECT * FROM documents
        WHERE deletedAt IS NULL
          AND (folderId = :folderId OR :folderId IS NULL)
          AND (:query = ''
               OR name LIKE '%' || :query || '%'
               OR (ocrText IS NOT NULL AND ocrText LIKE '%' || :query || '%')
               OR (tags != '' AND tags LIKE '%' || :query || '%'))
          AND (:tag IS NULL OR :tag = ''
               OR instr(',' || lower(tags) || ',', ',' || lower(:tag) || ',') > 0)
        ORDER BY updatedAt DESC
        """
    )
    fun observeDocuments(query: String, folderId: String?, tag: String?): Flow<List<DocumentEntity>>

    /**
     * The stored label column of every live scan.
     *
     * Splitting happens in Kotlin ([com.pocketscan.app.data.TagCodec.merge]) rather than in SQL:
     * SQLite cannot split a string without a recursive CTE, and the list is small enough that the
     * cost of doing it once per emission is irrelevant next to saving a second table.
     */
    @Query("SELECT tags FROM documents WHERE deletedAt IS NULL AND tags != ''")
    fun observeTagRows(): Flow<List<String>>

    /**
     * Replaces the labels on one scan. `updatedAt` is deliberately untouched: filing a scan is
     * not editing it, and the library is sorted by `updatedAt DESC`, so tagging must not shuffle
     * the list the user is looking at.
     */
    @Query("UPDATE documents SET tags = :tags WHERE id = :id")
    suspend fun setTags(id: String, tags: String)

    /** Page-level hits — every JPG is individually searchable. */
    @Query(
        """
        SELECT pages.*, documents.name AS documentName
        FROM pages
        INNER JOIN documents ON documents.id = pages.documentId
        WHERE :query != ''
          AND documents.deletedAt IS NULL
          AND pages.ocrText IS NOT NULL
          AND pages.ocrText LIKE '%' || :query || '%'
        ORDER BY documents.updatedAt DESC, pages.position ASC
        LIMIT 60
        """
    )
    fun observePageMatches(query: String): Flow<List<PageMatch>>

    @Query("SELECT * FROM documents WHERE id = :id")
    fun observeDocument(id: String): Flow<DocumentEntity?>

    /**
     * Every page of every document, newest document first — the grid behind the Tools tab,
     * where the user picks the page a stamp / signature / annotation lands on.
     */
    @Query(
        """
        SELECT pages.*, documents.name AS documentName
        FROM pages
        INNER JOIN documents ON documents.id = pages.documentId
        WHERE documents.deletedAt IS NULL
        ORDER BY documents.updatedAt DESC, pages.position ASC
        LIMIT :limit
        """
    )
    fun observeRecentPages(limit: Int): Flow<List<PageMatch>>

    @Query("SELECT COUNT(*) FROM documents WHERE deletedAt IS NULL")
    suspend fun countDocuments(): Int

    @Query("SELECT COUNT(*) FROM pages")
    suspend fun countPages(): Int

    /** Every document — used by the Drive backup to compare against what is already uploaded. */
    @Query("SELECT * FROM documents WHERE deletedAt IS NULL ORDER BY updatedAt DESC")
    suspend fun getAllDocuments(): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun getDocument(id: String): DocumentEntity?

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY position ASC")
    fun observePages(documentId: String): Flow<List<PageEntity>>

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY position ASC")
    suspend fun getPages(documentId: String): List<PageEntity>

    @Query("SELECT * FROM pages WHERE id = :id")
    suspend fun getPage(id: String): PageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocument(document: DocumentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPage(page: PageEntity)

    @Update
    suspend fun updatePage(page: PageEntity)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun deleteDocument(id: String)

    @Query("DELETE FROM pages WHERE id = :id")
    suspend fun deletePage(id: String)

    @Query("UPDATE documents SET name = :name, updatedAt = :now WHERE id = :id")
    suspend fun rename(id: String, name: String, now: Long)

    @Query("UPDATE documents SET ocrText = :text, updatedAt = :now WHERE id = :id")
    suspend fun setDocumentOcrText(id: String, text: String?, now: Long)

    @Query(
        """
        UPDATE pages
        SET ocrText = :text, ocrWords = :words, ocrSourcePath = :sourcePath
        WHERE id = :id
        """
    )
    suspend fun setPageOcr(id: String, text: String?, words: String?, sourcePath: String?)

    @Query("UPDATE pages SET position = :position WHERE id = :id")
    suspend fun setPosition(id: String, position: Int)

    @Query(
        """
        UPDATE documents
        SET pageCount = (SELECT COUNT(*) FROM pages WHERE documentId = :id),
            thumbnailPath = :thumbnail,
            updatedAt = :now
        WHERE id = :id
        """
    )
    suspend fun refreshMeta(id: String, thumbnail: String?, now: Long)

    // ------------------------------------------------------------------ trash

    @Query("SELECT * FROM documents WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrash(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    suspend fun getTrash(): List<DocumentEntity>

    @Query("UPDATE documents SET deletedAt = :now WHERE id = :id")
    suspend fun trash(id: String, now: Long)

    @Query("UPDATE documents SET deletedAt = NULL WHERE id = :id")
    suspend fun restore(id: String)

    @Query("DELETE FROM documents WHERE deletedAt IS NOT NULL")
    suspend fun purgeTrash()

    @Query("SELECT COUNT(*) FROM documents WHERE deletedAt IS NOT NULL")
    fun observeTrashCount(): Flow<Int>

    // ------------------------------------------------------------------ folders

    @Query("SELECT * FROM folders ORDER BY sortOrder ASC, createdAt ASC")
    fun observeFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun getFolders(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE id = :id")
    suspend fun getFolder(id: String): FolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: FolderEntity)

    @Query("UPDATE folders SET driveFolderId = :driveFolderId WHERE id = :id")
    suspend fun setFolderDriveId(id: String, driveFolderId: String?)

    @Query("UPDATE folders SET name = :name WHERE id = :id")
    suspend fun renameFolder(id: String, name: String)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteFolder(id: String)

    @Query("UPDATE documents SET folderId = :folderId WHERE id = :id")
    suspend fun setDocumentFolder(id: String, folderId: String?)

    @Query("UPDATE documents SET folderId = NULL WHERE folderId = :folderId")
    suspend fun clearFolder(folderId: String)

    @Query("SELECT COUNT(*) FROM documents WHERE folderId = :folderId AND deletedAt IS NULL")
    suspend fun countInFolder(folderId: String): Int
}
