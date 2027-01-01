package com.nuvio.app.features.player

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.nuvio.app.core.storage.ProfileScopedKey
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal actual object AiSubtitleCredentialStorage {
    private const val PREFERENCES_NAME = "nuvio_ai_subtitle_credentials"
    private const val KEY = "gemini_api_key"
    private const val GROQ_KEY = "groq_api_key"
    private const val KEY_ALIAS = "nuvio.ai-subtitles.credentials.v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    }

    actual fun loadGeminiApiKey(): String? = loadEncrypted(KEY)

    actual fun saveGeminiApiKey(value: String?) {
        saveEncrypted(KEY, value)
    }

    actual fun loadGroqApiKey(): String? = loadEncrypted(GROQ_KEY)

    actual fun saveGroqApiKey(value: String?) {
        saveEncrypted(GROQ_KEY, value)
    }

    private fun loadEncrypted(key: String): String? {
        val stored = (preferences ?: error("AI subtitle credential storage is not initialized"))
            .getString(ProfileScopedKey.of(key), null)
            ?: return null
        val separator = stored.indexOf('.')
        require(separator > 0 && separator < stored.lastIndex) { "Invalid encrypted AI API key" }
        val iv = Base64.decode(stored.substring(0, separator), Base64.NO_WRAP)
        val ciphertext = Base64.decode(stored.substring(separator + 1), Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext).decodeToString()
    }

    private fun saveEncrypted(key: String, value: String?) {
        val editor = (preferences ?: error("AI subtitle credential storage is not initialized")).edit()
        val scopedKey = ProfileScopedKey.of(key)
        if (value.isNullOrBlank()) {
            editor.remove(scopedKey).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = "${cipher.iv.toBase64()}.${cipher.doFinal(value.encodeToByteArray()).toBase64()}"
        editor.putString(scopedKey, encrypted).apply()
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    private fun ByteArray.toBase64(): String = Base64.encodeToString(this, Base64.NO_WRAP)
}
