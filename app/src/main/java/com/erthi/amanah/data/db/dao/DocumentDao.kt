package com.erthi.amanah.data.db.dao

import androidx.room.*
import com.erthi.amanah.data.db.entity.DocumentEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY createdAt DESC")
    fun getAllDocuments(): Flow<List<DocumentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(document: DocumentEntity): Long

    @Update
    suspend fun updateDocument(document: DocumentEntity)

    @Query("""
        UPDATE documents SET filePath = :replacement, mimeType = :mimeType, updatedAt = :updatedAt
        WHERE id = :id AND filePath = :previous AND updatedAt = :previousUpdatedAt
    """)
    suspend fun replaceAttachment(
        id: Long, previous: String, previousUpdatedAt: Long, replacement: String, mimeType: String, updatedAt: Long,
    ): Int

    @Query("SELECT DISTINCT filePath FROM documents WHERE filePath != ''")
    suspend fun getAttachmentPaths(): List<String>

    @Query("DELETE FROM documents WHERE id = :id AND filePath = :filePath AND updatedAt = :updatedAt")
    suspend fun deleteDocumentVersion(id: Long, filePath: String, updatedAt: Long): Int

    @Delete
    suspend fun deleteDocument(document: DocumentEntity)

    @Query("DELETE FROM documents")
    suspend fun deleteAll()
}
