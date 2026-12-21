package com.example.core

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts user-supplied credentials (for optional custom cloud AI providers or search backend)
 * with an AES-256-GCM key stored in the Android Keystore. No secrets are ever hardcoded.
 */
object SecureKeyStore {
    private const val TAG = "SecureKeyStore"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "myai_user_credentials_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH = 128
    private const val SEPARATOR = ":"

    private fun getOrCreateKey(): SecretKey? = runCatching {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return@runCatching existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        generator.generateKey()
    }.onFailure {
        Log.e(TAG, "Android Keystore unavailable", it)
    }.getOrNull()

    fun encrypt(plainText: String): String? {
        if (plainText.isBlank()) return ""
        val key = getOrCreateKey() ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val dataB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
            "$ivB64$SEPARATOR$dataB64"
        }.onFailure {
            Log.e(TAG, "Encryption failed", it)
        }.getOrNull()
    }

    fun decrypt(cipherText: String): String {
        if (cipherText.isBlank()) return ""
        val parts = cipherText.split(SEPARATOR)
        if (parts.size != 2) return ""
        val key = getOrCreateKey() ?: return ""
        return runCatching {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val data = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH, iv)
            cipher.init(Cipher.DECRYPT_MODE, key, spec)
            String(cipher.doFinal(data), StandardCharsets.UTF_8)
        }.onFailure {
            Log.e(TAG, "Decryption failed", it)
        }.getOrDefault("")
    }

    fun maskKey(plainText: String): String {
        if (plainText.isBlank()) return ""
        return if (plainText.length <= 8) "••••••••"
        else "${plainText.take(4)}••••${plainText.takeLast(4)}"
    }
}
