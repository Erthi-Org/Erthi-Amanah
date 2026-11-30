package com.erthi.amanah.data.security

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import javax.crypto.SecretKey
import javax.crypto.Cipher
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.MutablePreferences
import android.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

internal sealed interface PinAttempt {
    data object Accepted : PinAttempt
    data class Rejected(val attempts: Int) : PinAttempt
    data class Locked(val remainingMs: Long) : PinAttempt
}

@Singleton
class AuthManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dataStore: DataStore<Preferences>,
    private val vault: VaultCrypto,
) {

    companion object {
        private val KEY_VAULT_PIN = stringPreferencesKey("vault_pin_envelope")
        private val KEY_VAULT_BIOMETRIC = stringPreferencesKey("vault_biometric_envelope")
        private val KEY_PIN_VERSION = intPreferencesKey("pin_hash_version")
        private val KEY_PIN_HASH = stringPreferencesKey("pin_hash")
        private val KEY_PIN_SALT = stringPreferencesKey("pin_salt")
        private val KEY_ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        private val KEY_BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        private val KEY_LEGACY_LOCKOUT = longPreferencesKey("lockout_until_ms")
        private val KEY_LOCKOUT_START = longPreferencesKey("lockout_elapsed_start")
        private val KEY_LOCKOUT_DURATION = longPreferencesKey("lockout_duration")
        private val KEY_LOCKOUT_BOOT = intPreferencesKey("lockout_boot_count")
        private val KEY_FAILED_ATTEMPTS = intPreferencesKey("failed_attempts")
    }

    private fun bootCount(): Int =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    val remainingLockSeconds: Flow<Int> = flow {
        while (true) {
            emit(((remainingLockMs() + 999) / 1000).toInt())
            delay(1_000)
        }
    }

    suspend fun remainingLockMs(): Long {
        var remaining = 0L
        dataStore.edit { remaining = it.refreshLockout() }
        return remaining
    }

    private fun MutablePreferences.refreshLockout(): Long {
        val boot = bootCount()
        val now = SystemClock.elapsedRealtime()
        val duration = this[KEY_LOCKOUT_DURATION] ?: 0L
        val lockout = Lockout(this[KEY_LOCKOUT_BOOT] ?: -1, this[KEY_LOCKOUT_START] ?: 0L, duration)
        val legacyDeadline = this[KEY_LEGACY_LOCKOUT] ?: 0L
        remove(KEY_LEGACY_LOCKOUT)
        val active = when {
            legacyDeadline > 0L ->
                Lockout(boot, now, Lockout.MAX_DURATION_MS).also { saveLockout(it) }
            duration > 0 && lockout.needsRestart(boot, now) ->
                lockout.copy(boot = boot, startedMs = now).also { saveLockout(it) }
            else -> lockout
        }
        val remaining = active.remainingMs(now)
        if (remaining == 0L) {
            remove(KEY_LOCKOUT_DURATION)
            remove(KEY_LOCKOUT_START)
            remove(KEY_LOCKOUT_BOOT)
        }
        return remaining
    }

    suspend fun recordFailedAttempt(): Int {
        var count = 0
        dataStore.edit { count = it.recordFailedPin() }
        return count
    }

    private fun MutablePreferences.recordFailedPin(): Int {
        val count = ((this[KEY_FAILED_ATTEMPTS] ?: 0) + 1).coerceAtMost(10)
        this[KEY_FAILED_ATTEMPTS] = count
        val duration = Lockout.durationFor(count)
        if (duration > 0) saveLockout(Lockout(bootCount(), SystemClock.elapsedRealtime(), duration))
        return count
    }

    // Lockout checks and the failed-attempt counter share the DataStore transaction.
    private suspend fun evaluatePin(
        pin: String,
        onAccepted: (MutablePreferences) -> Unit,
    ): PinAttempt {
        lateinit var result: PinAttempt
        dataStore.edit { prefs ->
            val remaining = prefs.refreshLockout()
            result = when {
                remaining > 0L -> PinAttempt.Locked(remaining)
                !matchesPin(prefs, pin) -> PinAttempt.Rejected(prefs.recordFailedPin())
                else -> {
                    onAccepted(prefs)
                    PinAttempt.Accepted
                }
            }
        }
        return result
    }

    internal suspend fun attemptPin(pin: String): PinAttempt = withContext(Dispatchers.Default) {
        evaluatePin(pin) { prefs -> upgradeLegacyPin(prefs, pin) }
    }

    suspend fun clearLockout() {
        dataStore.edit { it.clearPinLockout() }
    }

    private fun MutablePreferences.clearPinLockout() {
        remove(KEY_LOCKOUT_DURATION)
        remove(KEY_LOCKOUT_START)
        remove(KEY_LOCKOUT_BOOT)
        remove(KEY_LEGACY_LOCKOUT)
        remove(KEY_FAILED_ATTEMPTS)
    }

    private fun MutablePreferences.saveLockout(lockout: Lockout) {
        this[KEY_LOCKOUT_START] = lockout.startedMs
        this[KEY_LOCKOUT_DURATION] = lockout.durationMs
        this[KEY_LOCKOUT_BOOT] = lockout.boot
    }

    val isPinSet: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_PIN_HASH] != null
    }

    val isOnboardingDone: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_ONBOARDING_DONE] == true
    }

    val isBiometricEnabled: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[KEY_BIOMETRIC_ENABLED] == true
    }

    internal suspend fun setPin(pin: String): SecretKey = withContext(Dispatchers.IO) {
        require(CredentialMinimums.validNewPin(pin))
        val salt = PinHash.salt()
        val hash = PinHash.derive(pin, salt, PinHash.PBKDF2)
        lateinit var key: SecretKey
        dataStore.edit { prefs ->
            check(prefs[KEY_PIN_HASH] == null) { "A PIN has already been configured" }
            key = vault.newKey()
            val envelope = vault.sealForPin(key, pin)
            prefs.writePin(salt, hash)
            prefs[KEY_VAULT_PIN] = envelope
            prefs[KEY_ONBOARDING_DONE] = true
        }
        key
    }

    internal suspend fun changePin(currentPin: String, newPin: String): Boolean =
        attemptPinChange(currentPin, newPin) == PinAttempt.Accepted

    internal suspend fun attemptPinChange(currentPin: String, newPin: String): PinAttempt =
        withContext(Dispatchers.IO) {
            require(CredentialMinimums.validNewPin(newPin))
            val key = checkNotNull(vault.activeKey()) { "Unlock before changing the PIN" }
            evaluatePin(currentPin) { prefs ->
                val salt = PinHash.salt()
                val envelope = vault.sealForPin(key, newPin)
                val hash = PinHash.derive(newPin, salt, PinHash.PBKDF2)
                check(vault.activeKey() === key) { "Vault session changed during re-authentication" }
                prefs[KEY_VAULT_PIN] = envelope
                prefs.writePin(salt, hash)
                prefs.clearPinLockout()
            }
        }

    internal suspend fun unlockVaultWithPin(pin: String): SecretKey = withContext(Dispatchers.IO) {
        lateinit var key: SecretKey
        dataStore.edit { prefs ->
            val envelope = prefs[KEY_VAULT_PIN]
            key = if (envelope == null) {
                vault.newKey().also { prefs[KEY_VAULT_PIN] = vault.sealForPin(it, pin) }
            } else {
                vault.openForPin(envelope, pin)
            }
        }
        vault.migrate(key)
        if (isBiometricEnabled.first()) provisionBiometrics(key)
        key
    }

    val canUnlockVaultWithBiometrics: Flow<Boolean> = dataStore.data.map {
        it[KEY_BIOMETRIC_ENABLED] == true &&
            (it[KEY_VAULT_PIN] == null || it[KEY_VAULT_BIOMETRIC] != null)
    }

    internal data class BiometricUnlock(val cipher: Cipher, val envelope: String, val legacy: Boolean)

    internal suspend fun prepareBiometricUnlock(): BiometricUnlock? = withContext(Dispatchers.IO) {
        val prefs = dataStore.data.first()
        if (prefs[KEY_BIOMETRIC_ENABLED] != true) return@withContext null
        if (prefs[KEY_VAULT_PIN] != null) {
            val envelope = prefs[KEY_VAULT_BIOMETRIC] ?: return@withContext null
            return@withContext BiometricUnlock(vault.biometricCipher(), envelope, legacy = false)
        }

        // An existing biometric-only user can still open and export their old vault.
        // The first PIN unlock replaces this transitional path with the PIN envelope.
        val challenge = vault.newKey()
        val envelope = vault.sealForBiometrics(challenge)
        BiometricUnlock(vault.biometricCipher(), envelope, legacy = true)
    }

    internal suspend fun isBiometricUnlockCurrent(unlock: BiometricUnlock): Boolean = dataStore.data.first().let {
        if (it[KEY_BIOMETRIC_ENABLED] != true) return@let false
        if (unlock.legacy) it[KEY_VAULT_PIN] == null
        else it[KEY_VAULT_BIOMETRIC] == unlock.envelope && it[KEY_VAULT_PIN] != null
    }

    private suspend fun provisionBiometrics(key: SecretKey) {
        dataStore.edit { prefs ->
            if (prefs[KEY_BIOMETRIC_ENABLED] != true) return@edit
            if (prefs[KEY_VAULT_BIOMETRIC] != null && runCatching { vault.biometricCipher() }.isSuccess) {
                return@edit
            }
            prefs.remove(KEY_VAULT_BIOMETRIC)
            // An unavailable or invalidated biometric key must leave PIN unlock available.
            runCatching {
                vault.removeBiometricKey()
                vault.sealForBiometrics(key)
            }.getOrNull()?.let { prefs[KEY_VAULT_BIOMETRIC] = it }
        }
    }

    suspend fun verifyPin(pin: String): Boolean = withContext(Dispatchers.Default) {
        var verified = false
        dataStore.edit { prefs ->
            verified = matchesPin(prefs, pin)
            if (verified) upgradeLegacyPin(prefs, pin)
        }
        verified
    }

    private fun upgradeLegacyPin(prefs: MutablePreferences, pin: String) {
        if ((prefs[KEY_PIN_VERSION] ?: PinHash.LEGACY) == PinHash.LEGACY) {
            val salt = PinHash.salt()
            prefs.writePin(salt, PinHash.derive(pin, salt, PinHash.PBKDF2))
        }
    }

    private fun matchesPin(prefs: Preferences, pin: String): Boolean {
        if (pin.length > 8) return false
        val salt = prefs[KEY_PIN_SALT]?.let(::decode) ?: return false
        val hash = prefs[KEY_PIN_HASH]?.let(::decode) ?: return false
        return PinHash.verify(pin, salt, hash, prefs[KEY_PIN_VERSION] ?: PinHash.LEGACY)
    }

    private fun decode(value: String): ByteArray? =
        try {
            Base64.decode(value, Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun MutablePreferences.writePin(salt: ByteArray, hash: ByteArray) {
        this[KEY_PIN_SALT] = Base64.encodeToString(salt, Base64.NO_WRAP)
        this[KEY_PIN_HASH] = Base64.encodeToString(hash, Base64.NO_WRAP)
        this[KEY_PIN_VERSION] = PinHash.PBKDF2
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        withContext(Dispatchers.IO) {
            dataStore.edit { prefs ->
                prefs[KEY_BIOMETRIC_ENABLED] = enabled
                if (!enabled) {
                    prefs.remove(KEY_VAULT_BIOMETRIC)
                    runCatching { vault.removeBiometricKey() }
                }
            }
            if (enabled) vault.activeKey()?.let { provisionBiometrics(it) }
        }
    }

    suspend fun markOnboardingDone() {
        dataStore.edit { prefs -> prefs[KEY_ONBOARDING_DONE] = true }
    }

}
