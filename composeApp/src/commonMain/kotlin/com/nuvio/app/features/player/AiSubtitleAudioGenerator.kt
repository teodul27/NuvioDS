package com.nuvio.app.features.player

internal expect object AiSubtitleAudioGenerator {
    suspend fun generate(
        sourceUrl: String,
        headers: Map<String, String>,
        startMs: Long,
        durationMs: Long,
        groqApiKey: String,
        language: String?,
    ): String
}
