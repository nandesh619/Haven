package dev.haven.app.library

import dev.haven.app.search.MonitoredEpisode
import dev.haven.app.search.MonitoredMovie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryReconcilerTest {
    private val reconciler = LibraryReconciler()

    @Test
    fun matchesMovieAndExactEpisodeFilename() {
        val result = reconciler.reconcile(
            movies = listOf(MonitoredMovie("m1", "Arrival", 2016)),
            episodes = listOf(MonitoredEpisode("e1", "The Expanse", 2, 3)),
            videoFileNames = listOf(
                "Arrival.2016.1080p.mkv",
                "The.Expanse.S02E03.720p.mkv",
                "Uncatalogued.Movie.2020.mp4"
            )
        )

        assertEquals(setOf("m1"), result.snapshot.availableMovieIds)
        assertEquals(setOf("e1"), result.snapshot.availableEpisodeIds)
        assertEquals(listOf("Uncatalogued.Movie.2020.mp4"), result.unmatchedVideoFiles)
    }

    @Test
    fun doesNotMatchWrongYearOrEpisodeNumber() {
        val result = reconciler.reconcile(
            movies = listOf(MonitoredMovie("m1", "Arrival", 2016)),
            episodes = listOf(MonitoredEpisode("e1", "The Expanse", 2, 3)),
            videoFileNames = listOf(
                "Arrival.2017.mkv",
                "The.Expanse.S02E04.mkv"
            )
        )

        assertTrue(result.snapshot.availableMovieIds.isEmpty())
        assertTrue(result.snapshot.availableEpisodeIds.isEmpty())
        assertEquals(2, result.unmatchedVideoFiles.size)
    }
}
