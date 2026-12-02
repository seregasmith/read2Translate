package com.smith.read2translate

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class EncryptedTranslationKeyStore(
    context: Context,
    preferencesName: String,
    private val keyAlias: String,
) {
    private val preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)

    fun savedSetting(): String? = synchronized(lock) {
        if (!preferences.contains(CIPHERTEXT)) null else readSetting()
    }

    fun load(): StoredTranslationKey? = synchronized(lock) {
        val encrypted = preferences.getString(CIPHERTEXT, null) ?: return@synchronized null
        val setting = readSetting()
        val iv = Base64.getDecoder().decode(checkNotNull(preferences.getString(IV, null)))
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, checkNotNull(readKey(keyStore())), GCMParameterSpec(128, iv))
        cipher.updateAAD(setting.toByteArray(Charsets.UTF_8))
        val decoded = cipher.doFinal(Base64.getDecoder().decode(encrypted))
        try {
            StoredTranslationKey(decoded.toString(Charsets.UTF_8), setting)
        } finally {
            decoded.fill(0)
        }
    }

    fun save(key: String, setting: String) = synchronized(lock) {
        require(validKey(key))
        val cipher = Cipher.getInstance(CIPHER)
        val store = keyStore()
        cipher.init(Cipher.ENCRYPT_MODE, readKey(store) ?: generateKey())
        cipher.updateAAD(setting.toByteArray(Charsets.UTF_8))
        val plain = key.toByteArray(Charsets.UTF_8)
        val encoded = try {
            Base64.getEncoder().encodeToString(cipher.doFinal(plain))
        } finally {
            plain.fill(0)
        }

        check(preferences.edit()
            .putString(CIPHERTEXT, encoded)
            .putString(IV, Base64.getEncoder().encodeToString(cipher.iv))
            .putString(SETTING, setting)
            .commit())
    }

    fun remove() = synchronized(lock) {
        check(preferences.edit().clear().commit())
    }

    private fun readSetting(): String = checkNotNull(preferences.getString(SETTING, null))

    private fun keyStore() = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun readKey(store: KeyStore) = store.getKey(keyAlias, null) as? SecretKey

    private fun generateKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
        init(KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build())
        generateKey()
    }

    companion object {
        private val lock = Any()
        private const val KEYSTORE = "AndroidKeyStore"
        private const val CIPHER = "AES/GCM/NoPadding"
        private const val CIPHERTEXT = "encrypted_api_key"
        private const val IV = "key_iv"
        private const val SETTING = "plan"

        fun validKey(value: String): Boolean =
            value.length in 1..512 && value.all { it in '!'..'~' }
    }
}

internal class StoredTranslationKey(val key: String, val setting: String)
