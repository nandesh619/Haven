package dev.haven.app.prowlarr

import android.net.Uri
import dev.haven.app.indexer.HttpSafety
import dev.haven.app.indexer.TorznabIndexer
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File

data class ProwlarrIndexer(
    val id: Int,
    val name: String,
    val protocol: String,
    val enabled: Boolean,
    val supportsSearch: Boolean,
    val torznabUrl: String? = null
)

data class ProwlarrResult(
    val guid: String,
    val title: String,
    val indexer: String,
    val sizeBytes: Long,
    val seeders: Int?,
    val leechers: Int?,
    val downloadUrl: String?,
    val magnetUrl: String?,
    val infoUrl: String?
)

class ProwlarrClient(baseUrl: String, private val apiKey: String) {
    private val base = baseUrl.trim().trimEnd('/')

    init {
        require(base.startsWith("http://") || base.startsWith("https://")) {
            "Enter a valid Prowlarr URL, including http:// or https://"
        }
        require(apiKey.isNotBlank()) { "Prowlarr API key is required." }
    }

    fun testConnection(): List<ProwlarrIndexer> {
        val json = requestJson("$base/api/v1/indexer") as? JSONArray
            ?: throw IllegalStateException("Unexpected indexer response.")
        return (0 until json.length()).mapNotNull { i ->
            val item = json.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optInt("id", -1)
            val protocol = item.optString("protocol", "unknown").lowercase()
            val enabled = item.optBoolean("enable", false)
            val supports = item.optBoolean("supportsSearch", item.optJSONObject("capabilities") != null)
            // Keep API key out of the Torznab URL; pass it separately via X-Api-Key.
            val endpoint = if (id > 0 && protocol == "torrent") "$base/$id/api" else null
            ProwlarrIndexer(id, item.optString("name", "Indexer"), protocol, enabled, supports, endpoint)
        }
    }

    fun importTorrentIndexers(): List<TorznabIndexer> =
        testConnection()
            .filter { it.enabled && it.protocol == "torrent" && it.supportsSearch && it.torznabUrl != null }
            .map { TorznabIndexer(name = it.name, baseUrl = it.torznabUrl!!, apiKey = apiKey) }

    fun search(query: String, type: String = "search"): List<ProwlarrResult> {
        require(query.isNotBlank()) { "Enter something to search for." }
        val url = Uri.parse("$base/api/v1/search").buildUpon()
            .appendQueryParameter("query", query.trim())
            .appendQueryParameter("type", type)
            .appendQueryParameter("limit", "100")
            .build()
            .toString()
        val json = requestJson(url) as? JSONArray
            ?: throw IllegalStateException("Unexpected search response.")
        return (0 until json.length()).mapNotNull { i ->
            val item = json.optJSONObject(i) ?: return@mapNotNull null
            ProwlarrResult(
                item.optString("guid", item.optString("downloadUrl", item.optString("title"))),
                item.optString("title", "Untitled release"),
                item.optString("indexer", "Unknown indexer"),
                item.optLong("size", 0L),
                item.optIntOrNull("seeders"),
                item.optIntOrNull("leechers"),
                item.optString("downloadUrl").takeIf { it.isNotBlank() },
                item.optString("magnetUrl").takeIf { it.isNotBlank() },
                item.optString("infoUrl").takeIf { it.isNotBlank() }
            )
        }
    }

    fun downloadTorrent(result: ProwlarrResult, destination: File): File {
        val link = result.downloadUrl
            ?: throw IllegalStateException("This result has no torrent download URL.")
        val safe = HttpSafety.openWithSafeRedirects(
            initialUrl = link,
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = DOWNLOAD_READ_TIMEOUT_MS,
            headers = mapOf("User-Agent" to "Haven-Android"),
            authHeaders = mapOf("X-Api-Key" to apiKey)
        )
        val connection = safe.connection
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Torrent download failed (HTTP $code).")
            }
            val written = BufferedInputStream(connection.inputStream).use { input ->
                HttpSafety.copyBoundedToFile(input, destination, MAX_TORRENT_BYTES, "Torrent download")
            }
            if (written <= 0L) {
                runCatching { destination.delete() }
                throw IllegalStateException("Downloaded .torrent file is empty.")
            }
            return destination
        } finally {
            connection.disconnect()
        }
    }

    private fun requestJson(url: String): Any {
        val safe = HttpSafety.openWithSafeRedirects(
            initialUrl = url,
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = API_READ_TIMEOUT_MS,
            headers = mapOf(
                "Accept" to "application/json",
                "User-Agent" to "Haven-Android"
            ),
            authHeaders = mapOf("X-Api-Key" to apiKey)
        )
        val connection = safe.connection
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                val detail = runCatching {
                    connection.errorStream?.use { stream ->
                        String(HttpSafety.readBoundedBytes(stream, 4096, "Error body"), Charsets.UTF_8)
                    }
                }.getOrNull().orEmpty()
                val suffix = if (detail.isBlank()) "" else ": " + detail.take(180)
                throw IllegalStateException(
                    when (code) {
                        401, 403 -> "Prowlarr rejected the API key (HTTP $code)."
                        else -> "Prowlarr request failed (HTTP $code)$suffix"
                    }
                )
            }
            val bodyBytes = connection.inputStream.use { input ->
                HttpSafety.readBoundedBytes(input, MAX_JSON_BYTES, "Prowlarr JSON response")
            }
            val body = String(bodyBytes, Charsets.UTF_8)
            return if (body.trimStart().startsWith("[")) JSONArray(body) else JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun JSONObject.optIntOrNull(key: String): Int? =
        if (!has(key) || isNull(key)) null else optInt(key)

    companion object {
        const val MAX_JSON_BYTES = 8 * 1024 * 1024
        const val MAX_TORRENT_BYTES = 32L * 1024L * 1024L
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val API_READ_TIMEOUT_MS = 30_000
        private const val DOWNLOAD_READ_TIMEOUT_MS = 60_000
    }
}
