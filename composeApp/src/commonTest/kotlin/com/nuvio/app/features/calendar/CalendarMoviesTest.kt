package com.nuvio.app.features.calendar

import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.tmdb.TheatricalRelease
import com.nuvio.app.features.tmdb.selectTheatricalDate
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CalendarMoviesTest {
    private val movie = LibraryItem(id = "tt1", type = "movie", name = "Film", savedAtEpochMs = 0)
    private val show = LibraryItem(id = "tt2", type = "series", name = "Show", savedAtEpochMs = 0)

    @Test
    fun picksPreferredRegionTheatricalDateWithoutTimezoneShift() {
        val dates = listOf(
            TheatricalRelease("US", 3, "2026-12-01T00:00:00.000Z"),
            TheatricalRelease("RS", 4, "2026-10-01T00:00:00.000Z"),
            TheatricalRelease("RS", 2, "2026-12-05T00:00:00.000Z"),
            TheatricalRelease("RS", 3, "2026-12-06T00:00:00.000Z"),
        )
        assertEquals("2026-12-05", selectTheatricalDate(dates, listOf("RS", "US")))
        assertEquals("2026-12-01", selectTheatricalDate(dates, listOf("US")))
    }

    @Test
    fun excludesNonTheatricalAndMissingOrInvalidDates() {
        val dates = listOf(
            TheatricalRelease("US", 1, "2026-10-01"),
            TheatricalRelease("US", 4, "2026-10-02"),
            TheatricalRelease("US", 5, "2026-10-03"),
            TheatricalRelease("US", 6, "2026-10-04"),
            TheatricalRelease("US", 3, null),
            TheatricalRelease("US", 3, "2026-02-31"),
        )
        assertNull(selectTheatricalDate(dates, listOf("US")))
    }

    @Test
    fun onlyLibraryMoviesAreFetchedAndToggleDisablesThem() = runTest {
        val candidates = calendarMovieCandidates(listOf(movie, movie, show), enabled = true)
        assertEquals(listOf(movie), candidates)
        assertTrue(calendarMovieCandidates(listOf(movie), enabled = false).isEmpty())
        assertTrue(calendarMovieCandidates(listOf(show), enabled = true).isEmpty())
        var result = emptyList<CalendarMovie>()
        fetchCalendarMovies(candidates, fetchDate = { "2026-12-05" }) { result = it }
        assertEquals(listOf("tt1"), result.map { it.contentId })

        val day = buildCalendarDays(emptyList(), isoEpochDay("2026-12-05"), isoEpochDay("2026-12-05"), result).single()
        assertEquals("movie", day.entries.single().contentType)
        assertNull(day.entries.single().episode)
    }

    @Test
    fun moviesDoNotDuplicateEpisodesAndKeepChronologicalOrdering() {
        val episode = CalendarEpisode("v1", 1, 1, released = "2026-12-05T12:00:00Z")
        val series = CalendarSeries("tt2", "series", "Show", episodes = listOf(episode), fetchedAt = 0, nextRefreshAt = 0)
        val film = CalendarMovie("tt1", "Film", null, null, "2026-12-05")
        val day = buildCalendarDays(
            listOf(series), isoEpochDay("2026-12-05"), isoEpochDay("2026-12-05"), listOf(film, film),
        ).single()
        assertEquals(listOf("tt1", "tt2"), day.entries.map { it.contentId })
        assertEquals(episode, day.entries.last().episode)
    }

    @Test
    fun noReleaseDateProducesNoEvent() = runTest {
        var result = emptyList<CalendarMovie>()
        fetchCalendarMovies(listOf(movie), fetchDate = { null }) { result = it }
        assertTrue(result.isEmpty())
    }
}
