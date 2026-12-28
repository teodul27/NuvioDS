package com.nuvio.app.features.usenet

import kotlin.math.roundToLong

/** Reads container duration metadata from a bounded prefix of an MKV or MP4 file. */
internal object UsenetVideoDurationParser {
    fun parse(prefix: ByteArray): Long? = parseMatroska(prefix) ?: parseMp4(prefix)

    private fun parseMatroska(bytes: ByteArray): Long? {
        val ebmlId = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())
        val segmentId = byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67)
        val infoId = byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66)
        val ebmlStart = find(bytes, ebmlId)?.takeIf { it <= 16 } ?: return null
        val segmentStart = find(bytes, segmentId, ebmlStart + ebmlId.size) ?: return null
        val (_, segmentData) = readEbmlSize(bytes, segmentStart + segmentId.size) ?: return null
        val infoStart = find(bytes, infoId, segmentData) ?: return null
        val (infoSize, infoData) = readEbmlSize(bytes, infoStart + infoId.size) ?: return null
        val infoEnd = minOf(infoData + infoSize, bytes.size)
        if (infoData >= infoEnd) return null
        val durationId = byteArrayOf(0x44, 0x89.toByte())
        var scale = 1_000_000L
        find(bytes, byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), infoData, infoEnd)?.let { id ->
            readEbmlSize(bytes, id + 3)?.let { (size, dataOffset) ->
                if (size in 1..8 && dataOffset + size <= infoEnd) {
                    scale = readUnsigned(bytes, dataOffset, size) ?: scale
                }
            }
        }
        val id = find(bytes, durationId, infoData, infoEnd) ?: return null
        val (size, dataOffset) = readEbmlSize(bytes, id + durationId.size) ?: return null
        if ((size != 4 && size != 8) || dataOffset + size > infoEnd) return null
        val value = if (size == 4) {
            Float.fromBits(readUnsigned(bytes, dataOffset, 4)?.toInt() ?: return null).toDouble()
        } else {
            Double.fromBits(readUnsigned(bytes, dataOffset, 8) ?: return null)
        }
        return seconds(value * scale / 1_000_000_000.0)
    }

    private fun parseMp4(bytes: ByteArray): Long? {
        val type = byteArrayOf('m'.code.toByte(), 'v'.code.toByte(), 'h'.code.toByte(), 'd'.code.toByte())
        var offset = find(bytes, type)
        while (offset != null) {
            val payload = offset + type.size
            if (payload + 20 <= bytes.size) {
                val version = bytes[payload].toInt() and 0xFF
                val (timescaleOffset, durationOffset, minimumSize) = when (version) {
                    0 -> Triple(payload + 12, payload + 16, 20)
                    1 -> Triple(payload + 20, payload + 24, 32)
                    else -> Triple(-1, -1, Int.MAX_VALUE)
                }
                val boxStart = offset - 4
                val boxSize = if (boxStart >= 0) readUnsigned(bytes, boxStart, 4) else null
                if (timescaleOffset >= 0 && boxSize != null && boxSize >= minimumSize &&
                    boxStart + boxSize <= bytes.size &&
                    durationOffset + (if (version == 1) 8 else 4) <= bytes.size
                ) {
                    val timescale = readUnsigned(bytes, timescaleOffset, 4) ?: 0L
                    val duration = readUnsigned(bytes, durationOffset, if (version == 1) 8 else 4) ?: 0L
                    if (timescale > 0) return seconds(duration.toDouble() / timescale)
                }
            }
            offset = find(bytes, type, offset + 1)
        }
        return null
    }

    private fun seconds(value: Double): Long? =
        value.takeIf { it.isFinite() && it > 0.0 && it <= MAX_DURATION_SECONDS }
            ?.roundToLong()
            ?.takeIf { it > 0 }

    private fun readEbmlSize(bytes: ByteArray, offset: Int): Pair<Int, Int>? {
        val first = bytes.getOrNull(offset)?.toInt()?.and(0xFF) ?: return null
        if (first == 0) return null
        val length = (1..8).firstOrNull { first and (0x80 shr (it - 1)) != 0 } ?: return null
        if (offset + length > bytes.size) return null
        var size = (first and ((0x80 shr (length - 1)) - 1)).toLong()
        for (index in 1 until length) {
            size = (size shl 8) or (bytes[offset + index].toLong() and 0xFF)
        }
        if (size > Int.MAX_VALUE) return null
        return size.toInt() to (offset + length)
    }

    private fun readUnsigned(bytes: ByteArray, offset: Int, length: Int): Long? {
        if (length !in 1..8 || offset < 0 || offset + length > bytes.size) return null
        var value = 0L
        repeat(length) { index ->
            value = (value shl 8) or (bytes[offset + index].toLong() and 0xFF)
        }
        return value.takeIf { it >= 0 }
    }

    private fun find(bytes: ByteArray, needle: ByteArray, start: Int = 0, end: Int = bytes.size): Int? {
        if (needle.isEmpty() || start < 0 || end > bytes.size || start + needle.size > end) return null
        for (index in start..end - needle.size) {
            if (needle.indices.all { bytes[index + it] == needle[it] }) return index
        }
        return null
    }

    private const val MAX_DURATION_SECONDS = 7 * 24 * 60 * 60.0
}
