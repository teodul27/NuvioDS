package com.nuvio.app.features.calendar

import com.nuvio.app.features.library.LibraryItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

internal fun calendarMovieCandidates(library: List<LibraryItem>, enabled: Boolean): List<LibraryItem> =
    if (!enabled) emptyList() else library.filter { it.type.equals("movie", ignoreCase = true) && it.id.isNotBlank() }
        .distinctBy { it.id }

internal suspend fun fetchCalendarMovies(
    library: List<LibraryItem>,
    fetchDate: suspend (LibraryItem) -> String?,
    onBatch: suspend (List<CalendarMovie>) -> Unit,
) {
    val movies = mutableListOf<CalendarMovie>()
    for (batch in library.chunked(CALENDAR_FETCH_CONCURRENCY)) {
        val results = coroutineScope {
            batch.map { item ->
                async {
                    val date = try {
                        fetchDate(item)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                    date?.let {
                        CalendarMovie(item.id, item.name, item.poster, item.banner, date)
                    }
                }
            }.awaitAll()
        }
        movies += results.filterNotNull()
        onBatch(movies.toList())
    }
}
