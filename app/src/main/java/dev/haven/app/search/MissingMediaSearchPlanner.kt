package dev.haven.app.search

/**
 * Pure domain types for planning searches against Haven's own library.
 * This module intentionally has no Android, network, or download-engine dependency.
 */
enum class SearchMediaKind { MOVIE, EPISODE }

data class MonitoredMovie(
    val id: String,
    val title: String,
    val year: Int?,
    val monitored: Boolean = true
)

data class MonitoredEpisode(
    val id: String,
    val seriesTitle: String,
    val season: Int,
    val episode: Int,
    val monitored: Boolean = true,
    val aired: Boolean = true
)

data class LibrarySnapshot(
    /** Haven movie IDs for which a verified local file exists. */
    val availableMovieIds: Set<String> = emptySet(),
    /** Haven episode IDs for which a verified local file exists. */
    val availableEpisodeIds: Set<String> = emptySet()
)

data class SearchRequest(
    val targetId: String,
    val kind: SearchMediaKind,
    val query: String,
    val season: Int? = null,
    val episode: Int? = null
)

/**
 * Produces deterministic search requests for monitored, missing media.
 *
 * Callers should pass only verified library availability. This planner does not
 * access indexers or enqueue downloads; those are separate, testable layers.
 */
class MissingMediaSearchPlanner {

    fun plan(
        movies: Collection<MonitoredMovie>,
        episodes: Collection<MonitoredEpisode>,
        library: LibrarySnapshot
    ): List<SearchRequest> {
        val movieRequests = movies.asSequence()
            .filter { it.monitored }
            .filterNot { it.id in library.availableMovieIds }
            .distinctBy { it.id }
            .map { movie ->
                val year = movie.year?.let { " $it" }.orEmpty()
                SearchRequest(
                    targetId = movie.id,
                    kind = SearchMediaKind.MOVIE,
                    query = (movie.title + year).trim()
                )
            }

        val episodeRequests = episodes.asSequence()
            .filter { it.monitored && it.aired }
            .filterNot { it.id in library.availableEpisodeIds }
            .distinctBy { it.id }
            .map { episode ->
                SearchRequest(
                    targetId = episode.id,
                    kind = SearchMediaKind.EPISODE,
                    query = "%s S%02dE%02d".format(
                        episode.seriesTitle,
                        episode.season,
                        episode.episode
                    ),
                    season = episode.season,
                    episode = episode.episode
                )
            }

        return (movieRequests + episodeRequests).toList()
    }
}
