package dev.haven.app.library

import dev.haven.app.search.LibrarySnapshot
import dev.haven.app.search.MonitoredEpisode
import dev.haven.app.search.MonitoredMovie
import java.util.Locale

data class LibraryMatch(
    val mediaId: String,
    val fileName: String,
    val kind: String
)

data class LibraryReconciliation(
    val snapshot: LibrarySnapshot,
    val matches: List<LibraryMatch>,
    val unmatchedVideoFiles: List<String>
)

/**
 * Conservative filename reconciliation. It only marks a catalog item present
 * when the title (and year, when supplied) matches a movie filename, or an
 * exact SxxExx token and series title match an episode filename.
 */
class LibraryReconciler {
    fun reconcile(
        movies: Collection<MonitoredMovie>,
        episodes: Collection<MonitoredEpisode>,
        videoFileNames: Collection<String>
    ): LibraryReconciliation {
        val availableMovies = linkedSetOf<String>()
        val availableEpisodes = linkedSetOf<String>()
        val matches = mutableListOf<LibraryMatch>()
        val unmatched = mutableListOf<String>()
        val files = videoFileNames.distinct()

        for (fileName in files) {
            val stem = fileName.substringBeforeLast('.', fileName)
            val normal = normalize(stem)
            var matched = false

            val episodeToken = EPISODE_TOKEN.find(stem)
            if (episodeToken != null) {
                val season = episodeToken.groupValues[1].toIntOrNull()
                val episode = episodeToken.groupValues[2].toIntOrNull()
                if (season != null && episode != null) {
                    val seriesPart = stem.substring(0, episodeToken.range.first)
                    val seriesNormal = normalize(seriesPart)
                    val candidate = episodes.firstOrNull {
                        it.season == season &&
                            it.episode == episode &&
                            seriesNormal == normalize(it.seriesTitle)
                    }
                    if (candidate != null) {
                        availableEpisodes += candidate.id
                        matches += LibraryMatch(candidate.id, fileName, "EPISODE")
                        matched = true
                    }
                }
            }

            if (!matched) {
                val candidate = movies.firstOrNull { movie ->
                    val title = normalize(movie.title)
                    if (title.isBlank()) return@firstOrNull false
                    if (normal == title) return@firstOrNull true
                    if (movie.year == null) return@firstOrNull false
                    val expected = normalize("${movie.title} ${movie.year}")
                    if (normal == expected) return@firstOrNull true
                    val remainder = normal.removePrefix("$expected").trim()
                    normal.startsWith("$expected ") && RELEASE_MARKER.containsMatchIn(remainder)
                }
                if (candidate != null) {
                    availableMovies += candidate.id
                    matches += LibraryMatch(candidate.id, fileName, "MOVIE")
                    matched = true
                }
            }
            if (!matched) unmatched += fileName
        }

        return LibraryReconciliation(
            snapshot = LibrarySnapshot(availableMovies, availableEpisodes),
            matches = matches,
            unmatchedVideoFiles = unmatched
        )
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("\\[[^]]*]"), " ")
            .replace(Regex("[._-]+"), " ")
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private companion object {
        val EPISODE_TOKEN = Regex("(?i)S(\\d{1,2})E(\\d{1,3})")
        val RELEASE_MARKER = Regex("(?i)(?:^| )(?:480p|576p|720p|1080p|2160p|4k|bluray|blu-ray|web[- ]?dl|webrip|hdtv|remux|x264|x265|hevc|av1)(?: |$)")
    }
}
