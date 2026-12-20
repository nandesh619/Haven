package dev.haven.app.indexer

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.util.Locale

/** Bounded HTML result extraction using a deliberately limited Cardigann selector/filter subset. */
class CardigannHtmlResultParser {
    fun parse(html: String, baseUrl: String, definition: CardigannDefinition, maxResults: Int = MAX_RESULTS): List<IndexerSearchResult> {
        require(html.isNotBlank()) { "Indexer returned an empty HTML response." }
        require(html.toByteArray(Charsets.UTF_8).size <= MAX_HTML_BYTES) { "Indexer HTML exceeds the safety limit." }
        require(maxResults in 1..MAX_RESULTS) { "Invalid result limit." }
        val base = try { URI(baseUrl) } catch (e: Exception) { throw IllegalArgumentException("Invalid base URL.", e) }
        require(base.scheme.equals("https", true) || base.scheme.equals("http", true)) { "Base URL must use HTTP or HTTPS." }
        val rowSelector = definition.rowSelector ?: throw IllegalArgumentException("Definition has no supported row selector.")
        val document = Jsoup.parse(html, baseUrl)
        val rows = try { document.select(rowSelector) } catch (e: Exception) { throw IllegalArgumentException("Invalid row selector.", e) }
        return rows.take(maxResults).mapNotNull { row ->
            val title = field(row, definition.fields["title"])?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val download = field(row, definition.fields["download"])
            val magnet = field(row, definition.fields["magnet"])
            val details = field(row, definition.fields["details"])
            val magnetUrl = listOfNotNull(magnet, download).firstOrNull { it.startsWith("magnet:", true) }
            val downloadUrl = listOfNotNull(download, magnet).firstOrNull { it.isNotBlank() && !it.startsWith("magnet:", true) }
            IndexerSearchResult(
                id = magnetUrl ?: downloadUrl ?: details ?: title + "|" + definition.id,
                title = title,
                indexer = definition.name,
                sizeBytes = field(row, definition.fields["size"])?.let(::parseSize),
                seeders = field(row, definition.fields["seeders"])?.toIntOrNull(),
                leechers = field(row, definition.fields["leechers"])?.toIntOrNull(),
                magnetUrl = magnetUrl,
                downloadUrl = downloadUrl,
                infoUrl = details,
                publishDate = field(row, definition.fields["date"])
            )
        }
    }

    private fun field(row: Element, spec: Map<String, Any?>?): String? {
        if (spec == null) return null
        val selector = spec["selector"]?.toString()?.takeIf(String::isNotBlank) ?: return null
        val element = try { row.selectFirst(selector) } catch (e: Exception) {
            throw IllegalArgumentException("Invalid field selector: $selector", e)
        } ?: return null
        val attribute = spec["attribute"]?.toString()?.takeIf(String::isNotBlank)
        val raw = if (attribute == null) element.text() else element.attr(attribute)
        if (raw.isBlank()) return null
        val normalized = if (attribute == "href" || attribute == "src") {
            try { URI(row.baseUri()).resolve(raw.trim()).toString() } catch (_: Exception) { raw.trim() }
        } else raw.trim()
        return applyFilters(normalized, spec["filters"])
    }

    private fun applyFilters(input: String, rawFilters: Any?): String {
        val filters = rawFilters as? List<*> ?: return input
        require(filters.size <= MAX_FILTERS) { "Too many Cardigann field filters." }
        return filters.fold(input) { current, raw ->
            val filter = raw as? Map<*, *> ?: throw IllegalArgumentException("Invalid Cardigann field filter.")
            val name = (filter["name"] ?: filter["type"])?.toString()?.lowercase(Locale.ROOT)
                ?: throw IllegalArgumentException("Cardigann filter is missing its name.")
            val args = filter["args"] as? List<*> ?: emptyList<Any?>()
            when (name) {
                "trim" -> current.trim()
                "lowercase", "lower" -> current.lowercase(Locale.ROOT)
                "uppercase", "upper" -> current.uppercase(Locale.ROOT)
                "replace" -> {
                    require(args.size >= 2) { "replace filter requires pattern and replacement." }
                    val pattern = args[0].toString()
                    require(pattern.length <= MAX_FILTER_PATTERN) { "Filter pattern is too long." }
                    Regex(pattern).replace(current, args[1].toString())
                }
                else -> throw IllegalArgumentException("Unsupported Cardigann field filter: $name")
            }
        }
    }

    private fun parseSize(raw: String): Long? {
        val match = Regex("(?i)^([0-9]+(?:\\.[0-9]+)?)\\s*(bytes?|b|kb|kib|mb|mib|gb|gib|tb|tib)?$")
            .matchEntire(raw.trim().replace(",", "")) ?: return raw.trim().toLongOrNull()
        val amount = match.groupValues[1].toDoubleOrNull() ?: return null
        val multiplier = when (match.groupValues[2].lowercase(Locale.ROOT)) {
            "kb", "kib" -> 1024.0
            "mb", "mib" -> 1024.0 * 1024
            "gb", "gib" -> 1024.0 * 1024 * 1024
            "tb", "tib" -> 1024.0 * 1024 * 1024 * 1024
            else -> 1.0
        }
        val bytes = amount * multiplier
        return if (bytes.isFinite() && bytes >= 0 && bytes <= Long.MAX_VALUE.toDouble()) bytes.toLong() else null
    }

    companion object {
        const val MAX_HTML_BYTES = 4 * 1024 * 1024
        const val MAX_RESULTS = 200
        private const val MAX_FILTERS = 8
        private const val MAX_FILTER_PATTERN = 256
    }
}
