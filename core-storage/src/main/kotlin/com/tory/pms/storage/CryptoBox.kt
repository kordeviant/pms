package com.tory.pms.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Backward-compatible Envelope Encryption:
 * - A hardware-backed Android Keystore master key (KEK) wraps ONE random 256-bit software DEK once.
 * - All promo rows are encrypted/decrypted using the in-memory DEK (AES-256-GCM, random 12-byte IV),
 *   avoiding per-row Keystore IPC latency (~20x faster on 27k-SMS initial scan).
 * - Legacy unprefixed ciphertexts encrypted directly with the KEK remain readable transparently.
 */
object CryptoBox {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "com.tory.pms.promo_db_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12
    private const val DEK_BYTES = 32
    private const val ENV_PREFIX = "env1:"
    private const val DEK_PREFS = "pms_crypto_meta"
    private const val KEY_WRAPPED_DEK = "wrapped_dek_v1"

    @Volatile
    private var cachedDek: SecretKey? = null

    fun init(context: Context) {
        if (cachedDek != null) return
        synchronized(this) {
            if (cachedDek != null) return
            val prefs = context.applicationContext.getSharedPreferences(DEK_PREFS, Context.MODE_PRIVATE)
            val wrapped = prefs.getString(KEY_WRAPPED_DEK, null)
            cachedDek = if (wrapped != null) {
                runCatching {
                    val raw = decryptWithKey(getOrCreateMasterKey(), wrapped)
                    SecretKeySpec(raw, "AES")
                }.getOrNull()
            } else {
                null
            }
            if (cachedDek == null) {
                val rawDek = ByteArray(DEK_BYTES).also { SecureRandom().nextBytes(it) }
                val wrappedB64 = encryptWithKey(getOrCreateMasterKey(), rawDek)
                prefs.edit().putString(KEY_WRAPPED_DEK, wrappedB64).apply()
                cachedDek = SecretKeySpec(rawDek, "AES")
            }
        }
    }

    @Synchronized
    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun encrypt(plaintext: String): String {
        val key = cachedDek ?: getOrCreateMasterKey()
        val encoded = encryptWithKey(key, plaintext.toByteArray(Charsets.UTF_8))
        return if (cachedDek != null) ENV_PREFIX + encoded else encoded
    }

    fun decrypt(encoded: String): String {
        val plainBytes = if (encoded.startsWith(ENV_PREFIX)) {
            val dek = cachedDek ?: error("CryptoBox.init(context) must be called before decrypting envelope data")
            decryptWithKey(dek, encoded.removePrefix(ENV_PREFIX))
        } else {
            // Legacy rows encrypted directly with Android Keystore master key
            decryptWithKey(getOrCreateMasterKey(), encoded)
        }
        return String(plainBytes, Charsets.UTF_8)
    }

    private fun encryptWithKey(key: SecretKey, plainBytes: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plainBytes)
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decryptWithKey(key: SecretKey, encoded: String): ByteArray {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > IV_BYTES) { "Invalid encrypted payload" }
        val iv = combined.copyOfRange(0, IV_BYTES)
        val ciphertext = combined.copyOfRange(IV_BYTES, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }
}
