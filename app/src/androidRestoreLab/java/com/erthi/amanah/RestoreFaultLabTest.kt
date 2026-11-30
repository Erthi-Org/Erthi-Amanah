package com.erthi.amanah

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Environment
import android.os.Process
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.erthi.amanah.data.backup.DriveBackupManager
import com.erthi.amanah.data.backup.RestoreFiles
import com.erthi.amanah.data.db.entity.BeneficiaryEntity
import com.erthi.amanah.data.db.entity.DocumentEntity
import com.erthi.amanah.data.db.entity.VaultItemEntity
import com.erthi.amanah.data.db.entity.WillEntity
import com.erthi.amanah.data.di.DataStoreModule
import com.erthi.amanah.data.di.DatabaseModule
import com.erthi.amanah.data.security.AuthManager
import com.erthi.amanah.data.security.CryptoManager
import com.erthi.amanah.data.security.FieldCipher
import com.erthi.amanah.data.security.PinAttempt
import com.erthi.amanah.data.security.VaultCrypto
import com.erthi.amanah.ui.viewmodel.BackupState
import com.erthi.amanah.ui.viewmodel.BackupViewModel
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RestoreFaultLabTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = DatabaseModule.provideDatabase(context)
    private val crypto = CryptoManager()
    private val vault = VaultCrypto(crypto, db, db.vaultItemDao())
    private val auth = AuthManager(context, DataStoreModule.provideDataStore(context), vault)
    private val fields = FieldCipher(crypto)
    private val docs = File(context.filesDir, "documents")
    private val exports = File(context.filesDir, "exports")
    private val archive = File(exports, "fault-lab.wasi5bak")
    private val marker = File(context.filesDir, "fault-lab-checkpoint")
    private val sentinel = File(context.filesDir, "restore_staging_unrelated/keep.txt")
    private val viewModel = BackupViewModel(
        context, db, db.willDao(), db.debtDao(), db.assetDao(), db.entrustedDao(),
        db.beneficiaryDao(), db.digitalAccountDao(), db.documentDao(), db.vaultItemDao(),
        crypto, vault, DriveBackupManager(context), db.restoreJournalDao(),
    )

    @Test
    fun runLabPhase() = runBlocking(Dispatchers.IO) {
        check(BuildConfig.RESTORE_FAULT_LAB)
        val arguments = InstrumentationRegistry.getArguments()
        try {
            if (auth.isPinSet.first()) {
                assertTrue(auth.verifyPin(PIN))
                vault.unlock(auth.unlockVaultWithPin(PIN))
            } else {
                vault.unlock(auth.setPin(PIN))
            }
            when (requireNotNull(arguments.getString("labPhase"))) {
                "prepare" -> {
                    awaitRecovery()
                    if (!archive.isFile) {
                        seed("restored")
                        exports.mkdirs()
                        viewModel.exportPortableBackup(archiveUri(), PASSPHRASE)
                        val state = result()
                        assertTrue(state.toString(), state is BackupState.Success)
                        assertTrue(archive.length() > 0)
                    }
                    seed("original")
                    sentinel.parentFile!!.mkdirs()
                    sentinel.writeText("keep")
                    assertDataset("original")
                }
                "interrupt" -> {
                    val checkpoint = requireNotNull(arguments.getString("checkpoint"))
                    assertDataset("original")
                    RestoreFiles.labObserver = { phase ->
                        if (phase == checkpoint) {
                            marker.outputStream().use { output ->
                                output.write("$phase ${Process.myPid()}\n".encodeToByteArray())
                                output.fd.sync()
                            }
                            // The host must stop the Android process while it is at this boundary.
                            check(CountDownLatch(1).await(75, TimeUnit.SECONDS)) { "Host did not kill the process" }
                        }
                    }
                    viewModel.importPortableBackup(archiveUri(), PASSPHRASE)
                    error("Expected Android to kill the process, got ${result(timeoutMillis = 80_000)}")
                }
                "verify" -> {
                    val checkpoint = requireNotNull(arguments.getString("checkpoint"))
                    val (reached, oldPid) = marker.readText().trim().split(' ')
                    assertEquals(checkpoint, reached)
                    assertFalse("Must verify in a new process", oldPid.toInt() == Process.myPid())
                    awaitRecovery()
                    val committed = checkpoint == "after-room" || checkpoint == "staging-cleanup"
                    assertDataset(if (committed) "restored" else "original")
                    assertEquals("keep", sentinel.readText())
                    val published = docs.listFiles().orEmpty().filter { it.name.startsWith("rollback-") }
                    assertEquals(if (committed) 2 else 0, published.size)
                    val rows = db.documentDao().getAllDocuments().first()
                    assertTrue(published.all { file -> rows.any { File(it.filePath).canonicalFile == file.canonicalFile } })
                    assertNull(db.restoreJournalDao().getPendingJournal())
                    assertTrue(marker.delete())
                    InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                        putString("recovery", "RECOVERY_OK $checkpoint ${if (committed) "restored" else "original"}")
                    })
                }
                "provider-disconnected" -> {
                    awaitProviderSignal("provider-ready", "provider-continue")
                    assertDataset("original")
                    val uri = DocumentsContract.buildDocumentUri(
                        RestoreLabDocumentsProvider.AUTHORITY, RestoreLabDocumentsProvider.INTERRUPTED,
                    )
                    viewModel.importPortableBackup(uri, PASSPHRASE)
                    val state = result(timeoutMillis = 55_000)
                    assertTrue(state.toString(), state is BackupState.Error)
                    assertDataset("original")
                    awaitRecovery()
                    assertNull(db.restoreJournalDao().getPendingJournal())
                    InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                        putString("provider", "PROVIDER_OK provider-disconnected")
                    })
                }
                "provider-granted", "provider-revoked", "provider-retry", "provider-interrupted-write" -> {
                    val phase = arguments.getString("labPhase")
                    awaitProviderSignal("provider-ready", "provider-continue")
                    val uri = DocumentsContract.buildDocumentUri(
                        RestoreLabDocumentsProvider.AUTHORITY, RestoreLabDocumentsProvider.ARCHIVE,
                    )
                    fun access() = context.checkUriPermission(
                        uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                    assertEquals(PackageManager.PERMISSION_GRANTED, access())
                    val providerBytes = requireNotNull(context.contentResolver.openInputStream(uri)).use { it.readBytes() }
                    assertArrayEquals(archive.readBytes(), providerBytes)
                    if (phase == "provider-revoked") {
                        assertDataset("original")
                        awaitProviderSignal("provider-revoke-ready", "provider-revoked")
                        assertEquals(PackageManager.PERMISSION_DENIED, access())
                        assertThrows(SecurityException::class.java) { context.contentResolver.openInputStream(uri)?.close() }
                        viewModel.importPortableBackup(uri, PASSPHRASE)
                        assertEquals(BackupState.Error(BackupViewModel.ERROR_IMPORT_DOCUMENT), result())
                        assertDataset("original")
                        assertNull(db.restoreJournalDao().getPendingJournal())
                    } else {
                        if (phase == "provider-retry") {
                            viewModel.importPortableBackup(uri, PASSPHRASE)
                            val state = result()
                            assertTrue(state.toString(), state is BackupState.Success)
                            assertDataset("restored")
                        } else if (phase == "provider-interrupted-write") {
                            val destination = DocumentsContract.buildDocumentUri(
                                RestoreLabDocumentsProvider.AUTHORITY, RestoreLabDocumentsProvider.PARTIAL,
                            )
                            viewModel.exportPortableBackup(destination, PASSPHRASE)
                            val state = result()
                            assertTrue(state.toString(), state is BackupState.Error)
                            assertDataset("original")
                            assertFalse(context.cacheDir.listFiles().orEmpty().any { it.name.startsWith("encrypted-backup-") })
                            val repeated = requireNotNull(context.contentResolver.openInputStream(uri)).use { it.readBytes() }
                            assertArrayEquals(providerBytes, repeated)
                        }
                    }
                    InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                        putString("provider", "PROVIDER_OK $phase")
                    })
                }
                "user-cancel" -> {
                    assertDataset("original")
                    val reached = CountDownLatch(1)
                    val resume = CountDownLatch(1)
                    RestoreFiles.labObserver = { checkpoint ->
                        if (checkpoint == "between-moves") {
                            reached.countDown()
                            check(resume.await(20, TimeUnit.SECONDS))
                        }
                    }
                    try {
                        viewModel.importPortableBackup(archiveUri(), PASSPHRASE)
                        check(reached.await(20, TimeUnit.SECONDS))
                        assertTrue(viewModel.canCancelRestore.value)
                        viewModel.cancelRestore()
                    } finally {
                        resume.countDown()
                    }
                    withTimeout(20_000) { viewModel.state.first { it is BackupState.Idle } }
                    RestoreFiles.labObserver = null
                    assertDataset("original")
                    assertNull(db.restoreJournalDao().getPendingJournal())
                    awaitRecovery()
                    assertFalse(docs.listFiles().orEmpty().any { it.name.startsWith("rollback-") })
                    viewModel.importPortableBackup(archiveUri(), PASSPHRASE)
                    val retried = result()
                    assertTrue(retried.toString(), retried is BackupState.Success)
                    assertDataset("restored")
                    InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                        putString("cancellation", "CANCELLATION_OK between-moves retry=success")
                    })
                }
                "internal-storage" -> exerciseInternalStorage()
                "destination-storage" -> {
                    awaitProviderSignal("provider-ready", "provider-continue")
                    exerciseDestinationStorage()
                }
                "lockout-prime", "clock-forward", "clock-backward", "lockout-reboot" ->
                    exerciseLockout(requireNotNull(arguments.getString("labPhase")))
                else -> error("Unknown restore lab phase")
            }
        } finally {
            RestoreFiles.labObserver = null
            vault.lock()
            db.close()
        }
    }

    private suspend fun awaitProviderSignal(ready: String, signal: String) {
        check(File(context.filesDir, ready).createNewFile())
        val marker = File(context.filesDir, signal)
        withTimeout(25_000) {
            while (!marker.exists()) delay(100)
        }
    }

    private fun archiveUri() = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", archive)

    private suspend fun result(timeoutMillis: Long = 30_000): BackupState = withTimeout(timeoutMillis) {
        viewModel.state.first { it is BackupState.Success || it is BackupState.Error }
    }

    private suspend fun awaitRecovery() {
        repeat(240) {
            if (db.restoreJournalDao().getPendingJournal() == null && stagingDirectories().isEmpty()) return
            delay(125)
        }
        error("Startup recovery did not finish, journal=${db.restoreJournalDao().getPendingJournal() != null}, " +
            "staging=${stagingDirectories().size}")
    }

    private fun stagingDirectories() = context.filesDir.listFiles().orEmpty().filter {
        it.name.startsWith("restore_staging_rollback-")
    }

    private suspend fun exerciseLockout(phase: String) {
        val fixture = File(context.filesDir, "fault-lab-lockout")
        val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        assertTrue(boot >= 0)
        if (phase == "lockout-prime") {
            auth.clearLockout()
            // Seed the longest tier to leave time for process restarts and the clock changes.
            repeat(10) { auth.recordFailedAttempt() }
            fixture.writeText("${System.currentTimeMillis()} $boot ${Process.myPid()}")
        }
        val (wall, originalBoot, originalPid) = fixture.readText().split(' ').map { it.toLong() }
        val remaining = auth.remainingLockMs()
        assertTrue("The actual persisted lockout must still be active", remaining in 1L..300_000L)
        assertTrue(auth.attemptPin(PIN) is PinAttempt.Locked)
        val now = System.currentTimeMillis()
        when (phase) {
            "clock-forward" -> assertTrue(now - wall > 1_800_000L)
            "clock-backward" -> assertTrue(wall - now > 1_800_000L)
            "lockout-reboot" -> {
                assertTrue(boot.toLong() > originalBoot)
                assertTrue("First lockout evaluation after reboot restarts the timer", remaining > 295_000L)
            }
        }
        if (phase != "lockout-prime") assertFalse("Expected a new process", Process.myPid().toLong() == originalPid)
        InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
            putString("lockout", "LOCKOUT_OK $phase remaining_ms=$remaining boot=$boot")
        })
        if (phase == "lockout-reboot") {
            auth.clearLockout()
            assertTrue(fixture.delete())
        }
    }

    private suspend fun exerciseDestinationStorage() {
        val external = context.getExternalFilesDirs(null).filterNotNull().single {
            Environment.isExternalStorageRemovable(it) && !Environment.isExternalStorageEmulated(it) &&
                Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED
        }
        val filler = File(external, "destination-capacity.bin")
        val resolver = context.contentResolver
        val uri = DocumentsContract.buildDocumentUri(
            RestoreLabDocumentsProvider.AUTHORITY, RestoreLabDocumentsProvider.REMOVABLE,
        )
        val documentSize = 5 * 1024 * 1024
        val reserve = 2L * 1024 * 1024
        val beforeFill = Os.statvfs(external.absolutePath)
        val available = beforeFill.f_bavail * beforeFill.f_frsize
        check(available in (2L * documentSize)..(600L * 1024 * 1024)) {
            "Expected bounded removable capacity, got $available"
        }
        val internalDevice = Os.stat(context.filesDir.absolutePath).st_dev
        val externalDevice = Os.stat(external.absolutePath).st_dev
        assertTrue("The app and destination must use different devices", internalDevice != externalDevice)
        seed("destination", documentSize)
        // Pre-create the output before filling, so export can write a prefix.
        requireNotNull(resolver.openFileDescriptor(uri, "wt")).use { }
        fun destinationBytes(): Long = requireNotNull(
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null),
        ).use { cursor ->
            check(cursor.moveToFirst())
            cursor.getLong(cursor.getColumnIndexOrThrow(OpenableColumns.SIZE))
        }
        assertEquals(0L, destinationBytes())
        var partialSize = 0L
        try {
            FileOutputStream(filler).use { output ->
                val block = ByteArray(1024 * 1024)
                var remaining = available - reserve
                while (remaining > 0) {
                    val count = minOf(remaining, block.size.toLong()).toInt()
                    output.write(block, 0, count)
                    remaining -= count
                }
                output.fd.sync()
            }
            val internal = Os.statvfs(context.filesDir.absolutePath)
            assertTrue("App staging must still have free space", internal.f_bavail * internal.f_frsize > 16L * documentSize)
            viewModel.exportPortableBackup(uri, PASSPHRASE)
            val failed = result(timeoutMillis = 60_000)
            assertTrue(failed.toString(), failed is BackupState.Error)
            val free = Os.statvfs(external.absolutePath)
            assertEquals(0L, free.f_bavail)
            partialSize = destinationBytes()
            assertTrue("Provider must contain a partial archive", partialSize in 1 until documentSize.toLong())
            RandomAccessFile(filler, "rw").use { occupied ->
                val failure = assertThrows(ErrnoException::class.java) {
                    val block = ByteArray(free.f_frsize.toInt())
                    Os.pwrite(occupied.fd, block, 0, block.size, occupied.length() + block.size)
                    Os.fsync(occupied.fd)
                }
                assertEquals(OsConstants.ENOSPC, failure.errno)
                InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                    putString("destinationKernel", "KERNEL_ENOSPC device=$externalDevice bytes=$partialSize")
                })
            }
            assertDataset("destination", documentSize)
            assertFalse(context.cacheDir.listFiles().orEmpty().any { it.name.startsWith("encrypted-backup-") })
        } finally {
            assertTrue("Remove the test allocation", !filler.exists() || filler.delete())
        }

        viewModel.clearState()
        viewModel.importPortableBackup(uri, PASSPHRASE)
        val rejected = result(timeoutMillis = 60_000)
        assertTrue(rejected.toString(), rejected is BackupState.Error)
        assertDataset("destination", documentSize)
        assertNull(db.restoreJournalDao().getPendingJournal())

        viewModel.clearState()
        viewModel.exportPortableBackup(uri, PASSPHRASE)
        val exported = result(timeoutMillis = 60_000)
        assertTrue(exported.toString(), exported is BackupState.Success)
        seed("original")
        viewModel.clearState()
        viewModel.importPortableBackup(uri, PASSPHRASE)
        val restored = result(timeoutMillis = 60_000)
        assertTrue(restored.toString(), restored is BackupState.Success)
        assertDataset("destination", documentSize)
        assertNull(db.restoreJournalDao().getPendingJournal())
        InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
            putString("destination", "DESTINATION_OK ENOSPC internal=$internalDevice external=$externalDevice partial=$partialSize retry=success")
        })
    }

    private suspend fun exerciseInternalStorage() {
        val largeArchive = File(exports, "capacity-lab.wasi5bak")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", largeArchive)
        val filler = File(context.filesDir, "fault-lab-space.bin")
        val probe = File(context.filesDir, "fault-lab-space.probe")
        val documentSize = 5 * 1024 * 1024
        val maxAllocation = 6L * 1024 * 1024 * 1024
        val reserve = 2L * 1024 * 1024
        fun availableBytes(): Long {
            val stats = Os.statvfs(context.filesDir.absolutePath)
            return stats.f_bavail * stats.f_frsize
        }
        var beforeRestore = 0L
        try {
            seed("capacity", documentSize)
            viewModel.exportPortableBackup(uri, PASSPHRASE)
            val exported = result()
            assertTrue(exported.toString(), exported is BackupState.Success)
            seed("original")
            viewModel.clearState()

            val beforeFill = availableBytes()
            check(beforeFill in (reserve + documentSize)..maxAllocation) {
                "Expected a bounded emulator filesystem, got $beforeFill free bytes"
            }
            FileOutputStream(filler).use { output ->
                Os.posix_fallocate(output.fd, 0, beforeFill - reserve)
                output.fd.sync()
            }
            beforeRestore = availableBytes()
            assertTrue("The staging filesystem must have less space than a document", beforeRestore < documentSize)
            FileOutputStream(probe).use { output ->
                val failure = assertThrows(ErrnoException::class.java) {
                    Os.posix_fallocate(output.fd, 0, documentSize.toLong())
                }
                assertEquals(OsConstants.ENOSPC, failure.errno)
            }

            viewModel.importPortableBackup(uri, PASSPHRASE)
            val rejected = result(timeoutMillis = 60_000)
            assertTrue(rejected.toString(), rejected is BackupState.Error)
        } finally {
            filler.delete()
            probe.delete()
        }
        assertDataset("original")
        assertNull(db.restoreJournalDao().getPendingJournal())
        awaitRecovery()
        viewModel.clearState()
        viewModel.importPortableBackup(uri, PASSPHRASE)
        val retried = result(timeoutMillis = 60_000)
        assertTrue(retried.toString(), retried is BackupState.Success)
        assertDataset("capacity", documentSize)
        assertTrue(largeArchive.delete())
        InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
            putString("storage", "STORAGE_OK ENOSPC available=$beforeRestore bytes retry=success")
        })
    }

    private suspend fun seed(label: String, documentSize: Int = 0) {
        db.willDao().deleteAllWills()
        db.documentDao().deleteAll()
        db.beneficiaryDao().deleteAll()
        db.vaultItemDao().deleteAll()
        docs.mkdirs()
        // The host guarantees this package first ran on a fresh emulator for this lab.
        docs.listFiles().orEmpty().filter { it.name.startsWith("rollback-") }.forEach { check(it.delete()) }
        db.willDao().insertWill(WillEntity(title = label, content = fields.enc("$label will body")))
        db.beneficiaryDao().insertBeneficiary(fields.encrypt(BeneficiaryEntity(fullName = "$label beneficiary", relation = "synthetic", canAccessWill = true, createdAt = CREATED, updatedAt = UPDATED)))
        db.vaultItemDao().insert(VaultItemEntity(serviceName = vault.encrypt(label), password = vault.encrypt("$label fixture password"), createdAt = CREATED, updatedAt = UPDATED))
        repeat(2) { index ->
            val file = File(docs, "$label-$index.wasi_doc")
            file.outputStream().use { crypto.encryptDocument(documentBytes(label, index, documentSize).inputStream(), it) {} }
            db.documentDao().insertDocument(DocumentEntity(title = "$index", filePath = file.absolutePath, createdAt = CREATED, updatedAt = UPDATED))
        }
    }

    private suspend fun assertDataset(label: String, documentSize: Int = 0) {
        val will = db.willDao().getAllWills().first().single()
        assertEquals(label, will.title)
        assertEquals("$label will body", fields.dec(will.content))
        val beneficiary = db.beneficiaryDao().getAllBeneficiaries().first().single()
        assertEquals("$label beneficiary", fields.decrypt(beneficiary).fullName)
        assertEquals(CREATED, beneficiary.createdAt)
        assertEquals(UPDATED, beneficiary.updatedAt)
        assertTrue(beneficiary.canAccessWill)
        val item = db.vaultItemDao().getAllItems().first().single()
        assertEquals("$label fixture password", vault.decrypt(item.password))
        assertEquals(CREATED, item.createdAt)
        assertEquals(UPDATED, item.updatedAt)

        val documents = db.documentDao().getAllDocuments().first().sortedBy { it.title }
        assertEquals(listOf("0", "1"), documents.map { it.title })
        documents.forEachIndexed { index, row ->
            assertEquals(CREATED, row.createdAt)
            assertEquals(UPDATED, row.updatedAt)
            val file = File(row.filePath).canonicalFile
            assertEquals(docs.canonicalFile, file.parentFile)
            val bytes = file.readBytes()
            assertEquals("WASI_DOC", bytes.copyOfRange(0, 8).decodeToString())
            val plaintext = crypto.decrypt(CryptoManager.EncryptedData.fromByteArray(bytes.copyOfRange(8, bytes.size)))
            // Compare every byte of each attachment, including the distinct fixture marker.
            assertArrayEquals(documentBytes(label, index, documentSize), plaintext)
        }
    }

    private fun documentBytes(label: String, index: Int, size: Int): ByteArray {
        val marker = "Synthetic $label attachment $index".encodeToByteArray()
        return if (size == 0) marker else marker.copyOf(size)
    }

    private companion object {
        const val CREATED = 1_704_067_200_000L
        const val UPDATED = CREATED + 42_000L
        const val PIN = "826471"
        const val PASSPHRASE = "synthetic process death laboratory"
    }
}
