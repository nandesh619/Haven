package dev.haven.app.indexer

import java.util.Locale

/**
 * Shared bounded field-filter and size-parsing helpers for Cardigann HTML and JSON parsers.
 */
object CardigannFieldFilters {
    const val MAX_FILTERS = 8
    private const val MAX_FILTER_PATTERN = 256
    private val SUPPORTED_FILTERS = setOf(
        "trim", "lowercase", "lower", "uppercase", "upper",
        "replace", "re_replace", "split", "prepend", "append"
    )
    // Rejects obvious catastrophic-backtracking patterns like "(a+)+" or "(.*)*".
    private val NESTED_QUANTIFIER = Regex("""\([^)]*[+*][^)]*\)[+*]""")

    fun isSupported(name: String): Boolean = name.lowercase(Locale.ROOT) in SUPPORTED_FILTERS

    fun apply(input: String, rawFilters: Any?): String {
        val filters = rawFilters as? List<*> ?: return input
        require(filters.size <= MAX_FILTERS) { "Too many Cardigann field filters." }
        return filters.fold(input) { current, raw ->
            val filter = raw as? Map<*, *>
                ?: throw IllegalArgumentException("Invalid Cardigann field filter.")
            val name = (filter["name"] ?: filter["type"])?.toString()?.lowercase(Locale.ROOT)
                ?: throw IllegalArgumentException("Cardigann filter is missing its name.")
            val args = filter["args"] as? List<*> ?: emptyList<Any?>()
            when (name) {
                "trim" -> current.trim()
                "lowercase", "lower" -> current.lowercase(Locale.ROOT)
                "uppercase", "upper" -> current.uppercase(Locale.ROOT)
                "replace", "re_replace" -> {
                    require(args.size >= 2) { "replace filter requires pattern and replacement." }
                    val pattern = args[0].toString()
                    require(pattern.length <= MAX_FILTER_PATTERN) { "Filter pattern is too long." }
                    require(!NESTED_QUANTIFIER.containsMatchIn(pattern)) {
                        "Filter regex pattern rejected (nested quantifier risk)."
                    }
                    Regex(pattern).replace(current, args[1].toString())
                }
                "split" -> {
                    require(args.size >= 2) { "split filter requires delimiter and index." }
                    val delimiter = args[0].toString()
                    val index = args[1].toString().toIntOrNull()
                        ?: throw IllegalArgumentException("split filter index must be an integer.")
                    val parts = current.split(delimiter)
                    if (index >= 0) parts.getOrNull(index).orEmpty()
                    else parts.getOrNull(parts.size + index).orEmpty()
                }
                "prepend" -> {
                    require(args.isNotEmpty()) { "prepend filter requires a prefix." }
                    args[0].toString() + current
                }
                "append" -> {
                    require(args.isNotEmpty()) { "append filter requires a suffix." }
                    current + args[0].toString()
                }
                else -> throw IllegalArgumentException("Unsupported Cardigann field filter: $name")
            }
        }
    }

    fun parseSize(raw: String): Long? {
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
}
