package com.erthi.amanah.data.security

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import javax.crypto.Cipher
import java.security.GeneralSecurityException
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class DocumentTooLargeException : IOException()
internal class LegacyDocumentKeyException(cause: GeneralSecurityException) :
    IOException("تعذّر فتح مستند النسخة القديمة. أعد تصدير النسخة من الجهاز الأصلي.", cause)

internal object DocumentEncryption {
    const val MAX_BYTES = 50L * 1024 * 1024
    private const val IV_BYTES = 12
    private const val TAG_BYTES = 16
    const val ENVELOPE_OVERHEAD = 8 + IV_BYTES + TAG_BYTES
    private val magic = "WASI_DOC".toByteArray(Charsets.US_ASCII)

    fun hasEnvelope(input: BufferedInputStream): Boolean {
        input.mark(magic.size)
        return try {
            magic.all { input.read() == (it.toInt() and 0xff) }
        } finally {
            input.reset()
        }
    }

    /** Authenticate a device-bound envelope while discarding the decrypted bytes. */
    fun verifyEnvelope(input: InputStream, size: Long, key: SecretKey) {
        require(size in ENVELOPE_OVERHEAD.toLong()..(MAX_BYTES + ENVELOPE_OVERHEAD)) {
            "حجم المستند المشفر غير صالح"
        }
        val data = DataInputStream(input)
        require(ByteArray(magic.size).also(data::readFully).contentEquals(magic)) {
            "غلاف المستند المشفر تالف"
        }
        val iv = ByteArray(IV_BYTES).also(data::readFully)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, iv))
        val buffer = ByteArray(64 * 1024)
        try {
            var remaining = size - magic.size - IV_BYTES
            while (remaining > 0) {
                val count = minOf(remaining, buffer.size.toLong()).toInt()
                data.readFully(buffer, 0, count)
                cipher.update(buffer, 0, count)?.fill(0)
                remaining -= count
            }
            require(data.read() == -1) { "تغير حجم المستند المشفر" }
            cipher.doFinal().fill(0)
        } finally {
            buffer.fill(0)
        }
    }

    fun restorePortable(
        data: ByteArray, output: OutputStream, key: SecretKey, declaredPlaintext: Boolean,
        expectDeviceEnvelope: Boolean = false,
    ) {
        // The earliest BAK3 writer wrapped the existing device-encrypted document.
        val legacyEnvelope = !declaredPlaintext && data.size >= magic.size &&
            magic.indices.all { data[it] == magic[it] }
        require(declaredPlaintext || !expectDeviceEnvelope || legacyEnvelope) { "غلاف المستند القديم تالف" }
        if (!legacyEnvelope) {
            if (data.size > MAX_BYTES) throw DocumentTooLargeException()
            write(data.inputStream(), output, key)
            return
        }
        require(data.size >= ENVELOPE_OVERHEAD) { "غلاف المستند القديم تالف" }
        val offset = magic.size + IV_BYTES
        val plaintext = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, data, magic.size, IV_BYTES))
            cipher.doFinal(data, offset, data.size - offset)
        } catch (e: GeneralSecurityException) {
            throw LegacyDocumentKeyException(e)
        }
        try {
            write(plaintext.inputStream(), output, key)
        } finally {
            plaintext.fill(0)
        }
    }

    /** Preserves the existing magic + 12-byte IV + ciphertext + GCM tag format. */
    fun write(
        input: InputStream,
        output: OutputStream,
        key: SecretKey,
        checkActive: () -> Unit = {},
    ) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == IV_BYTES)
        output.write(magic)
        output.write(cipher.iv)
        val buffer = ByteArray(64 * 1024)
        var remaining = MAX_BYTES
        try {
            while (true) {
                checkActive()
                val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining + 1).toInt())
                if (count == -1) break
                if (count == 0) throw IOException("Document provider returned an empty read")
                if (count > remaining) throw DocumentTooLargeException()
                remaining -= count
                cipher.update(buffer, 0, count)?.let { output.write(it) }
            }
            checkActive()
            output.write(cipher.doFinal())
        } finally {
            buffer.fill(0)
        }
    }
}
