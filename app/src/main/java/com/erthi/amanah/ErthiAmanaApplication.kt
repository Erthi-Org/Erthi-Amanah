package com.erthi.amanah

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.erthi.amanah.data.db.dao.RestoreJournalDao
import com.erthi.amanah.data.worker.FieldEncryptionMigrationWorker
import com.erthi.amanah.data.worker.RestoreRecoveryWorker
import com.erthi.amanah.ui.viewmodel.AudioWillViewModel
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltAndroidApp
class ErthiAmanaApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var restoreJournalDao: RestoreJournalDao

    private val recoveryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        // Clear disposable plaintext from any previous process before starting a new recording.
        listOf(AudioWillViewModel.RECORDING_DIRECTORY, AudioWillViewModel.PLAYBACK_DIRECTORY,
            "video_tmp", "video_playback_tmp").forEach { File(cacheDir, it).deleteRecursively() }
        cacheDir.listFiles { file ->
            file.isFile && file.name.startsWith("tmp_playback_") && file.extension == "3gp"
        }?.forEach { it.delete() }
        val workManager = WorkManager.getInstance(this)
        // Recovery is requested on every process start. WorkManager supplies durable retries.
        recoveryScope.launch {
            try {
                RestoreRecoveryWorker.recover(this@ErthiAmanaApplication, restoreJournalDao)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                workManager.enqueueUniqueWork(
                    "restore_recovery",
                    ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequestBuilder<RestoreRecoveryWorker>().build(),
                )
            }
        }
        workManager.enqueueUniqueWork(
            "field_encryption_migration",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<FieldEncryptionMigrationWorker>().build(),
        )
    }
}
