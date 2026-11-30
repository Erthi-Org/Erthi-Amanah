package com.erthi.amanah.data.backup

import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import javax.crypto.spec.SecretKeySpec

/** BAK5 authenticates the exact archive body, including record IDs, counts and order. */
internal object PortableBackupSeal {
    const val MAGIC = "WASI_BAK5"
    private const val MAX_BODY_BYTES = 2L * 1024 * 1024 * 1024
    private const val SIZE_ERROR = "الأرشيف أكبر من الحد المسموح به"
    private val sealDomain = "WASI_BAK5 archive seal".toByteArray(Charsets.US_ASCII)

    fun write(output: DataOutputStream, key: SecretKeySpec, writeBody: (DataOutputStream) -> Unit) {
        output.write(MAGIC.toByteArray(Charsets.US_ASCII))
        val digest = MessageDigest.getInstance("SHA-256")
        val body = object : DigestOutputStream(output, digest) {
            private var remaining = MAX_BODY_BYTES

            override fun write(value: Int) {
                require(remaining >= 1) { SIZE_ERROR }
                super.write(value)
                remaining--
            }

            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                require(length <= remaining) { SIZE_ERROR }
                super.write(bytes, offset, length)
                remaining -= length
            }
        }
        writeBody(DataOutputStream(body))
        val (iv, tag) = BackupCrypto.encrypt(key, ByteArray(0), sealDomain + digest.digest())
        output.write(iv)
        output.write(tag)
    }

    class Reader(input: DataInputStream) {
        private val digest = MessageDigest.getInstance("SHA-256")
        private var readingBody = true
        private val stream = object : DigestInputStream(input, digest) {
            private var remaining = MAX_BODY_BYTES

            override fun read(): Int {
                if (readingBody) require(remaining >= 1) { SIZE_ERROR }
                return super.read().also { if (it >= 0) remaining-- }
            }

            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                if (!readingBody || length == 0) return super.read(bytes, offset, length)
                require(remaining >= 1) { SIZE_ERROR }
                return super.read(bytes, offset, minOf(remaining, length.toLong()).toInt())
                    .also { if (it >= 0) remaining -= it }
            }
        }
        val body = DataInputStream(stream)

        fun verify(key: SecretKeySpec) {
            readingBody = false
            stream.on(false)
            val iv = ByteArray(12).also(body::readFully)
            val tag = ByteArray(16).also(body::readFully)
            BackupCrypto.decrypt(key, iv, tag, sealDomain + digest.digest())
            require(body.read() == -1) { "Trailing archive data" }
        }
    }
}
