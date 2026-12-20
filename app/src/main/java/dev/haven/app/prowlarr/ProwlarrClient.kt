package dev.haven.app.prowlarr

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ProwlarrIndexer(val id: Int, val name: String, val protocol: String, val enabled: Boolean, val supportsSearch: Boolean, val torznabUrl: String? = null)
data class ProwlarrResult(val guid: String, val title: String, val indexer: String, val sizeBytes: Long, val seeders: Int?, val leechers: Int?, val downloadUrl: String?, val magnetUrl: String?, val infoUrl: String?)

class ProwlarrClient(baseUrl: String, private val apiKey: String) {
    private val base = baseUrl.trim().trimEnd('/')

    init {
        require(base.startsWith("http://") || base.startsWith("https://")) { "Enter a valid Prowlarr URL, including http:// or https://" }
        require(apiKey.isNotBlank()) { "Prowlarr API key is required." }
    }

    fun testConnection(): List<ProwlarrIndexer> {
        val json = requestJson("$base/api/v1/indexer") as? JSONArray ?: throw IllegalStateException("Unexpected indexer response.")
        return (0 until json.length()).mapNotNull { i ->
            val item = json.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optInt("id", -1)
            val protocol = item.optString("protocol", "unknown").lowercase()
            val enabled = item.optBoolean("enable", false)
            val supports = item.optBoolean("supportsSearch", item.optJSONObject("capabilities") != null)
            val endpoint = if (id > 0 && protocol == "torrent") "$base/$id/api?apikey=" + Uri.encode(apiKey) else null
            ProwlarrIndexer(id, item.optString("name", "Indexer"), protocol, enabled, supports, endpoint)
        }
    }

    fun importTorrentIndexers(): List<dev.haven.app.indexer.TorznabIndexer> =
        testConnection().filter { it.enabled && it.protocol == "torrent" && it.supportsSearch && it.torznabUrl != null }
            .map { dev.haven.app.indexer.TorznabIndexer(it.name, it.torznabUrl!!) }

    fun search(query: String, type: String = "search"): List<ProwlarrResult> {
        require(query.isNotBlank()) { "Enter something to search for." }
        val url = Uri.parse("$base/api/v1/search").buildUpon()
            .appendQueryParameter("query", query.trim()).appendQueryParameter("type", type)
            .appendQueryParameter("limit", "100").build().toString()
        val json = requestJson(url) as? JSONArray ?: throw IllegalStateException("Unexpected search response.")
        return (0 until json.length()).mapNotNull { i ->
            val item = json.optJSONObject(i) ?: return@mapNotNull null
            ProwlarrResult(item.optString("guid", item.optString("downloadUrl", item.optString("title"))),
                item.optString("title", "Untitled release"), item.optString("indexer", "Unknown indexer"),
                item.optLong("size", 0L), item.optIntOrNull("seeders"), item.optIntOrNull("leechers"),
                item.optString("downloadUrl").takeIf { it.isNotBlank() },
                item.optString("magnetUrl").takeIf { it.isNotBlank() },
                item.optString("infoUrl").takeIf { it.isNotBlank() })
        }
    }

    fun downloadTorrent(result: ProwlarrResult, destination: File): File {
        val link = result.downloadUrl ?: throw IllegalStateException("This result has no torrent download URL.")
        var current = URL(link)
        var includeApiKey = true
        var connection: HttpURLConnection? = null
        try {
            repeat(6) { attempt ->
                connection = open(current.toString(), includeApiKey)
                connection!!.connectTimeout = 15_000
                connection!!.readTimeout = 60_000
                connection!!.instanceFollowRedirects = false
                val code = connection!!.responseCode
                if (code in 300..399) {
                    val location = connection!!.getHeaderField("Location")
                        ?: throw IllegalStateException("Torrent redirect did not include a destination.")
                    val next = URL(current, location)
                    if (!next.host.equals(current.host, ignoreCase = true)) includeApiKey = false
                    connection!!.disconnect()
                    connection = null
                    current = next
                    if (attempt == 5) throw IllegalStateException("Too many torrent download redirects.")
                } else {
                    if (code !in 200..299) throw IllegalStateException("Torrent download failed (HTTP $code).")
                    destination.outputStream().buffered().use { output ->
                        BufferedInputStream(connection!!.inputStream).use { input -> input.copyTo(output) }
                    }
                    require(destination.length() in 1..(32L * 1024L * 1024L)) { "Downloaded file is not a valid-sized .torrent file." }
                    return destination
                }
            }
            throw IllegalStateException("Torrent download redirect failed.")
        } finally { connection?.disconnect() }
    }

    private fun requestJson(url: String): Any {
        val connection = open(url)
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            val code = connection.responseCode
            if (code !in 200..299) {
                val detail = runCatching { connection.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
                val suffix = if (detail.isBlank()) "" else ": " + detail.take(180)
                throw IllegalStateException(when (code) {
                    401, 403 -> "Prowlarr rejected the API key (HTTP $code)."
                    else -> "Prowlarr request failed (HTTP $code)" + suffix
                })
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            return if (body.trimStart().startsWith("[")) JSONArray(body) else JSONObject(body)
        } finally { connection.disconnect() }
    }

    private fun open(url: String, includeApiKey: Boolean = true): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            if (includeApiKey) setRequestProperty("X-Api-Key", apiKey)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Haven-Android")
        }

    private fun JSONObject.optIntOrNull(key: String): Int? = if (!has(key) || isNull(key)) null else optInt(key)
}
