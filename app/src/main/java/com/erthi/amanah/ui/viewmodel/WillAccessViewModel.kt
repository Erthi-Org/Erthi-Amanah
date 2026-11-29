package com.erthi.amanah.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.erthi.amanah.data.db.ErthiDatabase
import com.erthi.amanah.data.db.dao.BeneficiaryDao
import com.erthi.amanah.data.db.entity.BeneficiaryEntity
import com.erthi.amanah.data.security.AuthManager
import com.erthi.amanah.data.security.FieldCipher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

@HiltViewModel
class WillAccessViewModel @Inject constructor(
    private val db: ErthiDatabase,
    private val beneficiaryDao: BeneficiaryDao,
    private val authManager: AuthManager,
    private val cipher: FieldCipher,
) : ViewModel() {

    val beneficiaries: StateFlow<List<BeneficiaryEntity>> =
        beneficiaryDao.getAllBeneficiaries()
            .map { contacts -> contacts.map(cipher::decrypt) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val confirmation = Mutex()

    suspend fun saveWillPreferences(pin: String, selections: Map<Long, Boolean>): Boolean = confirmation.withLock {
        if (authManager.remainingLockMs() > 0L) return@withLock false
        if (!authManager.verifyPin(pin)) {
            authManager.recordFailedAttempt()
            return@withLock false
        }
        authManager.clearLockout()
        db.withTransaction {
            for ((id, selected) in selections) {
                check(beneficiaryDao.updateWillPreference(id, selected) == 1) { "A beneficiary changed" }
            }
        }
        true
    }
}
