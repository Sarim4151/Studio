package com.sarim.studio.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Abstraction over encrypted on-device credential storage for testability and provider decoupling. */
interface SecureKeyVault {
    fun put(provider: String, value: String)
    fun get(provider: String): String?
    fun remove(provider: String) = put(provider, "")
    fun hasKey(provider: String): Boolean = !get(provider).isNullOrBlank()
}

/** Encrypts AI and stock-provider API keys with a non-exportable Android Keystore AES-256-GCM key. */
class AssetApiKeyStore(context: Context) : SecureKeyVault {
    private val preferences = context.applicationContext
        .getSharedPreferences("asset_provider_credentials", Context.MODE_PRIVATE)
    private val alias = "studio_asset_provider_credentials_v1"

    @Synchronized
    override fun put(provider: String, value: String) {
        require(provider in SUPPORTED) { "Unsupported API-key provider" }
        if (value.isBlank()) {
            preferences.edit().remove(provider).apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.trim().toByteArray(Charsets.UTF_8))
        preferences.edit().putString(provider, Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)).apply()
    }

    @Synchronized
    override fun get(provider: String): String? {
        require(provider in SUPPORTED) { "Unsupported API-key provider" }
        val packed = preferences.getString(provider, null)?.let {
            runCatching { Base64.decode(it, Base64.NO_WRAP) }.getOrNull()
        } ?: return null
        if (packed.size <= 12) return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, packed.copyOfRange(0, 12)))
            cipher.doFinal(packed.copyOfRange(12, packed.size)).toString(Charsets.UTF_8)
        }.getOrNull()
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        private val SUPPORTED = setOf("Gemini", "Pexels", "Pixabay", "Freesound", "CustomLLM", "CustomTTS")

        /** Masks an API key for UI display without exposing the full credential. */
        fun maskKey(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return "Not configured"
            if (trimmed.length < 12) return "••••••••"
            return "${trimmed.take(4)}••••••••${trimmed.takeLast(4)}"
        }
    }
}
