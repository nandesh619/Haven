package dev.haven.app.indexer

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale

/** Bounded JSON extraction for simple Cardigann-style JSON selectors. */
class CardigannJsonResultParser {
    fun parse(json: String, baseUrl: String, definition: CardigannDefinition, maxResults: Int = MAX_RESULTS): List<IndexerSearchResult> {
        require(json.isNotBlank()) { "Indexer returned an empty JSON response." }
        require(json.toByteArray(Charsets.UTF_8).size <= MAX_JSON_BYTES) { "Indexer JSON exceeds the safety limit." }
        require(maxResults in 1..MAX_RESULTS) { "Invalid result limit." }
        require(baseUrl.startsWith("https://", true) || baseUrl.startsWith("http://", true)) { "Base URL must use HTTP or HTTPS." }
        val root = try { org.json.JSONTokener(json).nextValue() } catch (e: Exception) {
            throw IllegalArgumentException("Invalid JSON response.", e)
        }
        val selector = definition.rowSelector ?: throw IllegalArgumentException("Definition has no row selector.")
        val selectedRows = resolve(root, selector, allowWildcard = true)
        // Cardigann JSON APIs often return an envelope (for example data) whose
        // actual result records live in a named child array (for example attributes).
        val rows = definition.rowAttribute?.takeIf(String::isNotBlank)?.let { attribute ->
            selectedRows.flatMap { selected ->
                resolve(selected, attribute, allowWildcard = true).flatMap(::expandRows)
            }
        } ?: selectedRows
        return rows.take(maxResults).mapNotNull { row ->
            val title = value(row, definition.fields["title"], baseUrl)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val download = value(row, definition.fields["download"], baseUrl)
            val magnet = value(row, definition.fields["magnet"], baseUrl)
            val details = value(row, definition.fields["details"], baseUrl)
            val magnetUrl = listOfNotNull(magnet, download).firstOrNull { it.startsWith("magnet:", true) }
            val downloadUrl = listOfNotNull(download, magnet).firstOrNull { it.isNotBlank() && !it.startsWith("magnet:", true) }
            IndexerSearchResult(
                id = magnetUrl ?: downloadUrl ?: details ?: (title + "|" + definition.id),
                title = title,
                indexer = definition.name,
                sizeBytes = value(row, definition.fields["size"], baseUrl)?.let(::parseSize),
                seeders = value(row, definition.fields["seeders"], baseUrl)?.toIntOrNull(),
                leechers = value(row, definition.fields["leechers"], baseUrl)?.toIntOrNull(),
                magnetUrl = magnetUrl,
                downloadUrl = downloadUrl,
                infoUrl = details,
                publishDate = value(row, definition.fields["date"], baseUrl)
            )
        }
    }

    /** A Cardigann row attribute can point to an array envelope or a single row object. */
    private fun expandRows(value: Any?): List<Any?> = when (value) {
        is JSONArray -> (0 until value.length()).map(value::opt)
        is List<*> -> value
        else -> listOf(value)
    }

    private fun value(row: Any?, spec: Map<String, Any?>?, baseUrl: String): String? {
        if (spec == null) return null
        val selector = spec["selector"]?.toString()?.takeIf(String::isNotBlank) ?: return null
        val found = resolve(row, selector, allowWildcard = false).firstOrNull() ?: return null
        val raw = if (found == JSONObject.NULL) return null else found.toString().trim()
        if (raw.isBlank()) return null
        return if (spec["attribute"]?.toString() in setOf("href", "src")) {
            try { URI(baseUrl).resolve(raw).toString() } catch (_: Exception) { raw }
        } else raw
    }

    private fun resolve(root: Any?, selector: String, allowWildcard: Boolean): List<Any?> {
        var current = listOf(root)
        val path = selector.trim().removePrefix("$").removePrefix(".")
        if (path.isBlank()) return current
        val tokens = Regex("""[^.\[\]]+|\[\*\]|\[(\d+)\]""").findAll(path).map { match ->
            if (match.value == "[*]") "*" else match.groups[1]?.value ?: match.value
        }.toList()
        require(tokens.isNotEmpty()) { "Invalid JSON selector: $selector" }
        for (token in tokens) {
            if (token == "*") {
                require(allowWildcard) { "Wildcard is not allowed in a field selector." }
                current = current.flatMap { item ->
                    when (item) {
                        is JSONArray -> (0 until item.length()).map { item.opt(it) }
                        is List<*> -> item
                        else -> emptyList()
                    }
                }
            } else {
                current = current.mapNotNull { item ->
                    when (item) {
                        is JSONObject -> if (item.has(token)) item.opt(token) else null
                        is JSONArray -> token.toIntOrNull()?.let { if (it in 0 until item.length()) item.opt(it) else null }
                        is Map<*, *> -> item[token]
                        is List<*> -> token.toIntOrNull()?.let(item::getOrNull)
                        else -> null
                    }
                }
            }
            if (current.isEmpty()) break
        }
        return current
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
        const val MAX_JSON_BYTES = 4 * 1024 * 1024
        const val MAX_RESULTS = 200
    }
}
