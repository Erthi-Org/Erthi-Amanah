package com.erthi.amanah.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import com.erthi.amanah.R
import com.erthi.amanah.data.db.dao.WillDao
import com.erthi.amanah.data.db.deleteWithMedia
import com.erthi.amanah.data.db.entity.WillEntity
import com.erthi.amanah.data.security.CryptoManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class AudioWillViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val crypto: CryptoManager,
    private val willDao: WillDao,
) : ViewModel() {

    internal data class SavedAudio(val willId: Long, val file: File)

    internal fun newRecordingFile(): File {
        val directory = File(context.cacheDir, RECORDING_DIRECTORY).apply { mkdirs() }
        return File(directory, "recording-${UUID.randomUUID()}.3gp")
    }

    internal suspend fun saveAudio(source: File): SavedAudio? = withContext(Dispatchers.IO) {
        val size = source.length()
        if (size !in 1..MAX_RECORDING_BYTES) return@withContext null
        val directory = File(context.filesDir, "audio_wills").canonicalFile.apply { mkdirs() }
        var destination: File? = null
        var committed = false
        try {
            val file = File.createTempFile("audio-", ".wasi_audio", directory).also { destination = it }
            val chunks = ((size + CHUNK_BYTES - 1) / CHUNK_BYTES).toInt()
            DataInputStream(source.inputStream().buffered()).use { input ->
                file.outputStream().use { raw ->
                    val output = DataOutputStream(raw.buffered())
                    output.write("WASI_AU2".toByteArray(Charsets.US_ASCII))
                    output.writeInt(chunks)
                    var remaining = size
                    repeat(chunks) {
                        currentCoroutineContext().ensureActive()
                        val plain = ByteArray(minOf(remaining, CHUNK_BYTES.toLong()).toInt())
                        try {
                            input.readFully(plain)
                            remaining -= plain.size
                            val encrypted = crypto.encrypt(plain)
                            output.write(encrypted.iv)
                            output.writeInt(encrypted.ciphertext.size)
                            output.write(encrypted.ciphertext)
                        } finally {
                            plain.fill(0)
                        }
                    }
                    check(input.read() == -1) { "Recording size changed" }
                    output.flush()
                    raw.fd.sync()
                }
            }
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                val id = willDao.insertWill(
                    WillEntity(
                        title = context.getString(R.string.will_audio),
                        content = "",
                        audioPath = file.absolutePath,
                        isDraft = true,
                    )
                )
                committed = true
                source.delete()
                SavedAudio(id, file)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            if (!committed) destination?.delete()
        }
    }

    internal suspend fun openSavedAudio(id: Long): SavedAudio? = withContext(Dispatchers.IO) {
        val path = willDao.getWillById(id)?.audioPath ?: return@withContext null
        val directory = File(context.filesDir, "audio_wills").canonicalFile
        val file = File(path).canonicalFile
        if (file.parentFile != directory || !file.isFile || file.extension != "wasi_audio") return@withContext null
        SavedAudio(id, file)
    }

    internal suspend fun discardSavedAudio(audio: SavedAudio): Unit = withContext(Dispatchers.IO) {
        val will = willDao.getWillById(audio.willId) ?: return@withContext
        val stored = will.audioPath?.let(::File)?.canonicalFile ?: return@withContext
        if (stored != audio.file.canonicalFile) return@withContext
        willDao.deleteWithMedia(will, context.filesDir)
    }

    // MediaPlayer needs a local plaintext file. The caller deletes it after playback.
    internal suspend fun decryptAudioToTemp(encFile: File): File? {
        var temp: File? = null
        var complete = false
        try {
            val decoded = withContext(Dispatchers.IO) {
                val directory = File(context.cacheDir, PLAYBACK_DIRECTORY).apply { mkdirs() }
                require(encFile.length() in 36..MAX_PLAYBACK_BYTES)
                val result = File.createTempFile("playback-", ".3gp", directory).also { temp = it }
                DataInputStream(encFile.inputStream().buffered()).use { input ->
                    val magic = ByteArray(8).also(input::readFully)
                    result.outputStream().buffered().use { output ->
                        when (String(magic, Charsets.US_ASCII)) {
                            "WASI_AUD" -> {
                                val iv = ByteArray(12).also(input::readFully)
                                val ciphertext = input.readBytes()
                                val plain = crypto.decrypt(CryptoManager.EncryptedData(iv, ciphertext))
                                try {
                                    output.write(plain)
                                } finally {
                                    plain.fill(0)
                                }
                            }
                            "WASI_AU2" -> {
                                val chunks = input.readInt()
                                require(chunks in 1..MAX_CHUNK_COUNT)
                                repeat(chunks) {
                                    currentCoroutineContext().ensureActive()
                                    val iv = ByteArray(12).also(input::readFully)
                                    val size = input.readInt()
                                    require(size in 16..MAX_PLAYBACK_CHUNK_BYTES)
                                    val ciphertext = ByteArray(size).also(input::readFully)
                                    val plain = crypto.decrypt(CryptoManager.EncryptedData(iv, ciphertext))
                                    try {
                                        output.write(plain)
                                    } finally {
                                        plain.fill(0)
                                    }
                                }
                                require(input.read() == -1)
                            }
                            else -> error("Unsupported audio archive")
                        }
                    }
                }
                result
            }
            complete = true
            return decoded
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        } finally {
            if (!complete) temp?.delete()
        }
    }

    internal companion object {
        const val RECORDING_DIRECTORY = "audio_recording_tmp"
        const val PLAYBACK_DIRECTORY = "audio_playback_tmp"
        const val MAX_RECORDING_BYTES = 32L * 1024 * 1024
        private const val CHUNK_BYTES = 1024 * 1024
        private const val MAX_PLAYBACK_BYTES = 100L * 1024 * 1024
        private const val MAX_CHUNK_COUNT = 10_000
        private const val MAX_PLAYBACK_CHUNK_BYTES = 10 * 1024 * 1024
    }
}
