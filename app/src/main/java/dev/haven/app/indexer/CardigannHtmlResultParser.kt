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
        return CardigannFieldFilters.apply(normalized, spec["filters"])
    }

    private fun parseSize(raw: String): Long? = CardigannFieldFilters.parseSize(raw)

    companion object {
        const val MAX_HTML_BYTES = 4 * 1024 * 1024
        const val MAX_RESULTS = 200
    }
}
