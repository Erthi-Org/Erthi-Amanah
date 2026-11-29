package com.erthi.amanah.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.erthi.amanah.data.db.dao.BeneficiaryDao
import com.erthi.amanah.data.db.entity.BeneficiaryEntity
import com.erthi.amanah.data.security.FieldCipher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class BeneficiaryViewModel @Inject constructor(
    private val beneficiaryDao: BeneficiaryDao,
    private val cipher: FieldCipher,
) : ViewModel() {

    val beneficiaries: StateFlow<List<BeneficiaryEntity>> = beneficiaryDao.getAllBeneficiaries()
        .map { list -> list.map(cipher::decrypt) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun saveContact(beneficiary: BeneficiaryEntity, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val saved = try {
                withContext(Dispatchers.IO) {
                    val encrypted = cipher.encrypt(beneficiary)
                    if (encrypted.id == 0L) {
                        beneficiaryDao.insertBeneficiary(encrypted) > 0
                    } else {
                        beneficiaryDao.updateContact(
                            encrypted.id, encrypted.fullName, encrypted.relation, encrypted.phone,
                            encrypted.email, encrypted.isEmergencyContact,
                        ) == 1
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            onResult(saved)
        }
    }

    fun delete(beneficiary: BeneficiaryEntity) {
        viewModelScope.launch { beneficiaryDao.deleteBeneficiary(beneficiary) }
    }
}
