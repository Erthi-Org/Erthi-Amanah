package com.erthi.amanah

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.util.Base64
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.erthi.amanah.data.backup.DriveBackupManager
import com.erthi.amanah.data.db.entity.BeneficiaryEntity
import com.erthi.amanah.data.db.entity.DocumentEntity
import com.erthi.amanah.data.db.entity.VaultItemEntity
import com.erthi.amanah.data.db.entity.WillEntity
import com.erthi.amanah.data.di.DataStoreModule
import com.erthi.amanah.data.di.DatabaseModule
import com.erthi.amanah.data.security.AuthManager
import com.erthi.amanah.data.security.CryptoManager
import com.erthi.amanah.data.security.FieldCipher
import com.erthi.amanah.data.security.VaultCrypto
import com.erthi.amanah.data.security.renderDocumentPreview
import com.erthi.amanah.ui.viewmodel.BackupState
import com.erthi.amanah.ui.viewmodel.BackupViewModel
import com.erthi.amanah.ui.viewmodel.AudioWillViewModel
import com.erthi.amanah.ui.viewmodel.VideoWillViewModel
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.GeneralSecurityException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InstalledUpgradeTest {
    @Test
    fun preserveFixtureAcrossPackageReplacement() = runBlocking(Dispatchers.IO) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val phase = InstrumentationRegistry.getArguments().getString("upgradePhase")
        val db = DatabaseModule.provideDatabase(context)
        val crypto = CryptoManager()
        val vault = VaultCrypto(crypto, db, db.vaultItemDao())
        val preferences = DataStoreModule.provideDataStore(context)
        val auth = AuthManager(context, preferences, vault)
        val attachment = File(context.filesDir, "documents/install-upgrade.wasi_doc")
        val originalDigestFile = File(context.filesDir, "install-upgrade-document.digest")
        try {
            if (phase == "seed") {
                assertFalse(auth.isPinSet.first())
                assertFalse(originalDigestFile.exists())
                vault.unlock(auth.setPin(PIN))
                auth.setBiometricEnabled(false)
                val willBytes = crypto.encrypt(BODY.toByteArray()).toByteArray()
                val storedWill = "[enc]" + Base64.encodeToString(willBytes, Base64.NO_WRAP)
                db.willDao().insertWill(WillEntity(title = TITLE, content = storedWill))
                db.vaultItemDao().insert(VaultItemEntity(
                    serviceName = vault.encrypt(TITLE),
                    password = vault.encrypt(BODY),
                ))
                db.beneficiaryDao().insertBeneficiary(
                    FieldCipher(crypto).encrypt(BeneficiaryEntity(fullName = BENEFICIARY, relation = "synthetic"))
                )
                val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
                val bytes = try {
                    bitmap.eraseColor(Color.BLUE)
                    ByteArrayOutputStream().also {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }.toByteArray()
                } finally {
                    bitmap.recycle()
                }
                attachment.parentFile?.mkdirs()
                attachment.outputStream().use { crypto.encryptDocument(bytes.inputStream(), it) {} }
                originalDigestFile.writeBytes(sha256(bytes))
                db.documentDao().insertDocument(DocumentEntity(
                    title = TITLE, filePath = attachment.absolutePath, mimeType = "image/png",
                ))
            } else {
                assertEquals("verify", phase)
                assertTrue(auth.isOnboardingDone.first())
                assertEquals(false, preferences.data.first()[booleanPreferencesKey("biometric_enabled")])
                assertFalse(auth.verifyPin("539281"))
                assertTrue(auth.verifyPin(PIN))
                vault.unlock(auth.unlockVaultWithPin(PIN))
            }

            val will = db.willDao().getAllWills().first().single()
            assertEquals(TITLE, will.title)
            assertTrue(will.content.startsWith("[enc]"))
            val encryptedWill = Base64.decode(will.content.removePrefix("[enc]"), Base64.NO_WRAP)
            assertEquals(BODY, crypto.decrypt(CryptoManager.EncryptedData.fromByteArray(encryptedWill)).decodeToString())
            assertTrue(will.isDraft)
            val item = db.vaultItemDao().getAllItems().first().single()
            assertEquals(TITLE, vault.decrypt(item.serviceName))
            assertEquals(BODY, vault.decrypt(item.password))
            val beneficiary = db.beneficiaryDao().getAllBeneficiaries().first().single()
            assertEquals(BENEFICIARY, FieldCipher(crypto).decrypt(beneficiary).fullName)
            val document = db.documentDao().getAllDocuments().first().single()
            assertEquals(TITLE, document.title)
            val file = File(document.filePath)
            assertEquals(attachment.canonicalFile, file.canonicalFile)
            assertArrayEquals(originalDigestFile.readBytes(), sha256(decryptAttachment(file, crypto)))
            val preview = renderDocumentPreview(file, crypto)
            try {
                assertEquals(2, preview.width)
                assertEquals(2, preview.height)
                assertEquals(Color.BLUE, preview.getPixel(0, 0))
            } finally {
                preview.recycle()
            }
        } finally {
            vault.lock()
            db.close()
        }
    }

    @Test
    fun portableBackupAcrossIndependentKeystores() = runBlocking(Dispatchers.IO) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val phase = InstrumentationRegistry.getArguments().getString("portablePhase")
        val db = DatabaseModule.provideDatabase(context)
        val crypto = CryptoManager()
        val vault = VaultCrypto(crypto, db, db.vaultItemDao())
        val auth = AuthManager(context, DataStoreModule.provideDataStore(context), vault)
        val archive = File(context.filesDir, "upgrade-portable.wasi")
        val original = File(context.filesDir, "source-document.wasi_doc")
        val digest = File(context.filesDir, "install-upgrade-document.digest").readBytes()
        val backup = BackupViewModel(
            context, db, db.willDao(), db.debtDao(), db.assetDao(), db.entrustedDao(),
            db.beneficiaryDao(), db.digitalAccountDao(), db.documentDao(), db.vaultItemDao(),
            crypto, vault, DriveBackupManager(context), db.restoreJournalDao(),
        )

        suspend fun finished(): BackupState = withTimeout(30_000) {
            backup.state.first { it is BackupState.Success || it is BackupState.Error }
        }

        suspend fun verifyRecordContents() {
            val will = db.willDao().getAllWills().first().single()
            assertEquals(TITLE, will.title)
            assertTrue(will.content.startsWith("[enc]"))
            val encryptedWill = Base64.decode(will.content.removePrefix("[enc]"), Base64.NO_WRAP)
            assertEquals(BODY, crypto.decrypt(CryptoManager.EncryptedData.fromByteArray(encryptedWill)).decodeToString())
            val audio = AudioWillViewModel(context, crypto, db.willDao())
            val audioPlayback = requireNotNull(audio.decryptAudioToTemp(File(requireNotNull(will.audioPath))))
            try {
                assertArrayEquals(AUDIO.encodeToByteArray(), audioPlayback.readBytes())
            } finally {
                audioPlayback.delete()
            }
            val video = VideoWillViewModel(context, db.willDao(), crypto)
            val videoPlayback = requireNotNull(video.decryptVideoToTemp(File(requireNotNull(will.videoPath)), context.cacheDir))
            try {
                assertArrayEquals(VIDEO.encodeToByteArray(), videoPlayback.readBytes())
            } finally {
                videoPlayback.delete()
            }
            val item = db.vaultItemDao().getAllItems().first().single()
            assertEquals(TITLE, vault.decrypt(item.serviceName))
            assertEquals(BODY, vault.decrypt(item.password))
            val beneficiary = db.beneficiaryDao().getAllBeneficiaries().first().single()
            assertEquals(BENEFICIARY, FieldCipher(crypto).decrypt(beneficiary).fullName)
            val document = db.documentDao().getAllDocuments().first().single()
            assertEquals(TITLE, document.title)
            val file = File(document.filePath)
            assertArrayEquals(digest, sha256(decryptAttachment(file, crypto)))
            val preview = renderDocumentPreview(file, crypto)
            try {
                assertEquals(Color.BLUE, preview.getPixel(0, 0))
            } finally {
                preview.recycle()
            }
        }

        try {
            when (phase) {
                "export" -> {
                    assertTrue(auth.verifyPin(PIN))
                    vault.unlock(auth.unlockVaultWithPin(PIN))
                    val audioDir = File(context.filesDir, "audio_wills").apply { mkdirs() }
                    val videoDir = File(context.filesDir, "video_wills").apply { mkdirs() }
                    val audio = File(audioDir, "upgrade-fixture.wasi_audio").apply {
                        writeBytes("WASI_AUD".encodeToByteArray() + crypto.encrypt(AUDIO.encodeToByteArray()).toByteArray())
                    }
                    val video = File(videoDir, "upgrade-fixture.wasi_video").apply {
                        writeBytes("WASI_VID".encodeToByteArray() + crypto.encrypt(VIDEO.encodeToByteArray()).toByteArray())
                    }
                    val will = db.willDao().getAllWills().first().single()
                    db.willDao().updateWill(will.copy(audioPath = audio.absolutePath, videoPath = video.absolutePath))
                    verifyRecordContents()
                    val document = db.documentDao().getAllDocuments().first().single()
                    File(document.filePath).copyTo(original)
                    backup.exportPortableBackup(Uri.fromFile(archive), PASSPHRASE)
                    val result = finished()
                    assertTrue(result.toString(), result is BackupState.Success)
                    assertTrue(archive.length() > 0)
                }
                "import" -> {
                    assertFalse(auth.isPinSet.first())
                    vault.unlock(auth.setPin(PIN))
                    // Check that the actual origin ciphertext is unusable with the destination key.
                    assertThrows(GeneralSecurityException::class.java) {
                        decryptAttachment(original, crypto)
                    }
                    val canary = "Synthetic destination record"
                    db.willDao().insertWill(WillEntity(title = canary, content = canary))
                    val damaged = File(context.cacheDir, "damaged-portable.wasi")
                    val truncated = File(context.cacheDir, "truncated-portable.wasi")
                    val trailing = File(context.cacheDir, "trailing-portable.wasi")
                    val bytes = archive.readBytes()
                    damaged.writeBytes(bytes.copyOf().apply {
                        this[lastIndex] = (last().toInt() xor 1).toByte()
                    })
                    truncated.writeBytes(bytes.copyOf(bytes.size - 1))
                    trailing.writeBytes(bytes + byteArrayOf(42))
                    for ((file, passphrase) in listOf(
                        archive to "unused-wrong-passphrase", damaged to PASSPHRASE,
                        truncated to PASSPHRASE, trailing to PASSPHRASE,
                    )) {
                        backup.clearState()
                        backup.importPortableBackup(Uri.fromFile(file), passphrase)
                        assertTrue(finished() is BackupState.Error)
                        assertEquals(canary, db.willDao().getAllWills().first().single().title)
                        assertTrue(db.documentDao().getAllDocuments().first().isEmpty())
                        assertEquals(null, db.restoreJournalDao().getPendingJournal())
                    }
                    backup.clearState()
                    backup.importPortableBackup(Uri.fromFile(archive), PASSPHRASE)
                    val result = finished()
                    assertTrue(result.toString(), result is BackupState.Success)
                    assertEquals(null, db.restoreJournalDao().getPendingJournal())
                    assertArrayEquals(bytes, archive.readBytes())
                    verifyRecordContents()
                }
                "reopen" -> {
                    assertTrue(auth.verifyPin(PIN))
                    vault.unlock(auth.unlockVaultWithPin(PIN))
                    verifyRecordContents()
                }
                else -> error("Unknown portable archive phase")
            }
        } finally {
            vault.lock()
            db.close()
        }
    }

    private fun decryptAttachment(file: File, crypto: CryptoManager): ByteArray {
        val encrypted = file.readBytes()
        assertEquals("WASI_DOC", String(encrypted, 0, 8, Charsets.US_ASCII))
        return crypto.decrypt(CryptoManager.EncryptedData.fromByteArray(encrypted.copyOfRange(8, encrypted.size)))
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)

    private companion object {
        const val PIN = "672495"
        const val PASSPHRASE = "synthetic-portable-fixture-passphrase"
        const val BENEFICIARY = "Synthetic replacement beneficiary"
        const val TITLE = "Synthetic APK upgrade record"
        const val BODY = "Synthetic content that must survive APK replacement"
        const val AUDIO = "Synthetic audio payload for portable byte verification"
        const val VIDEO = "Synthetic video payload for portable byte verification"
    }
}
