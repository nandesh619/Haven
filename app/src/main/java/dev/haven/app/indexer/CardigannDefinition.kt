package dev.haven.app.indexer

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.util.Locale

/**
 * Parsed, deliberately small representation of a Prowlarr/Jackett Cardigann v11 definition.
 * The interpreter consumes only declared fields; unsupported definition features are reported
 * instead of being silently ignored.
 */
data class CardigannDefinition(
    val id: String,
    val name: String,
    val description: String,
    val type: String,
    val language: String,
    val links: List<String>,
    val searchPaths: List<String>,
    val searchInputs: Map<String, String>,
    val rowSelector: String?,
    val fields: Map<String, Map<String, Any?>>,
    val downloadSelectors: List<Map<String, Any?>>,
    val unsupportedFeatures: List<String> = emptyList(),
    val responseTypes: List<String> = emptyList(),
    val rowAttribute: String? = null,
    val searchHeaderNames: List<String> = emptyList(),
    val settingNames: List<String> = emptyList(),
    val requiresLogin: Boolean = false,
    val keywordFilters: List<Map<String, Any?>> = emptyList(),
    val categoryPaths: List<String> = emptyList()
) {
    /** True when upstream category metadata explicitly includes Movies, TV, or XXX. */
    val supportsRequestedMedia: Boolean
        get() = categoryPaths.any { it == "Movies" || it.startsWith("Movies/") || it == "TV" || it.startsWith("TV/") || it == "XXX" || it.startsWith("XXX/") }
 {
    /**
     * Features that actually prevent direct search execution right now.
     * Templated inputs/paths and simple JSON array selectors are already handled
     * by [CardigannTemplateEngine] and [CardigannJsonResultParser].
     */
    val blockingFeatures: List<String>
        get() = unsupportedFeatures.filterNot { it in HANDLED_BY_ENGINE }

    val isDirectSearchSupported: Boolean
        get() = links.isNotEmpty() && searchPaths.isNotEmpty() && blockingFeatures.isEmpty()

    companion object {
        private val HANDLED_BY_ENGINE = setOf(
            "templated search inputs require the template evaluator",
            "templated search paths require the template evaluator",
            "nested JSON/array field selectors"
        )
    }
}

class CardigannDefinitionParser(private val maxDefinitionBytes: Int = MAX_DEFINITION_BYTES) {
    init { require(maxDefinitionBytes in 1..MAX_DEFINITION_BYTES) }

    fun parse(source: String): CardigannDefinition {
        require(source.isNotBlank()) { "Definition is empty." }
        require(source.toByteArray(Charsets.UTF_8).size <= maxDefinitionBytes) { "Definition exceeds the size limit." }
        val options = LoaderOptions().apply {
            isAllowDuplicateKeys = false
            maxAliasesForCollections = 20
            codePointLimit = maxDefinitionBytes
            nestingDepthLimit = 40
        }
        val root = Yaml(SafeConstructor(options)).load<Any?>(source) as? Map<*, *>
            ?: throw IllegalArgumentException("Definition root must be a YAML mapping.")
        fun string(key: String, default: String = ""): String = root[key]?.toString()?.trim().orEmpty().ifBlank { default }

        val id = string("id")
        val name = string("name")
        require(id.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,79}"))) { "Definition has an invalid id." }
        require(name.isNotBlank()) { "Definition is missing its name." }
        val links = (root["links"] as? List<*>).orEmpty().mapNotNull { it?.toString()?.trim() }
            .filter { it.startsWith("https://", true) || it.startsWith("http://", true) }.distinct()
        val search = root["search"] as? Map<*, *> ?: throw IllegalArgumentException("Definition is missing the search section.")
        val pathEntries = (search["paths"] as? List<*>).orEmpty()
        val paths = pathEntries.mapNotNull { item -> when (item) {
            is String -> item
            is Map<*, *> -> item["path"]?.toString()
            else -> null
        } }.map(String::trim).filter(String::isNotEmpty)
        require(paths.isNotEmpty()) { "Definition has no search paths." }
        val responseTypes = pathEntries.mapNotNull { item ->
            val response = (item as? Map<*, *>)?.get("response") as? Map<*, *> ?: return@mapNotNull null
            response["type"]?.toString()?.lowercase(Locale.ROOT)
        }.distinct()
        val inputs = (search["inputs"] as? Map<*, *>).orEmpty().mapNotNull { (key, value) ->
            if (key == null || value == null) null else key.toString() to value.toString()
        }.toMap()
        val rows = search["rows"] as? Map<*, *>
        val rowSelector = rows?.get("selector")?.toString()?.takeIf(String::isNotBlank)
        val rowAttribute = rows?.get("attribute")?.toString()?.takeIf(String::isNotBlank)
        val fields = (search["fields"] as? Map<*, *>).orEmpty().mapNotNull { (key, value) ->
            val field = value as? Map<*, *> ?: return@mapNotNull null
            key?.toString()?.let { it to field.entries.associate { entry -> entry.key.toString() to entry.value } }
        }.toMap()
        val download = root["download"] as? Map<*, *>
        val downloadSelectors = (download?.get("selectors") as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
            .map { item -> item.entries.associate { it.key.toString() to it.value } }
        val keywordFilters = (search["keywordsfilters"] as? List<*>).orEmpty().mapNotNull { item ->
            val filter = item as? Map<*, *> ?: return@mapNotNull null
            filter.entries.associate { it.key.toString() to it.value }
        }
        if (keywordFilters.size > CardigannFieldFilters.MAX_FILTERS) {
            throw IllegalArgumentException("Too many Cardigann keyword filters.")
        }
        val headers = (search["headers"] as? Map<*, *>).orEmpty().keys.mapNotNull { it?.toString() }.sorted()
        val settings = (root["settings"] as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.get("name")?.toString() }
        val hasLogin = root["login"] is Map<*, *>
        val caps = root["caps"] as? Map<*, *>
        val categoryPaths = buildList {
            (caps?.get("categorymappings") as? List<*>).orEmpty().forEach { item ->
                val category = (item as? Map<*, *>)?.get("cat")?.toString()?.trim()
                if (!category.isNullOrBlank()) add(category)
            }
            (caps?.get("categories") as? Map<*, *>).orEmpty().values.forEach { value ->
                val category = value?.toString()?.trim()
                if (!category.isNullOrBlank()) add(category)
            }
        }.distinct()
        val unsupported = buildList {
            if (search["inputs"] !is Map<*, *> && search["inputs"] != null) add("non-map search inputs")
            if (search["rows"] != null && rowSelector == null && rowAttribute == null) add("rows without a selector or attribute")
            if (search["fields"] !is Map<*, *>) add("missing or unsupported search fields")
            if (headers.isNotEmpty()) add("custom search headers")
            if (hasLogin) add("login flow")
            if (inputs.values.any { "{{" in it }) add("templated search inputs require the template evaluator")
            if (paths.any { "{{" in it }) add("templated search paths require the template evaluator")
            if (fields.values.any { field -> (field["filters"] as? List<*>)?.any { item ->
                    val filter = item as? Map<*, *> ?: return@any true
                    val filterName = (filter["name"] ?: filter["type"])?.toString().orEmpty()
                    !CardigannFieldFilters.isSupported(filterName)
                } == true }) add("unsupported field filters")
            if (fields.values.any { field -> field["selector"]?.toString()?.contains(Regex("""\[[^]]+]""")) == true }) {
                add("nested JSON/array field selectors")
            }
        }.distinct()
        return CardigannDefinition(id, name, string("description"), string("type", "unknown"), string("language", "en"),
            links, paths, inputs, rowSelector, fields, downloadSelectors, unsupported, responseTypes, rowAttribute,
            headers, settings, hasLogin, keywordFilters, categoryPaths)
    }

    companion object {
        const val MAX_DEFINITION_BYTES = 512 * 1024
        const val SUPPORTED_SCHEMA = "v11"
    }
}
