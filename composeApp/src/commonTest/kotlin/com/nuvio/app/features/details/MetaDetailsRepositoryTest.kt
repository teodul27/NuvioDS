package com.nuvio.app.features.details

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class MetaDetailsRepositoryTest {
    private val preferred = MetaDetails("id", "series", "Localized", poster = "poster", description = "Localized description")
    private val episode = MetaVideo("episode", "Pilot", season = 1, episode = 1)
    private val source = preferred.copy(
        name = "Original",
        poster = "other",
        description = "Original description",
        background = "background",
        seasonPosters = mapOf(1 to "season poster"),
        videos = listOf(episode),
    )

    @Test
    fun fillsMissingEpisodesAndPreservesPreferredMetadata() = runTest {
        for (videos in listOf(emptyList(), listOf(MetaVideo("extra", "Extra")))) {
            val first = preferred.copy(videos = videos)
            val result = MetaDetailsRepository.resolveMetaFromManifests("series", listOf(null, first, source)) { it }
            assertEquals(mapOf(1 to listOf(episode)), result?.groupedEpisodesForDisplay())
            assertEquals(preferred.copy(videos = source.videos, seasonPosters = source.seasonPosters, background = source.background), result)
        }
    }

    @Test
    fun usesFastestUsableProviderInsteadOfWaitingForSlowFirstProvider() = runTest {
        val fast = preferred.copy(type = "movie")
        val result = MetaDetailsRepository.resolveMetaFromManifests("movie", listOf(1, 2)) {
            if (it == 1) {
                delay(60_000)
                source
            } else {
                delay(10)
                fast
            }
        }
        assertSame(fast, result)
    }

    @Test
    fun keepsMetadataWhenEnrichmentTakesLongerThanFetchTimeout() = runTest {
        val result = MetaDetailsRepository.resolveMetaFromManifests("movie", listOf(1)) {
            delay(6_000)
            preferred.copy(type = "movie")
        }
        assertEquals("Localized", result?.name)
    }

    @Test
    fun combinesSeriesMetadataAndEpisodeDataFromDifferentProviders() = runTest {
        val result = MetaDetailsRepository.resolveMetaFromManifests("series", listOf(1, 2)) {
            if (it == 1) {
                delay(20)
                preferred
            } else {
                delay(40)
                source
            }
        }
        assertEquals(preferred.name, result?.name)
        assertEquals(source.videos, result?.videos)
    }

    @Test
    fun returnsFirstAvailableResponseWhenNoEpisodesExist() = runTest {
        val result = MetaDetailsRepository.resolveMetaFromManifests("series", listOf(preferred, preferred.copy(name = "Other"))) { it }
        assertSame(preferred, result)
        assertNull(MetaDetailsRepository.resolveMetaFromManifests("series", listOf(1, 2)) { null })
    }
}
