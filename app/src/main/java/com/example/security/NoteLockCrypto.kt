package com.example.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object NoteLockCrypto {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_ITERATIONS = 100_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_LENGTH_BYTES = 16
    private const val GCM_IV_LENGTH_BYTES = 12
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val PAYLOAD_VERSION_PREFIX = "v1:"

    private val secureRandom = SecureRandom()

    fun generateSaltBase64(): String {
        val salt = ByteArray(SALT_LENGTH_BYTES)
        secureRandom.nextBytes(salt)
        return encodeBase64(salt)
    }

    fun generateVaultKey(): ByteArray {
        val key = ByteArray(KEY_LENGTH_BITS / 8)
        secureRandom.nextBytes(key)
        return key
    }

    fun hashPin(pin: String, saltBase64: String): String {
        val salt = decodeBase64(saltBase64)
        val derived = deriveKey(pin.toCharArray(), salt)
        return try {
            encodeBase64(derived)
        } finally {
            derived.fill(0)
        }
    }

    fun verifyPin(pin: String, saltBase64: String, expectedHashBase64: String): Boolean {
        val salt = runCatching { decodeBase64(saltBase64) }.getOrNull() ?: return false
        val expected = runCatching { decodeBase64(expectedHashBase64) }.getOrNull() ?: return false
        val actual = deriveKey(pin.toCharArray(), salt)
        return try {
            MessageDigest.isEqual(actual, expected)
        } finally {
            actual.fill(0)
        }
    }

    fun wrapVaultKeyWithPin(vaultKey: ByteArray, pin: String, keySaltBase64: String): String {
        val salt = decodeBase64(keySaltBase64)
        val kekBytes = deriveKey(pin.toCharArray(), salt)
        return try {
            val kek = SecretKeySpec(kekBytes, "AES")
            encryptBytesWithKey(vaultKey, kek)
        } finally {
            kekBytes.fill(0)
        }
    }

    fun unwrapVaultKeyWithPin(wrappedKeyPayload: String, pin: String, keySaltBase64: String): ByteArray {
        val salt = decodeBase64(keySaltBase64)
        val kekBytes = deriveKey(pin.toCharArray(), salt)
        return try {
            val kek = SecretKeySpec(kekBytes, "AES")
            decryptBytesWithKey(wrappedKeyPayload, kek)
        } finally {
            kekBytes.fill(0)
        }
    }

    fun encryptNoteContent(plaintext: String, vaultKey: ByteArray): String {
        val key = SecretKeySpec(vaultKey, "AES")
        return encryptBytesWithKey(plaintext.toByteArray(StandardCharsets.UTF_8), key)
    }

    fun decryptNoteContent(encryptedPayload: String, vaultKey: ByteArray): String {
        if (encryptedPayload.isEmpty()) return ""
        val key = SecretKeySpec(vaultKey, "AES")
        val plainBytes = decryptBytesWithKey(encryptedPayload, key)
        return try {
            String(plainBytes, StandardCharsets.UTF_8)
        } finally {
            plainBytes.fill(0)
        }
    }

    fun encryptWithKeystore(alias: String, data: ByteArray): String {
        val key = getOrCreateKeystoreKey(alias)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(data)
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return PAYLOAD_VERSION_PREFIX + encodeBase64(combined)
    }

    fun decryptWithKeystore(alias: String, payload: String): ByteArray {
        val key = getKeystoreKey(alias)
            ?: throw IllegalStateException("Kunci penyimpanan aman perangkat tidak ditemukan.")
        return decryptBytesWithKey(payload, key)
    }

    private fun encryptBytesWithKey(plaintext: ByteArray, secretKey: SecretKey): String {
        val iv = ByteArray(GCM_IV_LENGTH_BYTES)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext)
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return PAYLOAD_VERSION_PREFIX + encodeBase64(combined)
    }

    private fun decryptBytesWithKey(payload: String, secretKey: SecretKey): ByteArray {
        require(payload.startsWith(PAYLOAD_VERSION_PREFIX)) { "Format enkripsi tidak didukung." }
        val combined = decodeBase64(payload.removePrefix(PAYLOAD_VERSION_PREFIX))
        require(combined.size > GCM_IV_LENGTH_BYTES) { "Data terenkripsi tidak valid." }
        val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
        val ciphertext = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun deriveKey(pinChars: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pinChars, salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            pinChars.fill('\u0000')
        }
    }

    private fun getOrCreateKeystoreKey(alias: String): SecretKey {
        getKeystoreKey(alias)?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KEY_LENGTH_BITS)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun getKeystoreKey(alias: String): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(alias, null) as? SecretKey
    }

    private fun encodeBase64(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun decodeBase64(encoded: String): ByteArray =
        Base64.decode(encoded, Base64.NO_WRAP)
}
