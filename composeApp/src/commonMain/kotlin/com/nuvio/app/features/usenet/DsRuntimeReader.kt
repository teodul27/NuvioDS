package com.nuvio.app.features.usenet

// Nuvio DS patch (v9): exposes the runtime of the content currently
// shown on the streams screen as stream.duration for built-in Usenet
// results. Remembers only ids; computes on demand from the already
// loaded metadata. Everything guarded — never breaks stream loading.
internal object DsRuntimeReader {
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
