package com.nuvio.app.features.player

internal expect object AiSubtitleFileStorage {
    suspend fun save(fileName: String, contents: String): String
}
