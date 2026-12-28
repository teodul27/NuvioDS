package com.nuvio.app.features.usenet

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Reads only the first bounded HTTP range from the local engine proxy. */
internal object UsenetVideoDurationProbe {
    private const val MAX_PREFIX_BYTES = 4 * 1024 * 1024

    fun probe(url: String): Long? {
        if (!UsenetEngineUrls.isSession(url)) return null
        val connection = URL(url).openConnection() as? HttpURLConnection ?: return null
        return try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("Range", "bytes=0-${MAX_PREFIX_BYTES - 1}")
            connection.connect()
            if (connection.responseCode !in 200..206) return null
            val prefix = ByteArrayOutputStream(MAX_PREFIX_BYTES)
            connection.inputStream.use { input ->
                val buffer = ByteArray(16 * 1024)
                while (prefix.size() < MAX_PREFIX_BYTES) {
                    val read = input.read(buffer, 0, minOf(buffer.size, MAX_PREFIX_BYTES - prefix.size()))
                    if (read < 0) break
                    if (read == 0) continue
                    prefix.write(buffer, 0, read)
                }
            }
            UsenetVideoDurationParser.parse(prefix.toByteArray())
        } catch (_: IOException) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private const val CONNECT_TIMEOUT_MS = 1_500
    private const val READ_TIMEOUT_MS = 4_000
}
