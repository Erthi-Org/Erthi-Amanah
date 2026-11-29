package com.erthi.amanah.ui.viewmodel

import android.os.SystemClock
import com.erthi.amanah.data.security.CredentialMinimums
import com.erthi.amanah.data.security.PinAttempt
import com.erthi.amanah.data.security.SessionExpiry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.erthi.amanah.data.security.AuthManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.crypto.Cipher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import com.erthi.amanah.data.security.VaultCrypto

sealed class AuthState {
    data object Loading : AuthState()
    data object FirstLaunch : AuthState()
    data object PinNotSet : AuthState()
    data object Locked : AuthState()
    data object Unlocked : AuthState()
}

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authManager: AuthManager,
    private val vault: VaultCrypto,
) : ViewModel() {

    private var lockGeneration = 0L
    private val sessionExpiry = SessionExpiry(5 * 60_000L)
    private var expiryCheck: Job? = null
    private val _isAuthenticated = MutableStateFlow(false)
    val isAuthenticated: StateFlow<Boolean> = _isAuthenticated

    val authState: StateFlow<AuthState> = combine(
        authManager.isOnboardingDone,
        authManager.isPinSet,
        _isAuthenticated,
    ) { onboardingDone, pinSet, authenticated ->
        when {
            !pinSet && !onboardingDone -> AuthState.FirstLaunch
            !pinSet -> AuthState.PinNotSet
            authenticated -> AuthState.Unlocked
            else -> AuthState.Locked
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AuthState.Loading,
    )

    private val _pinError = MutableStateFlow<String?>(null)
    val pinError: StateFlow<String?> = _pinError

    private val pinAttempts = Mutex()
    val remainingLockSeconds: StateFlow<Int> = authManager.remainingLockSeconds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _suggestPinUpgrade = MutableStateFlow(false)
    val suggestPinUpgrade: StateFlow<Boolean> = _suggestPinUpgrade

    fun dismissPinUpgrade() { _suggestPinUpgrade.value = false }

    fun setPin(pin: String, confirmPin: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        if (!CredentialMinimums.validNewPin(pin)) { onError("أدخل رمزاً من 6 إلى 8 أرقام"); return }
        if (pin != confirmPin) { onError("الرمزان غير متطابقان"); return }
        val generation = lockGeneration
        viewModelScope.launch {
            val key = try {
                pinAttempts.withLock {
                    if (generation != lockGeneration) return@launch
                    authManager.setPin(pin)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onError("تعذر حفظ الرمز السري")
                return@launch
            }
            if (generation != lockGeneration) return@launch
            dismissPinUpgrade()
            vault.unlock(key)
            startAuthenticatedSession()
            onSuccess()
        }
    }

    fun changePin(currentPin: String, pin: String, confirmPin: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        if (!CredentialMinimums.validNewPin(pin)) { onError("أدخل رمزاً من 6 إلى 8 أرقام"); return }
        if (pin != confirmPin) { onError("الرمزان غير متطابقان"); return }
        val generation = lockGeneration
        viewModelScope.launch {
            pinAttempts.withLock {
                if (generation != lockGeneration || !_isAuthenticated.value) return@withLock
                val attempt = try {
                    authManager.attemptPinChange(currentPin, pin)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    onError("تعذر تغيير الرمز السري")
                    return@withLock
                }
                if (generation != lockGeneration) return@withLock
                when (attempt) {
                    PinAttempt.Accepted -> {
                        dismissPinUpgrade()
                        onSuccess()
                    }
                    is PinAttempt.Locked -> onError(lockoutMessage(attempt.remainingMs))
                    is PinAttempt.Rejected -> onError("الرمز السري الحالي خاطئ")
                }
            }
        }
    }

    fun verifyPin(pin: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        val generation = lockGeneration
        viewModelScope.launch {
            pinAttempts.withLock {
                if (generation != lockGeneration || _isAuthenticated.value) return@withLock
                val attempt = try {
                    authManager.attemptPin(pin)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    onError("تعذر التحقق من الرمز السري، حاول مجدداً.")
                    return@withLock
                }
                when (attempt) {
                    PinAttempt.Accepted -> {
                        val key = try {
                            authManager.unlockVaultWithPin(pin)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            onError("تعذر فتح الخزنة. أعد المحاولة دون مسح البيانات.")
                            return@withLock
                        }
                        authManager.clearLockout()
                        if (generation != lockGeneration) return@withLock
                        vault.unlock(key)
                        _suggestPinUpgrade.value = !CredentialMinimums.validNewPin(pin)
                        startAuthenticatedSession()
                        onSuccess()
                    }
                    is PinAttempt.Locked -> onError(lockoutMessage(attempt.remainingMs))
                    is PinAttempt.Rejected -> {
                        val message = when {
                            attempt.attempts >= 10 -> lockoutMessage(300_000)
                            attempt.attempts >= 5 -> lockoutMessage(30_000)
                            else -> "رمز سري خاطئ. تبقّت ${5 - attempt.attempts} محاولات"
                        }
                        onError(message)
                    }
                }
            }
        }
    }

    private fun lockoutMessage(remainingMs: Long) =
        "محاولات خاطئة كثيرة. انتظر ${(remainingMs + 999) / 1000} ثانية"

    private var preparingBiometric = false
    private var pendingBiometric: AuthManager.BiometricUnlock? = null
    val canUnlockVaultWithBiometrics = authManager.canUnlockVaultWithBiometrics

    fun prepareBiometric(onReady: (Cipher?) -> Unit) {
        if (preparingBiometric || pendingBiometric != null) return
        preparingBiometric = true
        val generation = lockGeneration
        viewModelScope.launch {
            val prepared = try {
                authManager.prepareBiometricUnlock()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (generation != lockGeneration) return@launch
            preparingBiometric = false
            if (_isAuthenticated.value) return@launch
            pendingBiometric = prepared
            onReady(prepared?.cipher)
        }
    }

    fun cancelBiometric() {
        preparingBiometric = false
        pendingBiometric = null
    }

    fun onBiometricSuccess(cipher: Cipher?, onSuccess: () -> Unit, onError: () -> Unit) {
        val prepared = pendingBiometric ?: return
        if (cipher == null || cipher !== prepared.cipher) return
        pendingBiometric = null
        val generation = lockGeneration
        viewModelScope.launch {
            pinAttempts.withLock {
                if (generation != lockGeneration || _isAuthenticated.value) return@withLock
                if (!authManager.isBiometricUnlockCurrent(prepared)) return@withLock
                val key = runCatching { vault.openForBiometrics(cipher, prepared.envelope) }.getOrNull()
                if (key == null) {
                    onError()
                    return@withLock
                }
                if (generation != lockGeneration) return@withLock
                if (prepared.legacy) vault.unlockLegacy() else vault.unlock(key)
                startAuthenticatedSession()
                onSuccess()
            }
        }
    }

    private fun startAuthenticatedSession() {
        _isAuthenticated.value = true
        sessionExpiry.start(SystemClock.elapsedRealtime())
        expiryCheck?.cancel()
        expiryCheck = viewModelScope.launch {
            var remaining = sessionExpiry.remaining(SystemClock.elapsedRealtime())
            while (remaining > 0L) {
                delay(remaining)
                remaining = sessionExpiry.remaining(SystemClock.elapsedRealtime())
            }
            lock()
        }
    }

    fun onUserInteraction() {
        if (_isAuthenticated.value && !sessionExpiry.renew(SystemClock.elapsedRealtime())) lock()
    }

    fun lock() {
        lockGeneration++
        expiryCheck?.cancel()
        expiryCheck = null
        sessionExpiry.clear()
        cancelBiometric()
        vault.lock()
        dismissPinUpgrade()
        _isAuthenticated.value = false
    }

    override fun onCleared() {
        lock()
        super.onCleared()
    }

    fun finishOnboarding() {
        viewModelScope.launch { authManager.markOnboardingDone() }
    }

    fun isBiometricEnabled() = authManager.isBiometricEnabled

    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch { authManager.setBiometricEnabled(enabled) }
    }
}
