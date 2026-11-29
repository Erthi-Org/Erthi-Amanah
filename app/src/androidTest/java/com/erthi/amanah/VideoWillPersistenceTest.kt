package com.erthi.amanah

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.erthi.amanah.data.db.ErthiDatabase
import com.erthi.amanah.data.security.CryptoManager
import com.erthi.amanah.ui.viewmodel.VideoWillState
import com.erthi.amanah.ui.viewmodel.VideoWillViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class VideoWillPersistenceTest {
    @Test
    fun failedSaveKeepsRowsAndRetryPersistsReadableVideo() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ErthiDatabase::class.java).build()
        val viewModel = VideoWillViewModel(context, db.willDao(), CryptoManager())
        val recording = viewModel.createTempRecordingFile()
        val sample = ByteArray(4 * 1024 * 1024 + 17) { (it % 197).toByte() }
        var encrypted: File? = null
        try {
            viewModel.encryptAndSave("Synthetic video", recording)
            assertTrue(terminalState(viewModel) is VideoWillState.Error)
            assertTrue(db.willDao().getAllWills().first().isEmpty())

            recording.writeBytes(sample)
            viewModel.resetState()
            viewModel.encryptAndSave("Synthetic video", recording)
            val saved = terminalState(viewModel) as VideoWillState.Ready
            val attachment = File(saved.encryptedPath).also { encrypted = it }
            assertEquals(saved.encryptedPath, db.willDao().getAllWills().first().single().videoPath)
            assertFalse(recording.exists())
            val playback = requireNotNull(viewModel.decryptVideoToTemp(attachment, context.cacheDir))
            val playbackDirectory = playback.parentFile
            try {
                assertArrayEquals(sample, playback.readBytes())
            } finally {
                playback.delete()
            }

            attachment.appendBytes(byteArrayOf(42))
            assertNull(viewModel.decryptVideoToTemp(attachment, context.cacheDir))
            assertTrue(playbackDirectory?.listFiles()?.isEmpty() == true)
        } finally {
            encrypted?.delete()
            recording.delete()
            db.close()
        }
    }

    private suspend fun terminalState(viewModel: VideoWillViewModel) = withTimeout(30_000) {
        viewModel.state.first { it is VideoWillState.Ready || it is VideoWillState.Error }
    }
}
