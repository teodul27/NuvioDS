package com.nuvio.app.features.player

internal actual object AiSubtitleAudioGenerator {
    actual suspend fun generate(
        sourceUrl: String,
        headers: Map<String, String>,
        startMs: Long,
        durationMs: Long,
        groqApiKey: String,
        language: String?,
    ): String = throw UnsupportedOperationException(
        "Groq audio subtitle generation is currently available on Android.",
    )
}
