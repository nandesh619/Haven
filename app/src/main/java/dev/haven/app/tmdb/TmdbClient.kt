package dev.haven.app.tmdb

import android.net.Uri
import dev.haven.app.indexer.HttpSafety
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

enum class TmdbMediaType { MOVIE, TV }

data class TmdbTitle(
    val id: Int,
    val type: TmdbMediaType,
    val title: String,
    val year: Int?,
    val overview: String,
    val posterPath: String?
)

data class TmdbEpisode(
    val id: Int,
    val name: String,
    val season: Int,
    val episode: Int,
    val airDate: String?,
    val overview: String
) {
    val hasAired: Boolean
        get() = !airDate.isNullOrBlank() && runCatching {
            LocalDate.parse(airDate) <= LocalDate.now()
        }.getOrDefault(false)
}

class TmdbClient(private val readAccessToken: String) {
    init { require(readAccessToken.isNotBlank()) { "TMDB Read Access Token is required." } }

    fun search(query: String, type: TmdbMediaType): List<TmdbTitle> {
        require(query.isNotBlank()) { "Enter a title to search." }
        val path = if (type == TmdbMediaType.MOVIE) "movie" else "tv"
        val json = request("$BASE/search/$path", mapOf("query" to query.trim()))
        val rows = json.optJSONArray("results") ?: JSONArray()
        return (0 until rows.length()).mapNotNull { index ->
            val item = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optInt("id", 0)
            val title = item.optString(if (type == TmdbMediaType.MOVIE) "title" else "name").trim()
            if (id <= 0 || title.isBlank()) return@mapNotNull null
            val date = item.optString(if (type == TmdbMediaType.MOVIE) "release_date" else "first_air_date")
            TmdbTitle(id, type, title, date.take(4).toIntOrNull(),
                item.optString("overview"), item.optString("poster_path").takeIf(String::isNotBlank))
        }
    }

    fun seasonEpisodes(tvId: Int, season: Int): List<TmdbEpisode> {
        require(tvId > 0 && season >= 0) { "Invalid TV show or season." }
        val json = request("$BASE/tv/$tvId/season/$season", emptyMap())
        val rows = json.optJSONArray("episodes") ?: JSONArray()
        return (0 until rows.length()).mapNotNull { index ->
            val item = rows.optJSONObject(index) ?: return@mapNotNull null
            val number = item.optInt("episode_number", 0)
            val id = item.optInt("id", 0)
            if (number < 1 || id <= 0) return@mapNotNull null
            TmdbEpisode(id, item.optString("name", "Episode $number"), season, number,
                item.optString("air_date").takeIf(String::isNotBlank), item.optString("overview"))
        }
    }

    private fun request(endpoint: String, params: Map<String, String>): JSONObject {
        val builder = Uri.parse(endpoint).buildUpon()
        params.forEach { (key, value) -> builder.appendQueryParameter(key, value) }
        val safe = HttpSafety.openWithSafeRedirects(
            initialUrl = builder.build().toString(),
            connectTimeoutMs = 15000,
            readTimeoutMs = 30000,
            headers = mapOf(
                "Accept" to "application/json",
                "Authorization" to "Bearer $readAccessToken",
                "User-Agent" to "Haven-Android"
            )
        )
        val connection = safe.connection
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                val message = when (code) {
                    401, 403 -> "TMDB rejected the Read Access Token (HTTP $code)."
                    404 -> "TMDB title or season was not found."
                    else -> "TMDB request failed (HTTP $code)."
                }
                throw IllegalStateException(message)
            }
            val bytes = connection.inputStream.use {
                HttpSafety.readBoundedBytes(it, MAX_RESPONSE_BYTES, "TMDB response")
            }
            return JSONObject(String(bytes, Charsets.UTF_8))
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val BASE = "https://api.themoviedb.org/3"
        private const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
    }
}
