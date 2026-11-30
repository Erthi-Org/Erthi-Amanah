package com.erthi.amanah

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.erthi.amanah.data.db.ErthiDatabase
import com.erthi.amanah.data.db.entity.BeneficiaryEntity
import com.erthi.amanah.data.security.CryptoManager
import com.erthi.amanah.data.security.FieldCipher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BeneficiaryPersistenceTest {
    @Test
    fun updatesContactAndPreferenceIndependentlyAndKeepsOtherBeneficiariesIntact() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ErthiDatabase::class.java).build()
        try {
            val dao = db.beneficiaryDao()
            val cipher = FieldCipher(CryptoManager())
            val first = cipher.encrypt(BeneficiaryEntity(fullName = "Synthetic one", relation = "fixture", notes = "Fixture note"))
            val second = cipher.encrypt(BeneficiaryEntity(fullName = "Synthetic two", relation = "fixture"))
            val firstId = dao.insertBeneficiary(first)
            val secondId = dao.insertBeneficiary(second)
            dao.updateWillPreference(firstId, true)

            assertEquals(1, dao.updateContact(firstId, cipher.enc("Revised one"), "fixture", cipher.enc(""), cipher.enc(""), false))
            val stored = dao.getAllBeneficiaries().first().associateBy { it.id }
            val revised = stored.getValue(firstId)
            assertTrue(revised.canAccessWill)
            assertEquals("Revised one", cipher.decrypt(revised).fullName)
            assertEquals(first.notes, revised.notes)
            assertEquals(second.copy(id = secondId), stored.getValue(secondId))

            dao.updateWillPreference(firstId, false)
            val afterRevoke = dao.getAllBeneficiaries().first().associateBy { it.id }
            assertFalse(afterRevoke.getValue(firstId).canAccessWill)
            assertEquals(revised.copy(canAccessWill = false), afterRevoke.getValue(firstId))
            assertEquals(second.copy(id = secondId), afterRevoke.getValue(secondId))
        } finally {
            db.close()
        }
    }
}
