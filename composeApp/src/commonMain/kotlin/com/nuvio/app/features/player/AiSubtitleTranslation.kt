package com.nuvio.app.features.player

import com.nuvio.app.features.addons.httpPostJsonWithHeaders
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonPrimitive

internal object AiSubtitleTranslation {
    private const val GEMINI_URL =
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent"
    private const val CUES_PER_REQUEST = 80
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun translate(
        cues: List<SubtitleSyncCue>,
        targetLanguage: String,
        targetLanguageName: String,
        apiKey: String,
    ): String {
        require(cues.isNotEmpty()) { "Subtitle has no translatable cues" }
        val translated = ArrayList<String>(cues.size)
        for (start in cues.indices step CUES_PER_REQUEST) {
            val chunk = cues.subList(start, minOf(start + CUES_PER_REQUEST, cues.size))
            if (start > 0) delay(4_100)
            translated += translateChunk(chunk.map { it.text }, targetLanguage, targetLanguageName, apiKey)
        }
        check(translated.size == cues.size) { "AI returned an incomplete subtitle translation" }
        return buildTranslatedSrt(cues, translated)
    }

    internal fun buildTranslatedSrt(cues: List<SubtitleSyncCue>, translated: List<String>): String {
        require(cues.size == translated.size && translated.all(String::isNotBlank)) {
            "AI returned an invalid subtitle translation"
        }
        return cues.mapIndexed { index, cue ->
            "${index + 1}\n${cue.startTimeMs.toSrtTimestamp()} --> ${cue.endTimeMs.toSrtTimestamp()}\n${translated[index]}"
        }.joinToString(separator = "\n\n", postfix = "\n")
    }

    private suspend fun translateChunk(
        texts: List<String>,
        targetLanguage: String,
        targetLanguageName: String,
        apiKey: String,
    ): List<String> {
        val input = buildJsonArray { texts.forEach { text -> add(JsonPrimitive(text)) } }
        val prompt = buildString {
            append("Translate each subtitle text entry to ")
            append(targetLanguageName)
            append(" (")
            append(targetLanguage)
            append("). Return only a JSON array of strings, with exactly ")
            append(texts.size)
            append(" entries in the same order. Preserve newlines and any markup tags. ")
            append("Do not add explanations or change names, numbers, or meaning.\n")
            append(input)
        }
        val request = buildJsonObject {
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put(
                                "parts",
                                buildJsonArray { add(buildJsonObject { put("text", prompt) }) },
                            )
                        },
                    )
                },
            )
            put("generationConfig", buildJsonObject { put("responseMimeType", "application/json") })
        }
        val response = httpPostJsonWithHeaders(
            url = GEMINI_URL,
            body = request.toString(),
            headers = mapOf("x-goog-api-key" to apiKey),
        )
        val responseText = json.parseToJsonElement(response)
            .jsonObject["candidates"]
            ?.jsonArray
            ?.firstOrNull()
            ?.jsonObject
            ?.get("content")
            ?.jsonObject
            ?.get("parts")
            ?.jsonArray
            ?.firstOrNull()
            ?.jsonObject
            ?.get("text")
            ?.jsonPrimitive
            ?.content
            ?: error("Gemini did not return a subtitle translation")
        val result = json.parseToJsonElement(responseText).jsonArray.map { it.jsonPrimitive.content }
        check(result.size == texts.size && result.all(String::isNotBlank)) {
            "Gemini returned an invalid subtitle translation"
        }
        return result
    }
}

private fun Long.toSrtTimestamp(): String {
    val value = coerceAtLeast(0L)
    val hours = value / 3_600_000L
    val minutes = value / 60_000L % 60L
    val seconds = value / 1_000L % 60L
    val millis = value % 1_000L
    return "${hours.toString().padStart(2, '0')}:" +
        "${minutes.toString().padStart(2, '0')}:" +
        "${seconds.toString().padStart(2, '0')}," +
        millis.toString().padStart(3, '0')
}
