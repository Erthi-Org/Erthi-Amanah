package com.erthi.amanah.data.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Tracks an interrupted restore. Rollback-prefixed sessions precede the Room commit. */
@Entity(tableName = "restore_journal")
data class RestoreJournalEntity(
    @PrimaryKey val sessionId: String,
    /** JSON array of attachment paths and integrity metadata for recovery. */
    val stagedJson: String,
    val stagingDirPath: String,
    val createdAt: Long = System.currentTimeMillis(),
)
