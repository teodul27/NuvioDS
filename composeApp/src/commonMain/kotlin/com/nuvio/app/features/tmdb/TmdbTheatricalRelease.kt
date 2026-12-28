package com.nuvio.app.features.tmdb

import com.nuvio.app.core.time.parseIsoCalendarDate

internal data class TheatricalRelease(val region: String?, val type: Int?, val date: String?)

internal fun selectTheatricalDate(releases: List<TheatricalRelease>, preferredRegions: List<String>): String? {
    val dates = releases.mapNotNull { release ->
        if (release.type != 2 && release.type != 3) return@mapNotNull null
        val date = parseIsoCalendarDate(release.date?.take(10)) ?: return@mapNotNull null
        release.region?.uppercase() to date
    }
    for (region in preferredRegions) {
        dates.filter { it.first == region.uppercase() }.minOfOrNull { it.second }?.let { return it }
    }
    return dates.minOfOrNull { it.second }
}
