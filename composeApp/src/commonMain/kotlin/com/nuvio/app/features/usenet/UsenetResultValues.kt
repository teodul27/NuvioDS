package com.nuvio.app.features.usenet

import com.nuvio.app.features.debrid.DebridTemplateBytes
import com.nuvio.app.features.streams.epochMs

/**
 * The fields a built-in result gives the stream formatter, under the names and labels a debrid
 * stream uses, so the same templates show both. Besides its size, date and indexer a release has
 * only its name, which [ReleaseNameValues] reads.
 */
internal object UsenetResultValues {
    /**
     * [episodeSize] is an episode's share of a season pack, null for any other release. [bitrate] and
     * [tier] are the result's, as its own text shows them ("72 Mbps", "T1"); null when unknown.
     */
    fun of(release: UsenetRelease, episodeSize: Long?, failed: Boolean, languageEmoji: (String) -> String,
        now: Long = epochMs(), bitrate: String? = null, tier: String? = null,
        addonName: String = BUILT_IN_USENET_GROUP_NAME): Map<String, Any?> {
        val size = episodeSize ?: release.size
        val probedDuration = UsenetDurationCache.get(release.nzbUrl, release.title)
        val tmdbDuration = DsRuntimeReader.runtimeSeconds()
        val duration = probedDuration ?: tmdbDuration
        val edition = ReleaseNameValues.durationEdition(release.title)
        val values = ReleaseNameValues.of(release.title, languageEmoji, packSeasons = release.packSeasons,
            facts = release.rankingFacts).toMutableMap()
        values.apply {
            // A probed duration overrides TMDB; TMDB fallback is marked as estimated only by name edition.
            put("stream.duration", duration)
            put("stream.durationSuffix", if (probedDuration == null) ReleaseNameValues.durationSuffix(release.title) else null)
            put("stream.edition", edition)
        }
        return values + linkedMapOf(
            "stream.size" to size.takeIf { it > 0 }?.let(::DebridTemplateBytes),
            "stream.folderSize" to release.size.takeIf { episodeSize != null && it > 0 }?.let(::DebridTemplateBytes),
            "stream.indexer" to release.indexerName.takeIf { it.isNotBlank() },
            "stream.age" to release.publishedAt.takeIf { it > 0 }?.let { "${((now - it) / 86_400_000).coerceAtLeast(0)}d" },
            "stream.bitrate" to bitrate,
            "stream.tier" to tier,
            "stream.type" to "usenet",
            // Any release streams at once unless it already failed for good with these providers.
            "service.cached" to !failed,
            "service.shortName" to SERVICE_NAME,
            "service.name" to SERVICE_NAME,
            "addon.name" to addonName,
        )
    }

    private const val SERVICE_NAME = "Usenet"
}
