package com.erthi.amanah.data.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.erthi.amanah.data.backup.RestoreFiles
import com.erthi.amanah.data.db.dao.RestoreJournalDao
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

@HiltWorker
class RestoreRecoveryWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted workerParams: WorkerParameters,
    private val restoreJournalDao: RestoreJournalDao,
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            recover(applicationContext, restoreJournalDao)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (runAttemptCount < 3) {
                Result.retry()
            } else {
                // Preserve all staged copies and journal references for a later recovery.
                restoreJournalDao.getPendingJournal()?.let { journal ->
                    applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit().putLong(PREF_KEY_LOSS_AT, System.currentTimeMillis())
                        .putString(PREF_KEY_LOSS_SESSION, journal.sessionId).commit()
                }
                Result.failure()
            }
        }
    }

    companion object {
        internal suspend fun recover(context: Context, restoreJournalDao: RestoreJournalDao) {
            RestoreFiles.mutex.withLock {
                val filesDir = context.filesDir.canonicalFile
                val journal = restoreJournalDao.getPendingJournal()
                if (journal != null) {
                    val recordedStaging = File(journal.stagingDirPath)
                    val staging = recordedStaging.canonicalFile
                    if (staging.name != recordedStaging.name || staging.parentFile != filesDir ||
                        !staging.name.startsWith("restore_staging_")
                    ) {
                        throw IOException("Invalid restore staging directory")
                    }

                    val allowedDirs = setOf("documents", "audio_wills", "video_wills").map { File(filesDir, it) }.toSet()
                    val entries = RestoreFiles.entries(journal.stagedJson).map { entry ->
                        val dest = entry.destination.canonicalFile
                        if (dest.name != entry.destination.name || dest.parentFile !in allowedDirs) {
                            throw IOException("Invalid restore destination")
                        }
                        val staged = entry.staged.canonicalFile
                        if (staged.name != entry.staged.name || staged.parentFile != staging) {
                            throw IOException("Invalid staged restore path")
                        }
                        entry.copy(staged = staged, destination = dest)
                    }
                    if (entries.map { it.destination }.toSet().size != entries.size) {
                        throw IOException("Duplicate restore journal destination")
                    }
                    if (journal.sessionId.startsWith(RestoreFiles.ROLLBACK_SESSION_PREFIX)) {
                        if (staging.name != "restore_staging_${journal.sessionId}") {
                            throw IOException("Restore staging directory belongs to another session")
                        }
                        RestoreFiles.rollBackUncommitted(filesDir, journal.sessionId, entries)
                    } else {
                        entries.forEach(RestoreFiles::publish)
                    }
                    RestoreFiles.deleteStaging(staging)
                    restoreJournalDao.deleteJournal(journal.sessionId)
                }
                RestoreFiles.removeAbandonedStaging(filesDir)
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .remove(PREF_KEY_LOSS_AT).remove(PREF_KEY_LOSS_SESSION).apply()
            }
        }

        const val PREFS_NAME = "erthi_recovery_state"
        const val PREF_KEY_LOSS_AT = "data_loss_at_ms"
        const val PREF_KEY_LOSS_SESSION = "data_loss_session_id"
    }
}
