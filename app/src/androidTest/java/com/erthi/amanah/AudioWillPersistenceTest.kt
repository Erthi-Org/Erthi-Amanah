package com.erthi.amanah

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.erthi.amanah.data.db.ErthiDatabase
import com.erthi.amanah.data.db.deleteWithMedia
import com.erthi.amanah.data.db.entity.WillEntity
import com.erthi.amanah.data.security.CryptoManager
import com.erthi.amanah.ui.viewmodel.AudioWillViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile

@RunWith(AndroidJUnit4::class)
class AudioWillPersistenceTest {
    @Test
    fun audioSaveCreatesEncryptedWillAndRejectsDamagedPlayback() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ErthiDatabase::class.java).build()
        val viewModel = AudioWillViewModel(context, CryptoManager(), db.willDao())
        val capture = viewModel.newRecordingFile()
        val sample = ByteArray(1024 * 1024 + 41) { (it % 193).toByte() }
        capture.writeBytes(sample)
        var encrypted: File? = null
        var playback: File? = null
        try {
            val saved = requireNotNull(viewModel.saveAudio(capture))
            encrypted = saved.file
            assertFalse(capture.exists())
            assertEquals(saved.file.absolutePath, db.willDao().getWillById(saved.willId)?.audioPath)
            assertEquals(saved, viewModel.openSavedAudio(saved.willId))
            assertEquals("WASI_AU2", saved.file.inputStream().use { ByteArray(8).also { magic -> java.io.DataInputStream(it).readFully(magic) }.decodeToString() })

            val verifiedPlayback = requireNotNull(viewModel.decryptAudioToTemp(saved.file))
            playback = verifiedPlayback
            assertArrayEquals(sample, verifiedPlayback.readBytes())
            assertEquals(true, verifiedPlayback.delete())
            val playbackDirectory = verifiedPlayback.parentFile

            RandomAccessFile(saved.file, "rw").use { file ->
                val offset = file.length() - 1
                file.seek(offset)
                val last = file.read()
                file.seek(offset)
                file.write(last xor 1)
            }
            assertNull(viewModel.decryptAudioToTemp(saved.file))
            assertEquals(emptyList<String>(), playbackDirectory?.list()?.toList())

            val shared = WillEntity(title = "Shared synthetic audio", content = "", audioPath = saved.file.absolutePath)
            val sharedId = db.willDao().insertWill(shared)
            viewModel.discardSavedAudio(saved)
            assertNull(db.willDao().getWillById(saved.willId))
            assertTrue(saved.file.exists())
            db.willDao().deleteWithMedia(shared.copy(id = sharedId), context.filesDir)
            assertFalse(saved.file.exists())
        } finally {
            playback?.delete()
            encrypted?.delete()
            capture.delete()
            db.close()
        }
    }
}
