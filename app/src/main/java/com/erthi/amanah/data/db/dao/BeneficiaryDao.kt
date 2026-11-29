package com.erthi.amanah.data.db.dao

import androidx.room.*
import com.erthi.amanah.data.db.entity.BeneficiaryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BeneficiaryDao {
    @Query("SELECT * FROM beneficiaries ORDER BY emergencyPriority ASC, fullName ASC")
    fun getAllBeneficiaries(): Flow<List<BeneficiaryEntity>>

    @Query("SELECT * FROM beneficiaries WHERE isEmergencyContact = 1 ORDER BY emergencyPriority ASC")
    fun getEmergencyContacts(): Flow<List<BeneficiaryEntity>>

    @Query("SELECT * FROM beneficiaries WHERE canAccessWill = 1 ORDER BY fullName ASC")
    fun getAuthorizedBeneficiaries(): Flow<List<BeneficiaryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBeneficiary(beneficiary: BeneficiaryEntity): Long

    @Update
    suspend fun updateBeneficiary(beneficiary: BeneficiaryEntity)

    @Query("""
        UPDATE beneficiaries SET fullName = :fullName, relation = :relation,
            phone = :phone, email = :email, isEmergencyContact = :isEmergency
        WHERE id = :id
    """)
    suspend fun updateContact(
        id: Long,
        fullName: String,
        relation: String,
        phone: String,
        email: String,
        isEmergency: Boolean,
    ): Int

    @Query("UPDATE beneficiaries SET canAccessWill = :selected WHERE id = :id")
    suspend fun updateWillPreference(id: Long, selected: Boolean): Int

    @Delete
    suspend fun deleteBeneficiary(beneficiary: BeneficiaryEntity)

    @Query("DELETE FROM beneficiaries")
    suspend fun deleteAll()
}
