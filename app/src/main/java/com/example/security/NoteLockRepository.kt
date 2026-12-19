package com.example.security

import android.content.Context
import android.util.Log
import androidx.annotation.Keep
import com.example.R
import com.example.data.OperationType
import com.example.data.handleFirestoreError
import com.example.i18n.UiText
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets

enum class LockAuthMethod(val key: String) {
    PIN_ONLY("pin_only"),
    BIOMETRIC_AND_PIN("biometric_and_pin");

    companion object {
        fun fromKey(raw: String?): LockAuthMethod =
            entries.firstOrNull { it.key == raw } ?: PIN_ONLY
    }
}

@Keep
@IgnoreExtraProperties
data class LockConfigRecord(
    val userId: String = "",
    val pinSalt: String = "",
    val pinHash: String = "",
    val keySalt: String = "",
    val wrappedVaultKey: String = "",
    val biometricEnabled: Boolean = false,
    val authMethod: String = LockAuthMethod.PIN_ONLY.key,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val isValid: Boolean
        get() = pinSalt.isNotBlank() &&
            pinHash.isNotBlank() &&
            keySalt.isNotBlank() &&
            wrappedVaultKey.isNotBlank()

    val method: LockAuthMethod
        get() = LockAuthMethod.fromKey(authMethod)
}

data class LockSecurityState(
    val isLoaded: Boolean = false,
    val isPinConfigured: Boolean = false,
    val biometricEnabled: Boolean = false,
    val authMethod: LockAuthMethod = LockAuthMethod.PIN_ONLY,
    val biometricAvailability: BiometricAvailability = BiometricAvailability.UNAVAILABLE,
    val hasLocalBiometricKey: Boolean = false,
    val failedAttempts: Int = 0,
    val lockoutUntilMillis: Long = 0L,
) {
    val canUseBiometricUnlock: Boolean
        get() = isPinConfigured &&
            biometricEnabled &&
            authMethod == LockAuthMethod.BIOMETRIC_AND_PIN &&
            biometricAvailability == BiometricAvailability.AVAILABLE &&
            hasLocalBiometricKey
}

class LocalizedLockException(
    val uiText: UiText,
    fallbackMessage: String = "",
) : Exception(fallbackMessage)

class NoteLockRepository(
    context: Context,
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun requireUserId(expectedUserId: String): String {
        val uid = auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Pengguna harus masuk dengan Google terlebih dahulu.")
        check(uid == expectedUserId) { "Sesi pengguna berubah; operasi keamanan dibatalkan." }
        return uid
    }

    private fun lockConfigDoc(userId: String) =
        db.collection("users").document(userId).collection("security").document(DOC_ID)

    private fun keystoreAlias(userId: String): String = "noteku_vault_key_$userId"

    private fun localConfigKey(userId: String): String = "cfg_$userId"
    private fun localBioVaultKey(userId: String): String = "bio_key_$userId"
    private fun localAttemptsKey(userId: String): String = "attempts_$userId"
    private fun localLockoutKey(userId: String): String = "lockout_$userId"

    fun checkBiometricAvailability(): BiometricAvailability =
        BiometricAuthHelper.checkAvailability(appContext)

    fun hasLocalBiometricVaultKey(userId: String): Boolean =
        !prefs.getString(localBioVaultKey(userId), null).isNullOrBlank()

    fun getFailedAttempts(userId: String): Int =
        prefs.getInt(localAttemptsKey(userId), 0)

    fun getLockoutUntilMillis(userId: String): Long =
        prefs.getLong(localLockoutKey(userId), 0L)

    fun observeLockConfig(userId: String): Flow<LockConfigRecord?> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/security/$DOC_ID"
        // Emit Keystore-encrypted local cached config immediately for offline readiness
        loadLocalConfig(uid)?.let { emit(it) }
        emitAll(
            lockConfigDoc(uid)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) {
                        null
                    } else {
                        snapshot.toObject(
                            LockConfigRecord::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                        )?.takeIf { it.isValid }?.also { remote ->
                            saveLocalConfig(uid, remote)
                        }
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    // Fall back to local Android Keystore cached config instead of breaking offline lock
                    emit(loadLocalConfig(uid))
                }
        )
    }

    suspend fun setupPin(
        userId: String,
        pin: String,
        enableBiometric: Boolean,
    ): Result<ByteArray> = withContext(Dispatchers.Default) {
        val path = "users/$userId/security/$DOC_ID"
        try {
            val uid = requireUserId(userId)
            validatePinFormat(pin)

            val bioAvailable = checkBiometricAvailability() == BiometricAvailability.AVAILABLE
            val effectiveBio = enableBiometric && bioAvailable
            val authMethod = if (effectiveBio) LockAuthMethod.BIOMETRIC_AND_PIN else LockAuthMethod.PIN_ONLY

            val pinSalt = NoteLockCrypto.generateSaltBase64()
            val pinHash = NoteLockCrypto.hashPin(pin, pinSalt)
            val keySalt = NoteLockCrypto.generateSaltBase64()
            val vaultKey = NoteLockCrypto.generateVaultKey()
            val wrappedVaultKey = NoteLockCrypto.wrapVaultKeyWithPin(vaultKey, pin, keySalt)

            val payload = mapOf(
                "userId" to uid,
                "pinSalt" to pinSalt,
                "pinHash" to pinHash,
                "keySalt" to keySalt,
                "wrappedVaultKey" to wrappedVaultKey,
                "biometricEnabled" to effectiveBio,
                "authMethod" to authMethod.key,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            lockConfigDoc(uid).set(payload).await()

            val record = LockConfigRecord(
                userId = uid,
                pinSalt = pinSalt,
                pinHash = pinHash,
                keySalt = keySalt,
                wrappedVaultKey = wrappedVaultKey,
                biometricEnabled = effectiveBio,
                authMethod = authMethod.key,
            )
            saveLocalConfig(uid, record)
            if (effectiveBio) {
                saveLocalBiometricVaultKey(uid, vaultKey)
            } else {
                clearLocalBiometricVaultKey(uid)
            }
            resetFailedAttempts(uid)
            Result.success(vaultKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun verifyPinAndUnwrapVaultKey(
        userId: String,
        pin: String,
        activeConfig: LockConfigRecord?,
    ): Result<ByteArray> = withContext(Dispatchers.Default) {
        try {
            val uid = requireUserId(userId)
            val now = System.currentTimeMillis()
            val lockoutUntil = getLockoutUntilMillis(uid)
            if (lockoutUntil > now) {
                val secondsLeft = ((lockoutUntil - now + 999) / 1000).coerceAtLeast(1)
                return@withContext Result.failure(
                    LocalizedLockException(
                        UiText.Resource(R.string.err_pin_lockout, listOf(secondsLeft)),
                    )
                )
            }

            val config = activeConfig?.takeIf { it.isValid }
                ?: loadLocalConfig(uid)
                ?: return@withContext Result.failure(
                    LocalizedLockException(UiText.Resource(R.string.err_pin_not_set))
                )

            val valid = NoteLockCrypto.verifyPin(pin, config.pinSalt, config.pinHash)
            if (!valid) {
                val attempts = getFailedAttempts(uid) + 1
                if (attempts >= MAX_FAILED_ATTEMPTS) {
                    prefs.edit()
                        .putInt(localAttemptsKey(uid), 0)
                        .putLong(localLockoutKey(uid), now + LOCKOUT_DURATION_MS)
                        .apply()
                    return@withContext Result.failure(
                        LocalizedLockException(UiText.Resource(R.string.err_pin_lockout_30))
                    )
                } else {
                    prefs.edit().putInt(localAttemptsKey(uid), attempts).apply()
                    val remaining = MAX_FAILED_ATTEMPTS - attempts
                    return@withContext Result.failure(
                        LocalizedLockException(
                            UiText.Resource(R.string.err_pin_remaining, listOf(remaining)),
                        )
                    )
                }
            }

            resetFailedAttempts(uid)
            val vaultKey = NoteLockCrypto.unwrapVaultKeyWithPin(
                wrappedKeyPayload = config.wrappedVaultKey,
                pin = pin,
                keySaltBase64 = config.keySalt,
            )

            // If biometrics are enabled on this user's config and supported on this device,
            // ensure this device has its own Android Keystore-wrapped vault key ready.
            if (config.biometricEnabled &&
                config.method == LockAuthMethod.BIOMETRIC_AND_PIN &&
                checkBiometricAvailability() == BiometricAvailability.AVAILABLE
            ) {
                runCatching { saveLocalBiometricVaultKey(uid, vaultKey) }
            }

            Result.success(vaultKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "PIN verification failed", e)
            Result.failure(e)
        }
    }

    suspend fun unwrapVaultKeyAfterBiometric(userId: String): Result<ByteArray> =
        withContext(Dispatchers.Default) {
            try {
                val uid = requireUserId(userId)
                val encrypted = prefs.getString(localBioVaultKey(uid), null)
                    ?: return@withContext Result.failure(
                        LocalizedLockException(UiText.Resource(R.string.err_biometric_need_pin))
                    )
                val vaultKey = NoteLockCrypto.decryptWithKeystore(keystoreAlias(uid), encrypted)
                resetFailedAttempts(uid)
                Result.success(vaultKey)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to unwrap biometric vault key", e)
                Result.failure(
                    LocalizedLockException(UiText.Resource(R.string.err_biometric_resync))
                )
            }
        }

    suspend fun changePin(
        userId: String,
        currentPin: String,
        newPin: String,
        activeConfig: LockConfigRecord?,
    ): Result<Unit> = withContext(Dispatchers.Default) {
        val path = "users/$userId/security/$DOC_ID"
        try {
            val uid = requireUserId(userId)
            validatePinFormat(newPin)
            if (currentPin == newPin) {
                return@withContext Result.failure(
                    LocalizedLockException(UiText.Resource(R.string.err_pin_same_as_old))
                )
            }

            val config = activeConfig?.takeIf { it.isValid }
                ?: loadLocalConfig(uid)
                ?: return@withContext Result.failure(
                    LocalizedLockException(UiText.Resource(R.string.err_pin_not_set))
                )

            val vaultKey = verifyPinAndUnwrapVaultKey(uid, currentPin, config).getOrElse {
                return@withContext Result.failure(it)
            }

            try {
                val newPinSalt = NoteLockCrypto.generateSaltBase64()
                val newPinHash = NoteLockCrypto.hashPin(newPin, newPinSalt)
                val newKeySalt = NoteLockCrypto.generateSaltBase64()
                val rewrappedVaultKey = NoteLockCrypto.wrapVaultKeyWithPin(vaultKey, newPin, newKeySalt)

                lockConfigDoc(uid).update(
                    mapOf(
                        "pinSalt" to newPinSalt,
                        "pinHash" to newPinHash,
                        "keySalt" to newKeySalt,
                        "wrappedVaultKey" to rewrappedVaultKey,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()

                val updatedRecord = config.copy(
                    pinSalt = newPinSalt,
                    pinHash = newPinHash,
                    keySalt = newKeySalt,
                    wrappedVaultKey = rewrappedVaultKey,
                )
                saveLocalConfig(uid, updatedRecord)
                if (config.biometricEnabled && checkBiometricAvailability() == BiometricAvailability.AVAILABLE) {
                    runCatching { saveLocalBiometricVaultKey(uid, vaultKey) }
                }
                Result.success(Unit)
            } finally {
                vaultKey.fill(0)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateAuthSettings(
        userId: String,
        authMethod: LockAuthMethod,
        biometricEnabled: Boolean,
        verifiedVaultKey: ByteArray?,
        activeConfig: LockConfigRecord?,
    ): Result<Unit> = withContext(Dispatchers.Default) {
        val path = "users/$userId/security/$DOC_ID"
        try {
            val uid = requireUserId(userId)
            val config = activeConfig?.takeIf { it.isValid }
                ?: loadLocalConfig(uid)
                ?: return@withContext Result.failure(
                    LocalizedLockException(UiText.Resource(R.string.err_pin_not_set))
                )

            val bioAvailable = checkBiometricAvailability() == BiometricAvailability.AVAILABLE
            val effectiveBio = biometricEnabled && authMethod == LockAuthMethod.BIOMETRIC_AND_PIN && bioAvailable
            val effectiveMethod = if (effectiveBio) LockAuthMethod.BIOMETRIC_AND_PIN else LockAuthMethod.PIN_ONLY

            if (effectiveBio && verifiedVaultKey != null) {
                saveLocalBiometricVaultKey(uid, verifiedVaultKey)
            } else if (!effectiveBio) {
                clearLocalBiometricVaultKey(uid)
            }

            lockConfigDoc(uid).update(
                mapOf(
                    "biometricEnabled" to effectiveBio,
                    "authMethod" to effectiveMethod.key,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()

            saveLocalConfig(
                uid,
                config.copy(
                    biometricEnabled = effectiveBio,
                    authMethod = effectiveMethod.key,
                ),
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private fun validatePinFormat(pin: String) {
        if (pin.length !in MIN_PIN_LENGTH..MAX_PIN_LENGTH || !pin.all { it.isDigit() }) {
            throw LocalizedLockException(UiText.Resource(R.string.err_pin_format))
        }
    }

    private fun resetFailedAttempts(userId: String) {
        prefs.edit()
            .putInt(localAttemptsKey(userId), 0)
            .putLong(localLockoutKey(userId), 0L)
            .apply()
    }

    private fun saveLocalBiometricVaultKey(userId: String, vaultKey: ByteArray) {
        val encrypted = NoteLockCrypto.encryptWithKeystore(keystoreAlias(userId), vaultKey)
        prefs.edit().putString(localBioVaultKey(userId), encrypted).apply()
    }

    private fun clearLocalBiometricVaultKey(userId: String) {
        prefs.edit().remove(localBioVaultKey(userId)).apply()
    }

    private fun saveLocalConfig(userId: String, config: LockConfigRecord) {
        runCatching {
            val serialized = listOf(
                config.userId,
                config.pinSalt,
                config.pinHash,
                config.keySalt,
                config.wrappedVaultKey,
                config.biometricEnabled.toString(),
                config.authMethod,
            ).joinToString(FIELD_DELIMITER)
            val encrypted = NoteLockCrypto.encryptWithKeystore(
                keystoreAlias(userId),
                serialized.toByteArray(StandardCharsets.UTF_8),
            )
            prefs.edit().putString(localConfigKey(userId), encrypted).apply()
        }.onFailure {
            Log.w(TAG, "Unable to persist local encrypted lock config", it)
        }
    }

    private fun loadLocalConfig(userId: String): LockConfigRecord? {
        val encrypted = prefs.getString(localConfigKey(userId), null) ?: return null
        return runCatching {
            val bytes = NoteLockCrypto.decryptWithKeystore(keystoreAlias(userId), encrypted)
            val parts = String(bytes, StandardCharsets.UTF_8).split(FIELD_DELIMITER)
            bytes.fill(0)
            if (parts.size < 7) return null
            LockConfigRecord(
                userId = parts[0],
                pinSalt = parts[1],
                pinHash = parts[2],
                keySalt = parts[3],
                wrappedVaultKey = parts[4],
                biometricEnabled = parts[5].toBooleanStrictOrNull() ?: false,
                authMethod = parts[6],
            ).takeIf { it.isValid }
        }.getOrNull()
    }

    companion object {
        const val MIN_PIN_LENGTH = 4
        const val MAX_PIN_LENGTH = 6
        private const val MAX_FAILED_ATTEMPTS = 5
        private const val LOCKOUT_DURATION_MS = 30_000L
        private const val DOC_ID = "lockConfig"
        private const val PREFS_NAME = "noteku_secure_vault"
        private const val FIELD_DELIMITER = "\u001F"
        private const val TAG = "NoteLockRepo"
    }
}
