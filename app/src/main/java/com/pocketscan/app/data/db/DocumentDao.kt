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
        WHERE :query = ''
           OR name LIKE '%' || :query || '%'
           OR (ocrText IS NOT NULL AND ocrText LIKE '%' || :query || '%')
        ORDER BY updatedAt DESC
        """
    )
    fun observeDocuments(query: String): Flow<List<DocumentEntity>>

    /** Page-level hits — every JPG is individually searchable. */
    @Query(
        """
        SELECT pages.*, documents.name AS documentName
        FROM pages
        INNER JOIN documents ON documents.id = pages.documentId
        WHERE :query != ''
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
        ORDER BY documents.updatedAt DESC, pages.position ASC
        LIMIT :limit
        """
    )
    fun observeRecentPages(limit: Int): Flow<List<PageMatch>>

    @Query("SELECT COUNT(*) FROM documents")
    suspend fun countDocuments(): Int

    @Query("SELECT COUNT(*) FROM pages")
    suspend fun countPages(): Int

    /** Every document — used by the Drive backup to compare against what is already uploaded. */
    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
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
}
