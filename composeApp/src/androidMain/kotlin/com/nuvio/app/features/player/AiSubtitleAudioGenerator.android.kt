@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.content.Context
import android.net.Uri
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import com.nuvio.app.features.addons.AddonHttpClientProvider
import com.nuvio.app.features.audiosync.AudioSyncDecoder
import com.nuvio.app.features.audiosync.AudioSyncExtractorsFactory
import com.nuvio.app.features.audiosync.AudioSampleSink
import com.nuvio.app.features.audiosync.AudioSpotSampler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

internal actual object AiSubtitleAudioGenerator {
    private var appContext: Context? = null
    private val json = Json { ignoreUnknownKeys = true }

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    actual suspend fun generate(
        sourceUrl: String,
        headers: Map<String, String>,
        startMs: Long,
        durationMs: Long,
        groqApiKey: String,
        language: String?,
    ): String = withContext(Dispatchers.IO) {
        val context = appContext ?: error("AI subtitle audio generator is not initialized")
        val capture = PcmCapture()
        val httpFactory = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(headers.filterKeys { !it.equals("Range", ignoreCase = true) })
            .setAllowCrossProtocolRedirects(true)
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val extractorFactory = DefaultExtractorsFactory()
        val decoders = ArrayList<AudioSyncDecoder>()
        val newWorker = {
            val decoder = AudioSyncDecoder(
                analyzer = null,
                liveAnalyzer = null,
                allowVendorDecoders = false,
                pcmSink = capture::add,
            )
            decoders += decoder
            val sink = object : AudioSampleSink {
                override fun wantsSamples(format: androidx.media3.common.Format): Boolean =
                    format.sampleMimeType?.startsWith("audio/") == true

                override fun onSample(
                    format: androidx.media3.common.Format,
                    timeUs: Long,
                    data: ByteArray,
                    offset: Int,
                    size: Int,
                ) {
                    decoder.offer(format, timeUs, data, offset, size)
                }

                override fun onDiscontinuity() = decoder.discontinuity()
            }
            AudioSyncExtractorsFactory(extractorFactory, sink)
        }

        val sampler = AudioSpotSampler(
            uri = Uri.parse(sourceUrl),
            dataSourceFactory = dataSourceFactory,
            targetBytes = 25 * 1024 * 1024L,
            maxBytes = 25 * 1024 * 1024L,
            minSpotMs = 5_000L,
        )
        val result = sampler.run(
            spotsMs = listOf(startMs.coerceAtLeast(0L)),
            spotMs = durationMs.coerceIn(10_000L, 60_000L),
            maxWorkers = 1,
            newWorker = newWorker,
            mayAddConnection = { false },
            isCancelled = { false },
            onSpot = { _, _ -> },
        )
        decoders.forEach { it.awaitDrained(30_000L) }
        decoders.forEach(AudioSyncDecoder::release)
        val wav = capture.toWav()
        if (result.failure != null) error(result.failure)
        if (wav.isEmpty()) error("Could not capture audio from this stream.")
        transcribe(wav, groqApiKey, language)
    }

    private fun transcribe(wav: ByteArray, apiKey: String, language: String?): String {
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                "nuvio-audio.wav",
                wav.toRequestBody("audio/wav".toMediaType()),
            )
            .addFormDataPart("model", "whisper-large-v3-turbo")
            .addFormDataPart("response_format", "verbose_json")
            .addFormDataPart("timestamp_granularities[]", "segment")
        language?.takeIf(String::isNotBlank)?.let { multipart.addFormDataPart("language", it) }

        val request = Request.Builder()
            .url("https://api.groq.com/openai/v1/audio/transcriptions")
            .header("Authorization", "Bearer $apiKey")
            .post(multipart.build())
            .build()

        AddonHttpClientProvider.get().newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("Groq error ${response.code}: ${body.take(300)}")
            }
            return parseVerboseJson(body)
        }
    }

    private fun parseVerboseJson(body: String): String {
        val root = json.parseToJsonElement(body).jsonObject
        val segments = root["segments"]?.jsonArray
            ?: throw IllegalStateException("Groq did not return transcript segments")
        val cues = segments.mapIndexed { index, element ->
            val segment = element.jsonObject
            val start = segment["start"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0
            val end = segment["end"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: (start + 1.0)
            val text = segment["text"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (text.isBlank()) null else
                "${index + 1}\n${start.toSrtTimestamp()} --> ${end.toSrtTimestamp()}\n$text"
        }.filterNotNull()
        if (cues.isEmpty()) throw IllegalStateException("Groq did not recognize speech")
        return cues.joinToString("\n\n", postfix = "\n")
    }

    private fun Double.toSrtTimestamp(): String {
        val millis = (this * 1000.0).roundToInt().coerceAtLeast(0)
        val hours = millis / 3_600_000
        val minutes = millis / 60_000 % 60
        val seconds = millis / 1_000 % 60
        val remainder = millis % 1_000
        return "${hours.pad()}:${minutes.pad()}:${seconds.pad()},${remainder.pad(3)}"
    }

    private fun Int.pad(length: Int = 2): String = toString().padStart(length, '0')

    private class PcmCapture {
        private val lock = Any()
        private val blocks = java.util.TreeMap<Long, MutableList<Float>>()

        fun add(mono: FloatArray, frames: Int, sampleRate: Int, mediaTimeUs: Long) {
            val resampled = resample(mono, frames, sampleRate, 16_000)
            synchronized(lock) {
                val startFrame = (mediaTimeUs * 16_000L / 1_000_000L).coerceAtLeast(0L)
                blocks.getOrPut(startFrame) { ArrayList() }.addAll(resampled.toList())
            }
        }

        fun toWav(): ByteArray {
            val samples = synchronized(lock) {
                val result = ArrayList<Float>()
                var resultEnd = 0L
                for ((startFrame, block) in blocks) {
                    val gap = (startFrame - resultEnd).coerceAtLeast(0L).coerceAtMost(16_000L)
                    repeat(gap.toInt()) { result.add(0f) }
                    result.addAll(block)
                    resultEnd = startFrame + block.size
                }
                result
            }
            if (samples.isEmpty()) return ByteArray(0)
            val output = ByteArrayOutputStream(44 + samples.size * 2)
            val dataSize = samples.size * 2
            val buffer = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            buffer.put("RIFF".toByteArray())
            buffer.putInt(36 + dataSize)
            buffer.put("WAVE".toByteArray())
            buffer.put("fmt ".toByteArray())
            buffer.putInt(16)
            buffer.putShort(1)
            buffer.putShort(1)
            buffer.putInt(16_000)
            buffer.putInt(32_000)
            buffer.putShort(2)
            buffer.putShort(16)
            buffer.put("data".toByteArray())
            buffer.putInt(dataSize)
            output.write(buffer.array())
            val pcm = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
            samples.forEach { sample ->
                pcm.putShort((sample.coerceIn(-1f, 1f) * Short.MAX_VALUE).roundToInt().toShort())
            }
            output.write(pcm.array())
            return output.toByteArray()
        }

        private fun resample(
            mono: FloatArray,
            frames: Int,
            sourceRate: Int,
            targetRate: Int,
        ): FloatArray {
            if (sourceRate == targetRate) return mono.copyOf(frames)
            val resultSize = ((frames.toLong() * targetRate) / sourceRate).toInt().coerceAtLeast(0)
            val result = FloatArray(resultSize)
            for (index in result.indices) {
                val sourceIndex = index.toDouble() * sourceRate / targetRate
                val left = sourceIndex.toInt().coerceIn(0, frames - 1)
                val right = (left + 1).coerceAtMost(frames - 1)
                val fraction = (sourceIndex - left).toFloat()
                result[index] = mono[left] * (1f - fraction) + mono[right] * fraction
            }
            return result
        }
    }
}
