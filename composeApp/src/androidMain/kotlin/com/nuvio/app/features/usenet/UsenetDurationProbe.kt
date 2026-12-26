package com.nuvio.app.features.usenet

import java.net.HttpURLConnection
import java.net.URL
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads only a bounded prefix of an opened local Usenet engine URL for MP4/MKV duration metadata. */
internal object UsenetDurationProbe {
    private const val PREFIX_BYTES = 2 * 1024 * 1024

    suspend fun probe(url: String?): Long? = if (url.isNullOrBlank()) null else withContext(Dispatchers.IO) {
        try {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 2_000
                readTimeout = 3_000
                setRequestProperty("Range", "bytes=0-${PREFIX_BYTES - 1}")
                setRequestProperty("Accept", "*/*")
            }
            connection.inputStream.use { input ->
                val output = ByteArrayOutputStream(PREFIX_BYTES)
                val buffer = ByteArray(16 * 1024)
                var read: Int
                while (output.size() < PREFIX_BYTES && input.read(buffer).also { read = it } >= 0) {
                    if (read == 0) break
                    output.write(buffer, 0, minOf(read, PREFIX_BYTES - output.size()))
                }
                val bytes = output.toByteArray()
                mp4Duration(bytes) ?: mkvDuration(bytes)
            }.also { connection.disconnect() }
        } catch (_: Throwable) {
            null
        }
    }

    internal fun mp4Duration(bytes: ByteArray): Long? {
        var offset = 0
        while (offset + 8 <= bytes.size) {
            val size = ((bytes[offset].toInt() and 0xff) shl 24) or
                ((bytes[offset + 1].toInt() and 0xff) shl 16) or
                ((bytes[offset + 2].toInt() and 0xff) shl 8) or
                (bytes[offset + 3].toInt() and 0xff)
            val type = String(bytes, offset + 4, 4, Charsets.US_ASCII)
            if (type == "mvhd" && size >= 32) return parseMvhd(bytes, offset)
            if (type == "moov") {
                val moovEnd = (offset + size).coerceAtMost(bytes.size).takeIf { it > offset } ?: return null
                for (candidate in offset + 8 until moovEnd - 8) {
                    if (candidate + 4 <= bytes.size &&
                        bytes[candidate + 4] == 'm'.code.toByte() &&
                        bytes[candidate + 5] == 'v'.code.toByte() &&
                        bytes[candidate + 6] == 'h'.code.toByte() &&
                        bytes[candidate + 7] == 'd'.code.toByte()
                    ) return parseMvhd(bytes, candidate)
                }
            }
            val step = if (size > 8) size else 8
            if (step <= 0) break
            offset += step
        }

        // Direct search also handles a moov/mvhd layout split from its top-level boxes.
        for (candidate in 0 until bytes.size - 8) {
            if (bytes[candidate + 4] == 'm'.code.toByte() &&
                bytes[candidate + 5] == 'v'.code.toByte() &&
                bytes[candidate + 6] == 'h'.code.toByte() &&
                bytes[candidate + 7] == 'd'.code.toByte()
            ) return parseMvhd(bytes, candidate)
        }
        return null
    }

    private fun parseMvhd(bytes: ByteArray, boxOffset: Int): Long? {
        if (boxOffset + 36 > bytes.size) return null
        val version = bytes[boxOffset + 8].toInt() and 0xff
        val timescale: Long
        val duration: Long
        if (version == 1) {
            if (boxOffset + 44 > bytes.size) return null
            timescale = u32(bytes, boxOffset + 28)
            duration = u64(bytes, boxOffset + 32)
        } else {
            timescale = u32(bytes, boxOffset + 20)
            duration = u32(bytes, boxOffset + 24)
        }
        if (timescale <= 0 || duration <= 0) return null
        return duration / timescale
    }

    internal fun mkvDuration(bytes: ByteArray): Long? {
        for (index in 0 until bytes.size - 12) {
            if (bytes[index] != 0x44.toByte() || bytes[index + 1] != 0x89.toByte()) continue
            val sizeByte = bytes[index + 2].toInt() and 0xff
            val size = ebmlSize(sizeByte)
            val valueOffset = index + 3
            val value: Double? = when (size) {
                4 -> if (valueOffset + 4 <= bytes.size) {
                    ByteBuffer.wrap(bytes, valueOffset, 4).order(ByteOrder.BIG_ENDIAN).float.toDouble()
                } else null
                8 -> if (valueOffset + 8 <= bytes.size) {
                    ByteBuffer.wrap(bytes, valueOffset, 8).order(ByteOrder.BIG_ENDIAN).double
                } else null
                else -> null
            }
            if (value != null && value.isFinite() && value > 0) return value.toLong()
        }
        return null
    }

    private fun ebmlSize(sizeByte: Int): Int =
        when (sizeByte) {
            0x88 -> 8
            0x84 -> 4
            else -> 0
        }

    private fun u32(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xff) shl 24) or
            ((bytes[offset + 1].toLong() and 0xff) shl 16) or
            ((bytes[offset + 2].toLong() and 0xff) shl 8) or
            (bytes[offset + 3].toLong() and 0xff)

    private fun u64(bytes: ByteArray, offset: Int): Long =
        (0 until 8).fold(0L) { value, index -> (value shl 8) or (bytes[offset + index].toLong() and 0xff) }
}
