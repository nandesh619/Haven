package dev.haven.app.indexer

import java.net.URI
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale

/**
 * Executes searches for supported public Cardigann v11 definitions by combining
 * [CardigannTemplateEngine], [HttpSafety], [CardigannHtmlResultParser] and [CardigannJsonResultParser].
 */
class CardigannSearchClient(
    private val definition: CardigannDefinition,
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
    private val templateEngine: CardigannTemplateEngine = CardigannTemplateEngine(),
    private val htmlParser: CardigannHtmlResultParser = CardigannHtmlResultParser(),
    private val jsonParser: CardigannJsonResultParser = CardigannJsonResultParser(),
    private val todayYearProvider: () -> Int = { Calendar.getInstance().get(Calendar.YEAR) }
) {
    init {
        require(connectTimeoutMs > 0 && readTimeoutMs > 0) { "Timeouts must be positive." }
    }

    fun buildSearchUrl(query: String, config: Map<String, String> = emptyMap()): String {
        val trimmed = query.trim()
        require(trimmed.isNotBlank()) { "Search query cannot be blank." }
        check(definition.links.isNotEmpty()) { "${definition.name} has no valid HTTP/HTTPS link." }
        check(definition.searchPaths.isNotEmpty()) { "${definition.name} has no search paths." }
        check(definition.blockingFeatures.isEmpty()) {
            "${definition.name} is not supported for direct search yet: ${definition.blockingFeatures.joinToString()}"
        }

        val filteredKeywords = CardigannFieldFilters.apply(trimmed, definition.keywordFilters)
        require(filteredKeywords.isNotBlank()) { "Indexer keyword filters removed the entire search query." }
        val context = CardigannTemplateContext(
            keywords = filteredKeywords,
            query = mapOf("Keywords" to filteredKeywords),
            config = config,
            todayYear = todayYearProvider()
        )
        val baseUrl = definition.links.first().trim().trimEnd('/')
        val renderedPath = templateEngine.render(definition.searchPaths.first(), context).trimStart('/')
        val resolved = URI("$baseUrl/").resolve(renderedPath).toString()
        require(resolved.startsWith("http://", true) || resolved.startsWith("https://", true)) {
            "Resolved search URL must use HTTP or HTTPS."
        }

        if (definition.searchInputs.isEmpty()) return resolved
        val params = definition.searchInputs.entries.joinToString("&") { (key, rawValue) ->
            val renderedValue = templateEngine.render(rawValue, context)
            "${encode(key)}=${encode(renderedValue)}"
        }
        val separator = if ('?' in resolved) "&" else "?"
        return resolved + separator + params
    }

    fun search(
        query: String,
        config: Map<String, String> = emptyMap(),
        maxResults: Int = DEFAULT_MAX_RESULTS
    ): List<IndexerSearchResult> {
        require(maxResults in 1..MAX_RESULTS) { "Invalid result limit." }
        val searchUrl = buildSearchUrl(query, config)
        val baseUrl = definition.links.first().trim().trimEnd('/')
        val expectJson = definition.responseTypes.any { it == "json" }

        val safe = HttpSafety.openWithSafeRedirects(
            initialUrl = searchUrl,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
            headers = mapOf(
                "Accept" to if (expectJson) "application/json" else "text/html,application/xhtml+xml,application/json",
                "User-Agent" to "Haven-Android/0.9"
            )
        )
        val connection = safe.connection
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("${definition.name} returned HTTP $code.")
            }
            val contentType = connection.contentType.orEmpty().lowercase(Locale.ROOT)
            val useJson = expectJson || contentType.contains("application/json") || contentType.contains("+json")
            val maxBytes = if (useJson) CardigannJsonResultParser.MAX_JSON_BYTES else CardigannHtmlResultParser.MAX_HTML_BYTES
            val body = connection.inputStream.use { input ->
                String(HttpSafety.readBoundedBytes(input, maxBytes, definition.name), Charsets.UTF_8)
            }
            val finalBase = safe.finalUrl.protocol + "://" + safe.finalUrl.authority
            return if (useJson) {
                jsonParser.parse(body, finalBase.ifBlank { baseUrl }, definition, maxResults)
            } else {
                htmlParser.parse(body, finalBase.ifBlank { baseUrl }, definition, maxResults)
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS = 10_000
        const val DEFAULT_READ_TIMEOUT_MS = 20_000
        const val DEFAULT_MAX_RESULTS = 100
        const val MAX_RESULTS = 200
    }
}
