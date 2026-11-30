package com.erthi.amanah

import com.erthi.amanah.data.backup.PortableBackupSeal
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import javax.crypto.AEADBadTagException
import javax.crypto.spec.SecretKeySpec

class PortableBackupSealTest {
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
    private val body = byteArrayOf(1, 2, 3, 4)

    @Test
    fun verifiesExactArchiveBody() {
        val reader = open(write(body))
        assertArrayEquals(body, ByteArray(body.size).also(reader.body::readFully))
        reader.verify(key)
    }

    @Test
    fun rejectsReorderedRecordsEvenWhenLengthIsUnchanged() {
        val archive = write(body)
        val offset = PortableBackupSeal.MAGIC.length
        archive[offset] = body[1]
        archive[offset + 1] = body[0]
        val reader = open(archive)
        reader.body.readFully(ByteArray(body.size))
        assertThrows(AEADBadTagException::class.java) { reader.verify(key) }
    }

    @Test
    fun rejectsTruncatedSealAndTrailingBytes() {
        val archive = write(body)
        val truncated = open(archive.copyOf(archive.size - 1))
        truncated.body.readFully(ByteArray(body.size))
        assertThrows(EOFException::class.java) { truncated.verify(key) }

        val trailing = open(archive + byteArrayOf(0))
        trailing.body.readFully(ByteArray(body.size))
        assertThrows(IllegalArgumentException::class.java) { trailing.verify(key) }
    }

    private fun write(body: ByteArray): ByteArray {
        val bytes = ByteArrayOutputStream()
        PortableBackupSeal.write(DataOutputStream(bytes), key) { it.write(body) }
        return bytes.toByteArray()
    }

    private fun open(archive: ByteArray): PortableBackupSeal.Reader {
        val input = DataInputStream(archive.inputStream())
        val magic = ByteArray(PortableBackupSeal.MAGIC.length).also(input::readFully)
        assertEquals(PortableBackupSeal.MAGIC, String(magic, Charsets.US_ASCII))
        return PortableBackupSeal.Reader(input)
    }
}
