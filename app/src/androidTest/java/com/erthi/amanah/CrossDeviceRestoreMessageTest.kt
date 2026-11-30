package com.erthi.amanah

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.erthi.amanah.data.backup.BackupCrypto
import com.erthi.amanah.data.backup.DriveBackupManager
import com.erthi.amanah.data.db.ErthiDatabase
import com.erthi.amanah.data.db.entity.DocumentEntity
import com.erthi.amanah.data.db.entity.WillEntity
import com.erthi.amanah.data.security.CryptoManager
import com.erthi.amanah.data.security.FieldCipher
import com.erthi.amanah.data.security.VaultCrypto
import com.erthi.amanah.ui.viewmodel.BackupState
import com.erthi.amanah.ui.viewmodel.BackupViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.spec.SecretKeySpec

/**
 * Instrumented test for P0-3: when a device-bound (BAK4) backup is opened on a
 * different device (or any AES-GCM authentication failure), the user must see a
 * clear Arabic message rather than a raw Java exception string, and the existing
 * data in Room must be untouched.
 *
 * "Data unchanged" structural invariant: [BackupViewModel.importBackup] calls
 * [CryptoManager.decrypt] on the archive metadata before it ever touches Room.
 * If decrypt throws, [restoreAllStagedWithJournal] is never called, so no table
 * is cleared and no journal is written.  This test confirms both the user-facing
 * message AND the invariant by asserting the synthetic will survives the failed restore.
 */
@RunWith(AndroidJUnit4::class)
class CrossDeviceRestoreMessageTest {

    private lateinit var context: Context
    private lateinit var db: ErthiDatabase
    private lateinit var viewModel: BackupViewModel
    private lateinit var crypto: CryptoManager
    private lateinit var tempArchive: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, ErthiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        crypto = CryptoManager()
        val drive = DriveBackupManager(context)
        viewModel = BackupViewModel(
            context = context,
            db = db,
            willDao = db.willDao(),
            debtDao = db.debtDao(),
            assetDao = db.assetDao(),
            entrustedDao = db.entrustedDao(),
            beneficiaryDao = db.beneficiaryDao(),
            digitalAccountDao = db.digitalAccountDao(),
            documentDao = db.documentDao(),
            vaultItemDao = db.vaultItemDao(),
            crypto = crypto,
            vaultCrypto = VaultCrypto(crypto, db, db.vaultItemDao()),
            driveManager = drive,
            restoreJournalDao = db.restoreJournalDao(),
        )
    }

    @After
    fun tearDown() {
        db.close()
        if (::tempArchive.isInitialized) tempArchive.delete()
    }

    @Test
    fun crossDeviceRestore_emitsClearArabicMessage_andDbDataIsUnchanged() {
        // Seed a synthetic will so we can confirm it survives the failed restore.
        val syntheticTitle = "وصية اختبار P0-3"
        runBlocking {
            db.willDao().insertWill(
                WillEntity(title = syntheticTitle, content = "[enc]AAAAAAAAAAAAAAAA")
            )
        }

        // Craft a BAK4 archive with valid magic but garbage AES-GCM ciphertext.
        // CryptoManager.decrypt will throw AEADBadTagException, which previously
        // leaked `localizedMessage` ("Tag mismatch!" or similar) to the UI.
        tempArchive = buildFakeBak4Archive()
        val fakeUri = Uri.fromFile(tempArchive)

        // Observe state from a background coroutine to avoid blocking the main looper.
        val scope = CoroutineScope(Dispatchers.IO)

        viewModel.importBackup(fakeUri)

        val errorState: BackupState.Error = runBlocking {
            withTimeout(10_000) {
                viewModel.state.first { it is BackupState.Error || it is BackupState.Success }
            } as? BackupState.Error ?: error("Expected Error state, got Success")
        }

        // Message must be the fixed user-friendly constant, not a raw Java exception string.
        assertEquals(
            "Error message must match the fixed Arabic constant",
            BackupViewModel.ERROR_CROSS_DEVICE_RESTORE,
            errorState.message,
        )
        assertFalse(
            "Error message must not contain raw exception class name",
            errorState.message.contains("AEADBadTagException", ignoreCase = true),
        )
        assertFalse(
            "Error message must not contain raw localizedMessage patterns",
            errorState.message.contains("Tag mismatch", ignoreCase = true),
        )

        // Data-unchanged invariant: the synthetic will must still be in Room.
        val wills = runBlocking { db.willDao().getAllWills().first() }
        assertEquals("Room must contain exactly the seeded will", 1, wills.size)
        assertEquals("Will title must be unchanged", syntheticTitle, wills[0].title)

        // No restore journal must have been written (decrypt failed before commit).
        assertNull(
            "No journal must exist after a pre-commit failure",
            runBlocking { db.restoreJournalDao().getPendingJournal() }
        )

        scope.cancel()
    }

    @Test
    fun documentProviderExportAndMissingSourceLeaveOriginalRowsIntact() {
        val title = "Synthetic provider fixture"
        val passphrase = "synthetic-provider-passphrase"
        runBlocking { db.willDao().insertWill(WillEntity(title = title, content = title)) }
        tempArchive = newProviderArchive("provider-backup-")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tempArchive)
        assertEquals("content", uri.scheme)

        viewModel.exportPortableBackup(uri, passphrase)
        val exported = runBlocking {
            withTimeout(30_000) { viewModel.state.first { it is BackupState.Success || it is BackupState.Error } }
        }
        assertTrue(exported.toString(), exported is BackupState.Success)
        assertTrue(tempArchive.length() > 0)
        assertTrue(tempArchive.delete())

        viewModel.clearState()
        viewModel.importPortableBackup(uri, passphrase)
        val restore = runBlocking {
            withTimeout(10_000) { viewModel.state.first { it is BackupState.Success || it is BackupState.Error } }
        }
        assertEquals(BackupState.Error(BackupViewModel.ERROR_IMPORT_DOCUMENT), restore)
        assertEquals(title, runBlocking { db.willDao().getAllWills().first().single().title })
        assertNull(runBlocking { db.restoreJournalDao().getPendingJournal() })
    }

    @Test
    fun legacyBak3AttachmentMustAuthenticateBeforeReplacingData() = runBlocking {
        val canary = "Synthetic original will"
        db.willDao().insertWill(WillEntity(title = canary, content = canary))
        tempArchive = newProviderArchive("legacy-bak3-")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tempArchive)
        val passphrase = "synthetic-legacy-archive-passphrase"
        val content = "Synthetic legacy document".encodeToByteArray()
        val header = "WASI_DOC".encodeToByteArray()
        val validDocument = header + crypto.encrypt(content).toByteArray()
        val unavailableKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val (foreignIv, foreignCiphertext) =
            BackupCrypto.encrypt(SecretKeySpec(unavailableKey.encoded, "AES"), content)
        val foreignDocument = header + foreignIv + foreignCiphertext
        val damagedDocument = validDocument.copyOf().apply {
            this[lastIndex] = (last().toInt() xor 1).toByte()
        }

        val truncatedDocument = validDocument.copyOf(validDocument.size - 1)
        for (bytes in listOf(foreignDocument, damagedDocument, truncatedDocument)) {
            writeLegacyBak3(passphrase, bytes)
            viewModel.clearState()
            viewModel.importPortableBackup(uri, passphrase)
            val result = withTimeout(30_000) {
                viewModel.state.first { it is BackupState.Success || it is BackupState.Error }
            }
            assertTrue(result.toString(), result is BackupState.Error)
            assertTrue((result as BackupState.Error).message.contains("الجهاز الأصلي"))
            assertEquals(canary, db.willDao().getAllWills().first().single().title)
            assertTrue(db.documentDao().getAllDocuments().first().isEmpty())
            assertNull(db.restoreJournalDao().getPendingJournal())
        }

        writeLegacyBak3(passphrase, validDocument)
        viewModel.clearState()
        viewModel.importPortableBackup(uri, passphrase)
        val result = withTimeout(30_000) {
            viewModel.state.first { it is BackupState.Success || it is BackupState.Error }
        }
        assertTrue(result.toString(), result is BackupState.Success)
        assertTrue(db.willDao().getAllWills().first().isEmpty())
        val document: DocumentEntity = db.documentDao().getAllDocuments().first().single()
        val restored = File(document.filePath)
        try {
            val envelope = restored.readBytes()
            assertArrayEquals(header, envelope.copyOfRange(0, header.size))
            assertArrayEquals(
                content,
                crypto.decrypt(CryptoManager.EncryptedData.fromByteArray(envelope.copyOfRange(header.size, envelope.size))),
            )
        } finally {
            restored.delete()
        }
    }

    @Test
    fun deviceArchiveAuthenticatesStagedAttachmentsBeforeReplacingCurrentRows() = runBlocking {
        tempArchive = newProviderArchive("device-archive-")
        val source = File(context.cacheDir, "fixture-device.wasi_doc")
        val audio = File(context.cacheDir, "fixture-device.wasi_audio")
        val video = File(context.cacheDir, "fixture-device.wasi_video")
        val bytes = "Synthetic device document".encodeToByteArray()
        val audioBytes = "Synthetic audio media".encodeToByteArray()
        val videoBytes = "Synthetic video media".encodeToByteArray()
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tempArchive)
        try {
            source.outputStream().use { crypto.encryptDocument(bytes.inputStream(), it) {} }
            val audioEnvelope = "WASI_AUD".encodeToByteArray() + crypto.encrypt(audioBytes).toByteArray()
            audio.writeBytes(audioEnvelope)
            val encryptedVideo = crypto.encrypt(videoBytes)
            DataOutputStream(video.outputStream()).use {
                it.write("WASI_VD2".encodeToByteArray())
                it.writeInt(1)
                it.write(encryptedVideo.iv)
                it.writeInt(encryptedVideo.ciphertext.size)
                it.write(encryptedVideo.ciphertext)
            }
            val videoEnvelope = video.readBytes()
            db.willDao().insertWill(
                WillEntity(
                    title = "Archived", content = "Archived body",
                    audioPath = audio.absolutePath, videoPath = video.absolutePath,
                ),
            )
            db.documentDao().insertDocument(DocumentEntity(title = "Fixture", filePath = source.absolutePath))
            viewModel.exportBackup(uri)
            assertTrue(terminalState() is BackupState.Success)
            val valid = tempArchive.readBytes()

            db.willDao().deleteAllWills()
            db.willDao().insertWill(WillEntity(title = "Current", content = "Current body"))
            for (envelope in listOf(audioEnvelope, videoEnvelope, source.readBytes())) {
                val offset = (0..(valid.size - envelope.size)).first { position ->
                    envelope.indices.all { valid[position + it] == envelope[it] }
                }
                tempArchive.writeBytes(valid.copyOf().apply {
                    val tagByte = offset + envelope.lastIndex
                    this[tagByte] = (this[tagByte].toInt() xor 1).toByte()
                })
                viewModel.clearState()
                viewModel.importBackup(uri)
                assertTrue(terminalState() is BackupState.Error)
                assertEquals("Current", db.willDao().getAllWills().first().single().title)
                assertEquals(source.absolutePath, db.documentDao().getAllDocuments().first().single().filePath)
                assertNull(db.restoreJournalDao().getPendingJournal())
            }

            tempArchive.writeBytes(valid)
            viewModel.clearState()
            viewModel.importBackup(uri)
            val restored = terminalState()
            assertTrue(restored.toString(), restored is BackupState.Success)
            val will = db.willDao().getAllWills().first().single()
            assertEquals("Archived", will.title)
            val restoredAudio = File(requireNotNull(will.audioPath))
            val restoredVideo = File(requireNotNull(will.videoPath))
            val target = File(db.documentDao().getAllDocuments().first().single().filePath)
            try {
                assertArrayEquals(bytes, decodeDocument(target))
                assertArrayEquals(audioEnvelope, restoredAudio.readBytes())
                assertArrayEquals(videoEnvelope, restoredVideo.readBytes())
            } finally {
                target.delete()
                restoredAudio.delete()
                restoredVideo.delete()
            }
        } finally {
            source.delete()
            audio.delete()
            video.delete()
        }
    }

    @Test
    fun historicalJsonArchivesPreservePlainDocumentsAndRejectInvalidReferences() = runBlocking {
        tempArchive = newProviderArchive("legacy-json-")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tempArchive)
        val bytes = "Historical plaintext document fixture".encodeToByteArray()
        val passphrase = "synthetic historical format fixture"
        val fields = FieldCipher(crypto)
        val originalBeneficiary = "Historical synthetic beneficiary"

        for (portable in listOf(false, true)) {
            val invalid = listOf(
                "../outside.txt" to bytes,
                "missing.txt" to null,
                "broken.wasi_doc" to bytes,
            )
            for ((name, data) in invalid) {
                writeLegacyJson(name, data, passphrase, portable)
                db.willDao().deleteAllWills()
                db.willDao().insertWill(WillEntity(title = "Current", content = "Current body"))
                viewModel.clearState()
                if (portable) viewModel.importPortableBackup(uri, passphrase) else viewModel.importBackup(uri)
                assertTrue(terminalState() is BackupState.Error)
                assertEquals("Current", db.willDao().getAllWills().first().single().title)
                assertNull(db.restoreJournalDao().getPendingJournal())
            }

            if (portable) {
                val foreignKey = SecretKeySpec(
                    KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().encoded, "AES",
                )
                val (iv, ciphertext) = BackupCrypto.encrypt(foreignKey, originalBeneficiary.encodeToByteArray())
                val missingDeviceField = "[enc]" + android.util.Base64.encodeToString(
                    iv + ciphertext, android.util.Base64.NO_WRAP,
                )
                val currentDocument = File.createTempFile("legacy-current-", ".wasi_doc", context.cacheDir)
                try {
                    val originalBytes = "Current synthetic document".encodeToByteArray()
                    currentDocument.outputStream().use { crypto.encryptDocument(originalBytes.inputStream(), it) {} }
                    db.documentDao().deleteAll()
                    db.documentDao().insertDocument(
                        DocumentEntity(title = "Current document", filePath = currentDocument.absolutePath),
                    )
                    writeLegacyJson("old-document.txt", bytes, passphrase, true, missingDeviceField)
                    viewModel.clearState()
                    viewModel.importPortableBackup(uri, passphrase)
                    assertTrue(terminalState() is BackupState.Error)
                    assertEquals("Current", db.willDao().getAllWills().first().single().title)
                    assertEquals(originalBeneficiary, fields.dec(db.beneficiaryDao().getAllBeneficiaries().first().single().fullName))
                    assertEquals(currentDocument.absolutePath, db.documentDao().getAllDocuments().first().single().filePath)
                    assertArrayEquals(originalBytes, decodeDocument(currentDocument))
                    assertNull(db.restoreJournalDao().getPendingJournal())
                } finally {
                    currentDocument.delete()
                }
            }

            writeLegacyJson("old-document.txt", bytes, passphrase, portable, fields.enc(originalBeneficiary))
            viewModel.clearState()
            if (portable) viewModel.importPortableBackup(uri, passphrase) else viewModel.importBackup(uri)
            val state = terminalState()
            assertTrue(state.toString(), state is BackupState.Success)
            val target = File(db.documentDao().getAllDocuments().first().single().filePath)
            try {
                assertArrayEquals(bytes, decodeDocument(target))
                assertEquals(originalBeneficiary, fields.dec(db.beneficiaryDao().getAllBeneficiaries().first().single().fullName))
            } finally {
                target.delete()
            }
        }
    }

    @Test
    fun historicalPathOnlyFixtureRequiresAndAuthenticatesRetainedDocument() = runBlocking {
        tempArchive = newProviderArchive("legacy-path-")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tempArchive)
        val oldDirectory = File(context.filesDir, "documents").apply { mkdirs() }
        val oldDocument = File.createTempFile("historical-retained-", ".wasi_doc", oldDirectory)
        val bytes = "Synthetic retained historical document".encodeToByteArray()
        val passphrase = "synthetic historical path-only fixture"
        var restored: File? = null
        try {
            db.willDao().insertWill(WillEntity(title = "Current will", content = "Current body"))
            val originalRow = DocumentEntity(title = "Current doc", filePath = oldDocument.absolutePath)
            db.documentDao().insertDocument(originalRow)
            // Path-only fields came from the v2 writer at d172d0e, before embedded files.
            writeLegacyJson(null, null, passphrase, portable = false, legacyPath = oldDocument.absolutePath)
            oldDocument.writeText("Broken retained envelope")
            viewModel.importBackup(uri)
            assertTrue(terminalState() is BackupState.Error)
            assertEquals("Current will", db.willDao().getAllWills().first().single().title)
            assertEquals(originalRow.filePath, db.documentDao().getAllDocuments().first().single().filePath)
            assertNull(db.restoreJournalDao().getPendingJournal())

            oldDocument.outputStream().use { crypto.encryptDocument(bytes.inputStream(), it) {} }
            viewModel.clearState()
            viewModel.importBackup(uri)
            val success = terminalState()
            assertTrue(success.toString(), success is BackupState.Success)
            val published = File(db.documentDao().getAllDocuments().first().single().filePath)
            restored = published
            assertNotEquals(oldDocument.canonicalFile, published.canonicalFile)
            assertArrayEquals(bytes, decodeDocument(published))
            assertArrayEquals(bytes, decodeDocument(oldDocument))
        } finally {
            restored?.delete()
            oldDocument.delete()
        }
    }

    @Test
    fun legacyPortableArchiveRejectsUnsupportedVersionAndTrailingData() = runBlocking {
        tempArchive = newProviderArchive("legacy-framing-")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tempArchive)
        val passphrase = "synthetic historical envelope fixture"
        db.willDao().insertWill(WillEntity(title = "Keep current will", content = "Current body"))
        for ((version, append) in listOf(99 to false, 2 to true)) {
            writeLegacyJson("fixture.txt", "synthetic".encodeToByteArray(), passphrase, portable = true, version = version)
            if (append) tempArchive.appendBytes(byteArrayOf(42))
            viewModel.clearState()
            viewModel.importPortableBackup(uri, passphrase)
            assertTrue(terminalState() is BackupState.Error)
            assertEquals("Keep current will", db.willDao().getAllWills().first().single().title)
            assertTrue(db.documentDao().getAllDocuments().first().isEmpty())
            assertNull(db.restoreJournalDao().getPendingJournal())
        }
    }

    private suspend fun terminalState() = withTimeout(30_000) {
        viewModel.state.first { it is BackupState.Success || it is BackupState.Error }
    }

    private fun decodeDocument(file: File): ByteArray {
        val data = file.readBytes()
        assertEquals("WASI_DOC", data.copyOfRange(0, 8).decodeToString())
        return crypto.decrypt(CryptoManager.EncryptedData.fromByteArray(data.copyOfRange(8, data.size)))
    }

    // Version 2 JSON fields and binary envelopes from the ed4a745 archive writers.
    private fun writeLegacyJson(
        name: String?, bytes: ByteArray?, passphrase: String, portable: Boolean, beneficiary: String? = null,
        legacyPath: String? = null, version: Int = 2,
    ) {
        val root = JSONObject().apply {
            put("version", version)
            for (array in listOf("wills", "debts", "assets", "entrusted", "beneficiaries", "digitalAccounts", "vaultItems")) {
                put(array, JSONArray())
            }
            beneficiary?.let { put("beneficiaries", JSONArray().put(JSONObject().put("fullName", it))) }
            put("documents", JSONArray().put(JSONObject().apply {
                put("title", "Historical synthetic document")
                name?.let { put("fileName", it) }
                legacyPath?.let { put("filePath", it) }
                bytes?.let { put("fileData", android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP)) }
            }))
        }.toString().encodeToByteArray()
        DataOutputStream(tempArchive.outputStream().buffered()).use { output ->
            if (portable) {
                val salt = ByteArray(32).also { SecureRandom().nextBytes(it) }
                val (iv, ciphertext) = BackupCrypto.encrypt(BackupCrypto.pbkdf2Key(passphrase, salt), root)
                output.write("WASI_BAK2".encodeToByteArray())
                output.write(salt)
                output.write(iv)
                output.write(ciphertext)
            } else {
                val encrypted = crypto.encrypt(root)
                output.write("WASI_BAK".encodeToByteArray())
                output.writeInt(encrypted.iv.size)
                output.write(encrypted.iv)
                output.write(encrypted.ciphertext)
            }
        }
    }

    // Matches the legacy writer at 2ff3f1d, which wrapped existing device-encrypted document bytes.
    private fun writeLegacyBak3(passphrase: String, document: ByteArray) {
        val salt = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val key = BackupCrypto.pbkdf2Key(passphrase, salt)
        val metadata = JSONObject().apply {
            put("version", 3)
            for (keyName in listOf("wills", "debts", "assets", "entrusted", "beneficiaries", "digitalAccounts", "vaultItems")) {
                put(keyName, JSONArray())
            }
            put("documents", JSONArray().put(JSONObject().apply {
                put("title", "Synthetic legacy document")
                put("fileName", "legacy.wasi_doc")
                put("fileId", "doc_0")
            }))
        }
        val (metaIv, metaCiphertext) = BackupCrypto.encrypt(key, metadata.toString().encodeToByteArray())
        val (documentIv, documentCiphertext) = BackupCrypto.encrypt(key, document)
        val id = "doc_0".encodeToByteArray()
        DataOutputStream(tempArchive.outputStream().buffered()).use { out ->
            out.write("WASI_BAK3".encodeToByteArray())
            out.write(salt)
            out.write(metaIv)
            out.writeInt(metaCiphertext.size)
            out.write(metaCiphertext)
            out.writeInt(1)
            out.writeShort(id.size)
            out.write(id)
            out.writeInt(1)
            out.write(documentIv)
            out.writeInt(documentCiphertext.size)
            out.write(documentCiphertext)
        }
    }

    private fun newProviderArchive(prefix: String): File {
        val exports = File(context.filesDir, "exports").apply { mkdirs() }
        return File.createTempFile(prefix, ".wasi", exports)
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    /**
     * Returns a File containing a minimal BAK4 archive:
     *   "WASI_BAK4" (9 bytes) + IV (12 zero bytes) + ctLen (32 as Int) + ciphertext (32 zero bytes)
     *
     * The 32-byte zero ciphertext will fail AES-GCM authentication tag verification,
     * triggering the cross-device error path in BackupViewModel.
     */
    private fun buildFakeBak4Archive(): File {
        val bos = ByteArrayOutputStream()
        DataOutputStream(bos).use { out ->
            out.write("WASI_BAK4".toByteArray(Charsets.UTF_8))
            out.write(ByteArray(12))  // fake IV
            out.writeInt(32)           // ciphertext length
            out.write(ByteArray(32))  // garbage ciphertext — GCM tag will not match
        }
        val file = File(context.cacheDir, "fake_bak4_cross_device_test.bin")
        file.writeBytes(bos.toByteArray())
        return file
    }
}
