package com.nuvio.app.features.player

internal expect object AiSubtitleCredentialStorage {
    fun loadGeminiApiKey(): String?
    fun saveGeminiApiKey(value: String?)
    fun loadGroqApiKey(): String?
    fun saveGroqApiKey(value: String?)
}

object AiSubtitleSettingsRepository {
    fun geminiApiKey(): String? = AiSubtitleCredentialStorage.loadGeminiApiKey()

    fun setGeminiApiKey(value: String) {
        AiSubtitleCredentialStorage.saveGeminiApiKey(value.trim().ifBlank { null })
    }

    fun groqApiKey(): String? = AiSubtitleCredentialStorage.loadGroqApiKey()

    fun setGroqApiKey(value: String) {
        AiSubtitleCredentialStorage.saveGroqApiKey(value.trim().ifBlank { null })
    }
}
