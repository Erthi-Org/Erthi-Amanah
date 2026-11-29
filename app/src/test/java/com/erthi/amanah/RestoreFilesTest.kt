package com.erthi.amanah

import com.erthi.amanah.data.backup.RestoreFiles
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class RestoreFilesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun abandonedSweepLeavesActiveSessionsAndUnrelatedFilesAlone() {
        val root = folder.root
        val active = RestoreFiles.createStaging(root, "rollback-00000000-0000-0000-0000-000000000001")
        val abandoned = RestoreFiles.createStaging(root, "rollback-00000000-0000-0000-0000-000000000002")
        RestoreFiles.releaseStaging(abandoned)
        val sentinel = File(root, "restore_staging_unrelated").apply { mkdir() }
        val keep = File(sentinel, "keep.txt").apply { writeText("keep") }
        File(abandoned, "abandoned.txt").writeText("abandoned")
        java.nio.file.Files.createSymbolicLink(File(abandoned, "link").toPath(), sentinel.toPath())
        try {
            RestoreFiles.removeAbandonedStaging(root)
            assertTrue(active.isDirectory)
            assertFalse(abandoned.exists())
            assertEquals("keep", keep.readText())
        } finally {
            RestoreFiles.releaseStaging(active)
        }
    }

    @Test
    fun rejectsCorruptIntegrityMetadataBeforePublication() {
        val journal = """[{"staged":"attachment.tmp","final":"attachment.wasi_doc","expectedSize":4,"sha256":"corrupt"}]"""
        assertThrows(IllegalArgumentException::class.java) { RestoreFiles.entries(journal) }
    }

    @Test
    fun replacesSameSizeWrongDestinationAndCanReplayAfterRename() {
        val staged = folder.newFile().apply { writeText("good") }
        val destination = folder.newFile().apply { writeText("evil") }
        val entry = RestoreFiles.Entry(staged, destination, 4, RestoreFiles.sha256(staged))
        val persisted = RestoreFiles.entries(JSONArray().put(entry.toJson()).toString()).single()

        RestoreFiles.publish(persisted)
        assertEquals("good", destination.readText())
        assertTrue(staged.isFile)
        assertTrue(staged.delete())
        RestoreFiles.publish(persisted)
        destination.writeText("evil")
        assertThrows(IOException::class.java) { RestoreFiles.publish(persisted) }
        assertEquals("evil", destination.readText())
    }

    @Test
    fun corruptedStagingDoesNotOverwriteExistingFile() {
        val staged = folder.newFile().apply { writeText("good") }
        val destination = folder.newFile().apply { writeText("safe") }
        val entry = RestoreFiles.Entry(staged, destination, 4, RestoreFiles.sha256(staged))
        staged.writeText("evil")
        assertThrows(IOException::class.java) { RestoreFiles.publish(entry) }
        assertEquals("safe", destination.readText())
        assertTrue(staged.exists())
    }

    @Test
    fun legacyJournalRequiresStagingToVerifyAnExistingDestination() {
        val staged = folder.newFile().apply { writeText("good") }
        val destination = folder.newFile()
        val entry = RestoreFiles.Entry(staged, destination, 0, null)
        RestoreFiles.publish(entry)
        assertEquals("good", destination.readText())
        assertTrue(staged.delete())
        assertThrows(IOException::class.java) { RestoreFiles.publish(entry) }
    }

    @Test
    fun interruptedPublicationRollsBackOnlyTheNewFilesAndCanReplay() {
        val root = folder.root.canonicalFile
        val documents = folder.newFolder("documents")
        val original = File(documents, "original.wasi_doc").apply { writeText("original") }
        val session = "rollback-00000000-0000-0000-0000-000000000001"
        val entries = List(2) { index ->
            val staged = folder.newFile().apply { writeText("incoming $index") }
            val destination = RestoreFiles.rollbackDestination(original, session, index)
            RestoreFiles.Entry(staged, destination, staged.length(), RestoreFiles.sha256(staged))
        }

        RestoreFiles.moveNewAttachment(entries.first())
        assertEquals("incoming 0", entries.first().destination.readText())
        repeat(2) { RestoreFiles.rollBackUncommitted(root, session, entries) }

        assertEquals("original", original.readText())
        assertFalse(entries.first().destination.exists())
        assertTrue(entries.last().staged.isFile)
    }

    @Test
    fun rollbackValidatesEveryDestinationBeforeDeletingAny() {
        val root = folder.root.canonicalFile
        val documents = folder.newFolder("documents")
        val session = "rollback-00000000-0000-0000-0000-000000000001"
        val valid = RestoreFiles.rollbackDestination(File(documents, "one.wasi_doc"), session, 0)
            .apply { writeText("incoming") }
        val unrelated = File(documents, "two.wasi_doc").apply { writeText("unrelated") }
        val staged = folder.newFile()
        val entries = listOf(valid, unrelated).map { destination ->
            RestoreFiles.Entry(staged, destination, destination.length(), RestoreFiles.sha256(destination))
        }

        assertThrows(IllegalArgumentException::class.java) {
            RestoreFiles.rollBackUncommitted(root, session, entries)
        }
        assertEquals("incoming", valid.readText())
        assertEquals("unrelated", unrelated.readText())
    }
}
