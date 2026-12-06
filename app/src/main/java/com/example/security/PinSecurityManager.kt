package com.example.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private val Context.securityDataStore: DataStore<Preferences> by preferencesDataStore(name = "neon_vault_security")

data class SecurityState(
    val pinConfigured: Boolean = false,
    val biometricEnabled: Boolean = false,
    val failedAttempts: Int = 0,
    val lockoutUntilMillis: Long = 0L,
    val autoLockMinutes: Int = 5,
    val lastActiveMillis: Long = 0L
) {
    fun isLockedOut(nowMillis: Long = System.currentTimeMillis()): Boolean =
        lockoutUntilMillis > nowMillis

    fun remainingLockoutSeconds(nowMillis: Long = System.currentTimeMillis()): Long =
        ((lockoutUntilMillis - nowMillis).coerceAtLeast(0L) + 999L) / 1000L
}

sealed interface PinVerifyResult {
    data object Success : PinVerifyResult
    data class Invalid(val remainingAttempts: Int) : PinVerifyResult
    data class LockedOut(val remainingSeconds: Long) : PinVerifyResult
    data object NotConfigured : PinVerifyResult
}

/**
 * Manages 4-8 digit PIN setup & verification (PBKDF2WithHmacSHA256 + AES-256-GCM encrypted salt/hash),
 * biometric unlock preferences, attempt throttling, and automatic session timeout.
 */
class PinSecurityManager(
    private val context: Context,
    private val cryptoManager: CryptoManager = CryptoManager()
) {
    private val secureRandom = SecureRandom()

    val securityState: Flow<SecurityState> = context.securityDataStore.data.map { prefs ->
        SecurityState(
            pinConfigured = !prefs[KEY_PIN_HASH].isNullOrBlank(),
            biometricEnabled = prefs[KEY_BIOMETRIC_ENABLED] ?: false,
            failedAttempts = prefs[KEY_FAILED_ATTEMPTS] ?: 0,
            lockoutUntilMillis = prefs[KEY_LOCKOUT_UNTIL] ?: 0L,
            autoLockMinutes = prefs[KEY_AUTO_LOCK_MINUTES] ?: 5,
            lastActiveMillis = prefs[KEY_LAST_ACTIVE] ?: 0L
        )
    }

    suspend fun getSnapshot(): SecurityState = securityState.first()

    suspend fun setPin(pin: String): Result<Unit> {
        if (!isValidPinFormat(pin)) {
            return Result.failure(IllegalArgumentException("PIN must be 4 to 8 digits."))
        }
        val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
        val saltHex = salt.joinToString("") { "%02x".format(it) }
        val hashHex = pbkdf2(pin, salt)
        val encryptedRecord = cryptoManager.encrypt("$saltHex:$hashHex")
        context.securityDataStore.edit { prefs ->
            prefs[KEY_PIN_HASH] = encryptedRecord
            prefs[KEY_FAILED_ATTEMPTS] = 0
            prefs[KEY_LOCKOUT_UNTIL] = 0L
            prefs[KEY_LAST_ACTIVE] = System.currentTimeMillis()
        }
        return Result.success(Unit)
    }

    suspend fun verifyPin(pin: String, nowMillis: Long = System.currentTimeMillis()): PinVerifyResult {
        val prefs = context.securityDataStore.data.first()
        val encrypted = prefs[KEY_PIN_HASH] ?: return PinVerifyResult.NotConfigured
        val lockoutUntil = prefs[KEY_LOCKOUT_UNTIL] ?: 0L
        if (lockoutUntil > nowMillis) {
            return PinVerifyResult.LockedOut(((lockoutUntil - nowMillis) + 999L) / 1000L)
        }
        val decoded = runCatching { cryptoManager.decrypt(encrypted) }.getOrNull()
            ?: return PinVerifyResult.NotConfigured
        val parts = decoded.split(":")
        if (parts.size != 2) return PinVerifyResult.NotConfigured

        val salt = parts[0].chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val expectedHash = parts[1]
        val actualHash = pbkdf2(pin, salt)
        val matches = MessageDigest.isEqual(
            expectedHash.toByteArray(Charsets.UTF_8),
            actualHash.toByteArray(Charsets.UTF_8)
        )

        if (matches) {
            context.securityDataStore.edit { p ->
                p[KEY_FAILED_ATTEMPTS] = 0
                p[KEY_LOCKOUT_UNTIL] = 0L
                p[KEY_LAST_ACTIVE] = nowMillis
            }
            return PinVerifyResult.Success
        }

        val attempts = (prefs[KEY_FAILED_ATTEMPTS] ?: 0) + 1
        val lockoutDurationMs = when {
            attempts >= 10 -> 300_000L // 5 min
            attempts >= 5 -> 30_000L * (1 shl (attempts - 5).coerceAtMost(3))
            else -> 0L
        }
        val newLockoutUntil = if (lockoutDurationMs > 0L) nowMillis + lockoutDurationMs else 0L
        context.securityDataStore.edit { p ->
            p[KEY_FAILED_ATTEMPTS] = attempts
            p[KEY_LOCKOUT_UNTIL] = newLockoutUntil
        }
        return if (newLockoutUntil > nowMillis) {
            PinVerifyResult.LockedOut((lockoutDurationMs + 999L) / 1000L)
        } else {
            PinVerifyResult.Invalid(remainingAttempts = (5 - attempts).coerceAtLeast(0))
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.securityDataStore.edit { prefs ->
            prefs[KEY_BIOMETRIC_ENABLED] = enabled
        }
    }

    suspend fun setAutoLockMinutes(minutes: Int) {
        context.securityDataStore.edit { prefs ->
            prefs[KEY_AUTO_LOCK_MINUTES] = minutes.coerceIn(1, 60)
        }
    }

    suspend fun touchSession(nowMillis: Long = System.currentTimeMillis()) {
        context.securityDataStore.edit { prefs ->
            prefs[KEY_LAST_ACTIVE] = nowMillis
        }
    }

    suspend fun shouldRequireUnlock(nowMillis: Long = System.currentTimeMillis()): Boolean {
        val state = getSnapshot()
        if (!state.pinConfigured) return false
        if (state.lastActiveMillis == 0L) return true
        val elapsedMillis = nowMillis - state.lastActiveMillis
        return elapsedMillis > state.autoLockMinutes * 60_000L
    }

    suspend fun clearPin() {
        context.securityDataStore.edit { prefs ->
            prefs.remove(KEY_PIN_HASH)
            prefs[KEY_BIOMETRIC_ENABLED] = false
            prefs[KEY_FAILED_ATTEMPTS] = 0
            prefs[KEY_LOCKOUT_UNTIL] = 0L
        }
    }

    private fun pbkdf2(pin: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 65_536, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val bytes = factory.generateSecret(spec).encoded
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private val KEY_PIN_HASH = stringPreferencesKey("pin_hash_enc")
        private val KEY_BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        private val KEY_FAILED_ATTEMPTS = intPreferencesKey("failed_attempts")
        private val KEY_LOCKOUT_UNTIL = longPreferencesKey("lockout_until")
        private val KEY_AUTO_LOCK_MINUTES = intPreferencesKey("auto_lock_minutes")
        private val KEY_LAST_ACTIVE = longPreferencesKey("last_active")

        fun isValidPinFormat(pin: String): Boolean =
            pin.length in 4..8 && pin.all { it.isDigit() }
    }
}
