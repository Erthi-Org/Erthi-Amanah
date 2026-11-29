package com.erthi.amanah

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.erthi.amanah.data.db.ErthiDatabase
import com.erthi.amanah.data.db.entity.VaultItemEntity
import com.erthi.amanah.data.security.AuthManager
import com.erthi.amanah.data.security.CryptoManager
import com.erthi.amanah.data.security.PinAttempt
import com.erthi.amanah.data.security.VaultCrypto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ChangePinTest {
    @Test
    fun changingPinRequiresCurrentPinAndPreservesEncryptedVault() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ErthiDatabase::class.java).build()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val preferenceFile = File(context.cacheDir, "pin-change-${UUID.randomUUID()}.preferences_pb")
        val preferences = PreferenceDataStoreFactory.create(scope = scope) { preferenceFile }
        val crypto = CryptoManager()
        val vault = VaultCrypto(crypto, db, db.vaultItemDao())
        val auth = AuthManager(context, preferences, vault)
        val oldPin = "638294"
        val newPin = "975316"
        val secret = "synthetic vault value"
        try {
            vault.unlock(auth.setPin(oldPin))
            db.vaultItemDao().insert(VaultItemEntity(serviceName = vault.encrypt("Fixture"), password = vault.encrypt(secret)))
            val originalCiphertext = db.vaultItemDao().getAllItems().first().single().password
            val attempts = coroutineScope {
                List(8) { async { auth.attemptPin("246813") } }.awaitAll()
            }
            assertEquals(5, attempts.count { it is PinAttempt.Rejected })
            assertEquals(3, attempts.count { it is PinAttempt.Locked })
            assertTrue(auth.attemptPinChange(oldPin, newPin) is PinAttempt.Locked)
            auth.clearLockout()
            assertFalse(auth.changePin("246813", newPin))
            assertTrue(auth.verifyPin(oldPin))
            assertFalse(auth.verifyPin(newPin))

            assertTrue(auth.changePin(oldPin, newPin))
            vault.lock()
            val reopenedVault = VaultCrypto(crypto, db, db.vaultItemDao())
            val reopenedAuth = AuthManager(context, preferences, reopenedVault)
            assertFalse(reopenedAuth.verifyPin(oldPin))
            assertTrue(reopenedAuth.verifyPin(newPin))
            reopenedVault.unlock(reopenedAuth.unlockVaultWithPin(newPin))
            val persisted = db.vaultItemDao().getAllItems().first().single()
            assertEquals(originalCiphertext, persisted.password)
            assertEquals(secret, reopenedVault.decrypt(persisted.password))
            reopenedVault.lock()
        } finally {
            vault.lock()
            scope.cancel()
            db.close()
            preferenceFile.delete()
        }
    }
}
