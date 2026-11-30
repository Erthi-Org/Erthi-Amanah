package com.erthi.amanah.ui.viewmodel

import android.content.Context
import android.util.Base64
import com.erthi.amanah.data.db.deleteWithMedia
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.erthi.amanah.data.db.dao.WillDao
import com.erthi.amanah.data.db.entity.WillEntity
import com.erthi.amanah.data.security.CryptoManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val ENC_PREFIX = "[enc]"

@HiltViewModel
class WillViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val willDao: WillDao,
    private val cryptoManager: CryptoManager,
) : ViewModel() {

    val wills: StateFlow<List<WillEntity>> = willDao.getAllWills()
        .map { list -> list.map { will -> runCatching { will.withDecryptedContent() }.getOrElse { will.copy(content = "") } } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    internal suspend fun openForEditing(id: Long): WillEntity = withContext(Dispatchers.IO) {
        checkNotNull(willDao.getWillById(id)).withDecryptedContent()
    }

    internal fun saveWill(
        original: WillEntity?,
        title: String,
        content: String,
        isDraft: Boolean,
        onSaved: () -> Unit,
        onFailure: () -> Unit,
    ) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val encData = cryptoManager.encrypt(content.toByteArray(Charsets.UTF_8))
                    val ciphertext = ENC_PREFIX + Base64.encodeToString(encData.toByteArray(), Base64.NO_WRAP)
                    val now = System.currentTimeMillis()
                    if (original == null) {
                        willDao.insertWill(
                            WillEntity(
                                title = title, content = ciphertext, isDraft = isDraft,
                                legalDisclaimer = !isDraft, createdAt = now, updatedAt = now,
                            )
                        )
                    } else {
                        val updatedRows = willDao.updateWillText(
                            original.id, original.updatedAt, title, ciphertext, isDraft,
                            original.legalDisclaimer || !isDraft, now,
                        )
                        check(updatedRows == 1) { "The will changed while it was open" }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onFailure()
                return@launch
            }
            onSaved()
        }
    }

    fun deleteWill(will: WillEntity, onFailure: () -> Unit) {
        viewModelScope.launch {
            try {
                willDao.deleteWithMedia(will, context.filesDir)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onFailure()
            }
        }
    }

    private fun WillEntity.withDecryptedContent(): WillEntity {
        if (!content.startsWith(ENC_PREFIX)) return this
        val encBytes = Base64.decode(content.removePrefix(ENC_PREFIX), Base64.NO_WRAP)
        val plaintext = cryptoManager.decrypt(CryptoManager.EncryptedData.fromByteArray(encBytes))
        return copy(content = plaintext.toString(Charsets.UTF_8))
    }
}
