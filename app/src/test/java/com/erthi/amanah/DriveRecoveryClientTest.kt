package com.erthi.amanah

import com.erthi.amanah.data.backup.DriveApiException
import com.erthi.amanah.data.backup.DriveRecoveryClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class DriveRecoveryClientTest {
    @Test
    fun listsOlderAppDataArchivesAcrossSeveralPages() = runBlocking {
        val first = response("""{"files":[{"id":"newer","size":"3"}],"nextPageToken":"a+/="}""")
        val second = response("""{"files":[{"id":"older","size":"2","modifiedTime":"2026-01-01T00:00:00Z"}]}""")
        var calls = 0
        val client = DriveRecoveryClient { path ->
            assertTrue(path.contains("spaces=appDataFolder"))
            if (calls++ == 0) first else {
                assertTrue(path.endsWith("pageToken=a%2B%2F%3D"))
                second
            }
        }
        val list = client.listBackups()
        assertEquals(listOf("newer", "older"), list.map { it.id })
        assertTrue(list.last().modifiedTimeMs > 0L)
        assertTrue(first.disconnected && second.disconnected)
    }

    @Test
    fun downloadsOriginalBytesAndRejectsIncompleteAlteredOrOutOfScopeTransfers() = runBlocking {
        val file = File.createTempFile("drive-recovery-", ".bak")
        try {
            for ((body, accepted) in listOf("abc" to true, "ab" to false, "abd" to false, "abcd" to false)) {
                val media = response(body)
                val metadata = response(
                    """{"spaces":["appDataFolder"],"size":"3","md5Checksum":"900150983cd24fb0d6963f7d28e17f72"}""",
                )
                val client = DriveRecoveryClient { path ->
                    assertTrue(path.startsWith("/files/retained-archive?"))
                    if (path.endsWith("alt=media")) media else metadata
                }
                assertEquals(accepted, runCatching { client.download("retained-archive", file, 100L) }.isSuccess)
                if (accepted) assertArrayEquals("abc".encodeToByteArray(), file.readBytes())
                assertTrue(metadata.disconnected && media.disconnected)
            }
            val outside = DriveRecoveryClient { path ->
                check(!path.endsWith("alt=media"))
                response("""{"spaces":["drive"],"size":"3","md5Checksum":"900150983cd24fb0d6963f7d28e17f72"}""")
            }
            assertTrue(runCatching { outside.download("retained-archive", file, 100L) }
                .exceptionOrNull() is IllegalArgumentException)
        } finally {
            file.delete()
        }
    }

    @Test
    fun permissionQuotaAndInterruptionNeverProduceSuccessfulRecovery() = runBlocking {
        for (status in listOf(401, 403, 429)) {
            val failed = response("", status)
            val client = DriveRecoveryClient { failed }
            val error = runCatching { client.listBackups() }.exceptionOrNull()
            assertTrue(error is DriveApiException)
            assertTrue(error?.message.orEmpty().contains(status.toString()))
            assertTrue(failed.disconnected)
        }
        val file = File.createTempFile("drive-interrupted-", ".bak")
        try {
            val interrupted = response("abc", interrupted = true)
            val client = DriveRecoveryClient { path ->
                if (path.endsWith("alt=media")) interrupted else response(
                    """{"spaces":["appDataFolder"],"size":"3","md5Checksum":"900150983cd24fb0d6963f7d28e17f72"}""",
                )
            }
            assertTrue(runCatching { client.download("archives", file, 100L) }.exceptionOrNull() is IOException)
            assertTrue(interrupted.disconnected)
        } finally {
            file.delete()
        }
    }

    private fun response(body: String, status: Int = 200, interrupted: Boolean = false) =
        StubResponse(body, status, interrupted)

    private class StubResponse(private val body: String, private val status: Int, private val interrupted: Boolean) :
        HttpURLConnection(URL("https://example.invalid/")) {
        var disconnected = false
            private set

        override fun getResponseCode() = status
        override fun getInputStream() = if (interrupted) throw IOException("connection interrupted")
            else ByteArrayInputStream(body.encodeToByteArray())

        override fun disconnect() {
            disconnected = true
        }

        override fun connect() = Unit
        override fun usingProxy() = false
    }
}
