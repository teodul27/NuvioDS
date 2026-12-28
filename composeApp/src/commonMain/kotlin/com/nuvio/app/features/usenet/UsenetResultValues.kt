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
        addonName: String = BUILT_IN_USENET_GROUP_NAME,
        fallbackRuntimeSeconds: Long? = null): Map<String, Any?> {
        val size = episodeSize ?: release.size
        val fileDuration = DsRuntimeReader.fileDurationSeconds(release.title)
        val metadataDuration = fallbackRuntimeSeconds?.takeIf { it > 0 }
        val values = ReleaseNameValues.of(release.title, languageEmoji, packSeasons = release.packSeasons,
            facts = release.rankingFacts)
        val durationEdition = ReleaseNameValues.durationEdition(release.title)
        val longerEdition = durationEdition != null && durationEdition != "Theatrical"
        return values + linkedMapOf(
            "stream.size" to size.takeIf { it > 0 }?.let(::DebridTemplateBytes),
            "stream.folderSize" to release.size.takeIf { episodeSize != null && it > 0 }?.let(::DebridTemplateBytes),
            "stream.indexer" to release.indexerName.takeIf { it.isNotBlank() },
            "stream.age" to release.publishedAt.takeIf { it > 0 }?.let { "${((now - it) / 86_400_000).coerceAtLeast(0)}d" },
            "stream.bitrate" to bitrate,
            "stream.tier" to tier,
            "stream.duration" to (fileDuration ?: metadataDuration),
            "stream.durationIsFallback" to (fileDuration == null && metadataDuration != null),
            "stream.durationLongerEdition" to longerEdition,
            "stream.durationEdition" to durationEdition,
            "stream.type" to "usenet",
            // Any release streams at once unless it already failed for good with these providers.
            "service.cached" to !failed,
            "service.shortName" to SERVICE_NAME,
            "service.name" to SERVICE_NAME,
            "addon.name" to addonName,
        )
    }

    fun durationLabel(values: Map<String, Any?>): String? {
        val duration = (values["stream.duration"] as? Number)?.toLong()?.takeIf { it > 0 } ?: return null
        val formatted = formatDuration(duration)
        val edition = values["stream.durationEdition"] as? String
        val isFallback = values["stream.durationIsFallback"] == true
        val longerEdition = values["stream.durationLongerEdition"] == true
        return when {
            isFallback && longerEdition -> "⏱️ $formatted+ ($edition)"
            edition != null -> "⏱️ $formatted ($edition)"
            else -> "⏱️ $formatted"
        }
    }

    fun ensureLongerEditionLabel(description: String, values: Map<String, Any?>): String {
        if (values["stream.durationIsFallback"] != true ||
            values["stream.durationLongerEdition"] != true
        ) return description
        val label = durationLabel(values) ?: return description
        val edition = values["stream.durationEdition"] as? String
        if (label in description || (edition != null && "($edition)" in description)) return description
        val duration = (values["stream.duration"] as? Number)?.toLong() ?: return description
        val ordinaryLabel = "⏱️ ${formatDuration(duration)}"
        return if (ordinaryLabel in description) {
            description.replace(ordinaryLabel, label)
        } else {
            listOf(description, label).filter { it.isNotBlank() }.joinToString("\n")
        }
    }

    private fun formatDuration(duration: Long): String {
        val hours = duration / 3600
        val minutes = duration % 3600 / 60
        val remainingSeconds = duration % 60
        return when {
            hours > 0 -> "${hours}h ${minutes}m"
            minutes > 0 -> "${minutes}m ${remainingSeconds}s"
            else -> "${remainingSeconds}s"
        }
    }

    private const val SERVICE_NAME = "Usenet"
}
