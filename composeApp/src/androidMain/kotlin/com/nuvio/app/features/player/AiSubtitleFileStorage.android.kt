package com.nuvio.app.features.player

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal actual object AiSubtitleFileStorage {
    private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    actual suspend fun save(fileName: String, contents: String): String = withContext(Dispatchers.IO) {
        val context = appContext ?: error("AI subtitle file storage is not initialized")
        val directory = File(context.cacheDir, "ai-subtitles")
        check(directory.exists() || directory.mkdirs()) { "Unable to create AI subtitle cache" }
        val file = File(directory, fileName)
        file.writeText(contents, Charsets.UTF_8)
        file.toURI().toString()
    }
}
