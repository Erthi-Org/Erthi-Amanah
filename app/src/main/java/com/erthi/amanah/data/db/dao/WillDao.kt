package com.erthi.amanah.data.db.dao

import androidx.room.*
import com.erthi.amanah.data.db.entity.WillEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WillDao {
    @Query("SELECT * FROM wills ORDER BY updatedAt DESC")
    fun getAllWills(): Flow<List<WillEntity>>

    @Query("SELECT * FROM wills WHERE id = :id")
    suspend fun getWillById(id: Long): WillEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWill(will: WillEntity): Long

    @Update
    suspend fun updateWill(will: WillEntity)

    @Query("""
        UPDATE wills SET title = :title, content = :content, isDraft = :isDraft,
            legalDisclaimer = :legalDisclaimer, updatedAt = :updatedAt
        WHERE id = :id AND updatedAt = :expectedUpdatedAt
    """)
    suspend fun updateWillText(
        id: Long,
        expectedUpdatedAt: Long,
        title: String,
        content: String,
        isDraft: Boolean,
        legalDisclaimer: Boolean,
        updatedAt: Long,
    ): Int

    @Delete
    suspend fun deleteWill(will: WillEntity)

    @Query("""
        DELETE FROM wills
        WHERE id = :id AND updatedAt = :updatedAt AND audioPath IS :audioPath AND videoPath IS :videoPath
    """)
    suspend fun deleteVersion(id: Long, updatedAt: Long, audioPath: String?, videoPath: String?): Int

    @Query("SELECT audioPath FROM wills WHERE audioPath IS NOT NULL UNION SELECT videoPath FROM wills WHERE videoPath IS NOT NULL")
    suspend fun getMediaPaths(): List<String>

    @Query("DELETE FROM wills")
    suspend fun deleteAllWills()
}
