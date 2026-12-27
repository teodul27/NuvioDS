package com.nuvio.app.features.usenet

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

// Uses probed per-release durations first and the currently loaded title metadata as fallback.
internal object DsRuntimeReader {
    private const val MAX_CACHED_DURATIONS = 128
    private val durationLock = SynchronizedObject()
    private val fileDurations = LinkedHashMap<String, Long>()
    private val _durationChanges = MutableStateFlow(0)
    val durationChanges: StateFlow<Int> = _durationChanges.asStateFlow()
    private var videoId: String? = null
    private var season: Int? = null
    private var episode: Int? = null

    fun note(videoId: String?, season: Int?, episode: Int?) {
        try {
            this.videoId = videoId
            this.season = season
            this.episode = episode
        } catch (t: Throwable) {
            // Nuvio DS patch: ignore.
        }
    }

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

    fun runtimeSeconds(): Long? = try {
        val meta = com.nuvio.app.features.details.MetaDetailsRepository.uiState.value.meta
            ?: return null
        var mins: Int? = null
        if (season != null && episode != null) {
            mins = meta.videos.firstOrNull { it.season == season && it.episode == episode }?.runtime
        }
        if (mins == null) {
            val parts = videoId?.split(":")
            if (parts != null && parts.size >= 3) {
                val s = parts[parts.size - 2].toIntOrNull()
                val e = parts[parts.size - 1].toIntOrNull()
                if (s != null && e != null) {
                    mins = meta.videos.firstOrNull { it.season == s && it.episode == e }?.runtime
                }
            }
        }
        if (mins == null) mins = parseMinutes(meta.runtime)
        val m = mins ?: return null
        if (m > 0) m.toLong() * 60L else null
    } catch (t: Throwable) {
        null
    }

    private fun String?.durationKey(): String? =
        this?.trim()?.takeIf { it.isNotEmpty() }?.lowercase()

    // Tolerant parser: handles "2h 13m", "2h13m", "133", "133 min", "2:13".
    private fun parseMinutes(value: String?): Int? {
        if (value.isNullOrBlank()) return null
        val t = value.trim().lowercase()
        t.toIntOrNull()?.let { return it.takeIf { m -> m > 0 } }
        var hours = 0
        var minutes = 0
        var colonFirst: Int? = null
        var hadColon = false
        var number = StringBuilder()
        for (ch in t) {
            if (ch.isDigit()) {
                number.append(ch)
                continue
            }
            if (ch == ':' && colonFirst == null) {
                colonFirst = number.toString().toIntOrNull()
                number = StringBuilder()
                hadColon = true
                continue
            }
            if (!number.isEmpty()) {
                val n = number.toString().toIntOrNull() ?: 0
                when (ch) {
                    'h' -> hours = n
                    'm' -> if (!hadColon) minutes = n
                    else -> if (!hadColon && minutes == 0) minutes = n
                }
                number = StringBuilder()
            }
        }
        if (!number.isEmpty()) {
            val n = number.toString().toIntOrNull() ?: 0
            if (hadColon) minutes = n
            else if (minutes == 0 && hours == 0) minutes = n
        }
        val total = when {
            colonFirst != null -> colonFirst * 60 + minutes
            hours > 0 || minutes > 0 -> hours * 60 + minutes
            else -> 0
        }
        return total.takeIf { it > 0 }
    }
}
