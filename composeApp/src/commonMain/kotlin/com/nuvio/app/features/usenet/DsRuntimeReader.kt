package com.nuvio.app.features.usenet

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

// Stores probed per-release durations while the app process is running.
internal object DsRuntimeReader {
    private const val MAX_CACHED_DURATIONS = 128
    private val durationLock = SynchronizedObject()
    private val fileDurations = LinkedHashMap<String, Long>()
    private val _durationChanges = MutableStateFlow(0)
    val durationChanges: StateFlow<Int> = _durationChanges.asStateFlow()
    fun rememberDuration(releaseTitle: String?, durationSeconds: Long) {
        val key = releaseTitle.durationKey() ?: return
        if (durationSeconds <= 0) return
        val changed = synchronized(durationLock) {
            if (fileDurations[key] == durationSeconds) {
                false
            } else {
                fileDurations.remove(key)
                fileDurations[key] = durationSeconds
                while (fileDurations.size > MAX_CACHED_DURATIONS) {
                    fileDurations.remove(fileDurations.keys.first())
                }
                true
            }
        }
        if (changed) _durationChanges.update { it + 1 }
    }

    fun fileDurationSeconds(releaseTitle: String?): Long? {
        val key = releaseTitle.durationKey() ?: return null
        return synchronized(durationLock) { fileDurations[key] }
    }

    private fun String?.durationKey(): String? =
        this?.trim()?.takeIf { it.isNotEmpty() }?.lowercase()
}
