package com.nuvio.app.features.usenet

import kotlinx.atomicfu.locks.SynchronizedObject

/**
 * Process-local cache for durations obtained from an opened Usenet stream.
 * Keys are NZB identity plus title, so separate releases of the same upload do not share a result.
 */
internal object UsenetDurationCache {
    private val lock = SynchronizedObject()
    private val durations = mutableMapOf<String, Long>()

    fun put(nzbUrl: String?, title: String?, durationSeconds: Long?) {
        if (durationSeconds == null || durationSeconds <= 0) return
        val key = key(nzbUrl, title) ?: return
        synchronized(lock) { durations[key] = durationSeconds }
    }

    fun get(nzbUrl: String?, title: String?): Long? {
        val key = key(nzbUrl, title) ?: return null
        return synchronized(lock) { durations[key]?.takeIf { it > 0 } }
    }

    fun clearForTest() = synchronized(lock) { durations.clear() }

    private fun key(nzbUrl: String?, title: String?): String? {
        val nzb = nzbUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val name = title?.trim()?.takeIf { it.isNotEmpty() } ?: ""
        return "$nzb\u0000$name"
    }
}
