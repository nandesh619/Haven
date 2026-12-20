package dev.haven.app.indexer

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

data class TorznabIndexer(
    val name: String,
    val baseUrl: String,
    val apiKey: String = "",
    val enabled: Boolean = true
)

data class IndexerSearchResult(
    val id: String,
    val title: String,
    val indexer: String,
    val sizeBytes: Long?,
    val seeders: Int?,
    val leechers: Int?,
    val magnetUrl: String?,
    val downloadUrl: String?,
    val infoUrl: String?,
    val publishDate: String?
)

class TorznabClient(
    private val indexer: TorznabIndexer,
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS
) {
    init {
        require(indexer.baseUrl.startsWith("https://", true) ||
            indexer.baseUrl.startsWith("http://", true)) { "Indexer URL must use HTTP or HTTPS." }
        require(connectTimeoutMs > 0 && readTimeoutMs > 0) { "Timeouts must be positive." }
    }

    fun search(query: String, limit: Int = 100): List<IndexerSearchResult> {
        require(query.isNotBlank()) { "Search query cannot be blank." }
        require(limit in 1..MAX_RESULTS) { "Result limit must be between 1 and $MAX_RESULTS." }
        check(indexer.enabled) { "Indexer is disabled." }

        val endpoint = indexer.baseUrl.trim().trimEnd('/')
        val params = listOf(
            "t" to "search",
            "q" to query.trim(),
            "limit" to limit.toString()
        ).joinToString("&") { (key, value) ->
            "${encode(key)}=${encode(value)}"
        }
        val separator = if ('?' in endpoint) "&" else "?"
        val url = URL(endpoint + separator + params)
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("Accept", "application/rss+xml, application/xml, text/xml")
            setRequestProperty("User-Agent", "Haven-Android/0.6")
            if (indexer.apiKey.isNotBlank()) setRequestProperty("X-Api-Key", indexer.apiKey)
        }

        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("Indexer request failed (HTTP $code).")
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_RESPONSE_BYTES) { "Indexer response exceeds the 4 MiB safety limit." }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            return parseSearchResponse(bytes)
        } finally {
            connection.disconnect()
        }
    }

    fun parseSearchResponse(xml: ByteArray): List<IndexerSearchResult> {
        require(xml.isNotEmpty() && xml.size <= MAX_RESPONSE_BYTES) { "Invalid or oversized indexer response." }
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isXIncludeAware = false
            isExpandEntityReferences = false
        }
        val document = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml))
        val nodes = document.getElementsByTagName("item")
        buildList {
            for (i in 0 until minOf(nodes.length, MAX_RESULTS)) {
                val item = nodes.item(i) as? Element ?: continue
                val title = item.childText("title").orEmpty().ifBlank { "Untitled release" }
                val attributes = item.getElementsByTagName("torznab:attr")
                var seeders: Int? = null
                var leechers: Int? = null
                var magnet: String? = null
                var size: Long? = null
                for (j in 0 until attributes.length) {
                    val attr = attributes.item(j) as? Element ?: continue
                    when (attr.getAttribute("name").lowercase()) {
                        "seeders" -> seeders = attr.getAttribute("value").toIntOrNull()
                        "peers" -> leechers = attr.getAttribute("value").toIntOrNull()
                        "size" -> size = attr.getAttribute("value").toLongOrNull()
                        "magneturl" -> magnet = attr.getAttribute("value").takeIf(String::isNotBlank)
                    }
                }
                val enclosure = item.getElementsByTagName("enclosure").item(0) as? Element
                val link = item.childText("link")
                val enclosureUrl = enclosure?.getAttribute("url")?.takeIf(String::isNotBlank)
                val candidates = listOfNotNull(magnet, link, enclosureUrl)
                val magnetUrl = candidates.firstOrNull { it.startsWith("magnet:", true) }
                val downloadUrl = candidates.firstOrNull {
                    !it.startsWith("magnet:", true) && it.isNotBlank()
                }
                val guid = item.childText("guid").orEmpty().ifBlank { magnetUrl ?: downloadUrl ?: title }
                add(
                    IndexerSearchResult(
                        id = guid,
                        title = title,
                        indexer = indexer.name,
                        sizeBytes = size ?: enclosure?.getAttribute("length")?.toLongOrNull(),
                        seeders = seeders,
                        leechers = leechers,
                        magnetUrl = magnetUrl,
                        downloadUrl = downloadUrl,
                        infoUrl = item.childText("comments"),
                        publishDate = item.childText("pubDate")
                    )
                )
            }
        }
    }

    private fun Element.childText(tag: String): String? {
        val nodes = getElementsByTagName(tag)
        if (nodes.length == 0) return null
        return nodes.item(0)?.textContent?.trim()?.takeIf(String::isNotEmpty)
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
        const val MAX_RESULTS = 200
        const val DEFAULT_CONNECT_TIMEOUT_MS = 10_000
        const val DEFAULT_READ_TIMEOUT_MS = 20_000
    }
}
