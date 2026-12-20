package dev.haven.app.search

import org.junit.Assert.assertEquals
import org.junit.Test

class MissingMediaSearchPlannerTest {

    private val planner = MissingMediaSearchPlanner()

    @Test
    fun plansOnlyMonitoredMissingMoviesAndAiredEpisodes() {
        val requests = planner.plan(
            movies = listOf(
                MonitoredMovie("movie-missing", "Example Film", 2024),
                MonitoredMovie("movie-present", "Already Here", 2020),
                MonitoredMovie("movie-unmonitored", "Not Wanted", 2023, monitored = false)
            ),
            episodes = listOf(
                MonitoredEpisode("episode-missing", "Example Show", 2, 5),
                MonitoredEpisode("episode-present", "Example Show", 2, 6),
                MonitoredEpisode("episode-un-aired", "Example Show", 2, 7, aired = false),
                MonitoredEpisode("episode-unmonitored", "Example Show", 2, 8, monitored = false)
            ),
            library = LibrarySnapshot(
                availableMovieIds = setOf("movie-present"),
                availableEpisodeIds = setOf("episode-present")
            )
        )

        assertEquals(
            listOf("movie-missing", "episode-missing"),
            requests.map { it.targetId }
        )
        assertEquals("Example Film 2024", requests[0].query)
        assertEquals("Example Show S02E05", requests[1].query)
        assertEquals(SearchMediaKind.MOVIE, requests[0].kind)
        assertEquals(SearchMediaKind.EPISODE, requests[1].kind)
    }

    @Test
    fun doesNotCreateDuplicateRequestsForDuplicateTargetIds() {
        val requests = planner.plan(
            movies = listOf(
                MonitoredMovie("same-id", "Example Film", 2024),
                MonitoredMovie("same-id", "Example Film", 2024)
            ),
            episodes = emptyList(),
            library = LibrarySnapshot()
        )

        assertEquals(1, requests.size)
        assertEquals("same-id", requests.single().targetId)
    }

    @Test
    fun returnsNoRequestsWhenEverythingIsPresentOrUnmonitored() {
        val requests = planner.plan(
            movies = listOf(MonitoredMovie("movie", "Film", null)),
            episodes = listOf(MonitoredEpisode("episode", "Show", 1, 1)),
            library = LibrarySnapshot(
                availableMovieIds = setOf("movie"),
                availableEpisodeIds = setOf("episode")
            )
        )

        assertEquals(emptyList<SearchRequest>(), requests)
    }
}
