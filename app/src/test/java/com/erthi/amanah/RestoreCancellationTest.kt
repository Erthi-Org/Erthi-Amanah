package com.erthi.amanah

import com.erthi.amanah.data.backup.RestoreCancellation
import com.erthi.amanah.data.backup.RestoreCancelled
import java.io.DataInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RestoreCancellationTest {
    @Test
    fun requestBeforeCommitStopsReadsAndPreventsCommit() {
        val restore = RestoreCancellation()
        val input = restore.reading(DataInputStream(byteArrayOf(1, 2).inputStream()))
        assertEquals(1, input.read())
        restore.request()
        assertThrows(RestoreCancelled::class.java) { input.read() }
        assertThrows(RestoreCancelled::class.java) { restore.beginCommit() }
    }

    @Test
    fun requestAfterCommitStartsDoesNotCancelAPublishedRestore() {
        val restore = RestoreCancellation()
        restore.beginCommit()
        restore.request()
        restore.check()
    }
}
