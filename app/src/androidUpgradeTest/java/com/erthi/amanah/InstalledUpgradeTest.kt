package com.erthi.amanah

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.erthi.amanah.data.db.entity.DocumentEntity
import com.erthi.amanah.data.db.entity.VaultItemEntity
import com.erthi.amanah.data.db.entity.WillEntity
import com.erthi.amanah.data.di.DataStoreModule
import com.erthi.amanah.data.di.DatabaseModule
import com.erthi.amanah.data.security.AuthManager
import com.erthi.amanah.data.security.CryptoManager
import com.erthi.amanah.data.security.VaultCrypto
import com.erthi.amanah.data.security.renderDocumentPreview
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
            val document = db.documentDao().getAllDocuments().first().single()
            assertEquals(TITLE, document.title)
            val file = File(document.filePath)
            assertEquals(attachment.canonicalFile, file.canonicalFile)
            val encrypted = file.readBytes()
            assertEquals("WASI_DOC", String(encrypted, 0, 8, Charsets.US_ASCII))
            val decoded = crypto.decrypt(CryptoManager.EncryptedData.fromByteArray(encrypted.copyOfRange(8, encrypted.size)))
            assertArrayEquals(originalDigestFile.readBytes(), sha256(decoded))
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

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)

    private companion object {
        const val PIN = "672495"
        const val TITLE = "Synthetic APK upgrade record"
        const val BODY = "Synthetic content that must survive APK replacement"
    }
}
