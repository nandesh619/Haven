package dev.haven.app.indexer

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor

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
    val requiresLogin: Boolean = false
)

class CardigannDefinitionParser(
    private val maxDefinitionBytes: Int = MAX_DEFINITION_BYTES
) {
    init {
        require(maxDefinitionBytes in 1..MAX_DEFINITION_BYTES)
    }

    fun parse(source: String): CardigannDefinition {
        require(source.isNotBlank()) { "Definition is empty." }
        require(source.toByteArray(Charsets.UTF_8).size <= maxDefinitionBytes) {
            "Definition exceeds the size limit."
        }

        val options = LoaderOptions().apply {
            isAllowDuplicateKeys = false
            maxAliasesForCollections = 20
            codePointLimit = maxDefinitionBytes
            nestingDepthLimit = 40
        }
        val root = Yaml(SafeConstructor(options)).load<Any?>(source) as? Map<*, *>
            ?: throw IllegalArgumentException("Definition root must be a YAML mapping.")

        fun string(key: String, default: String = ""): String =
            root[key]?.toString()?.trim().orEmpty().ifBlank { default }

        val id = string("id")
        val name = string("name")
        require(id.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,79}"))) {
            "Definition has an invalid id."
        }
        require(name.isNotBlank()) { "Definition is missing its name." }

        val links = (root["links"] as? List<*>)
            .orEmpty().mapNotNull { it?.toString()?.trim() }
            .filter { it.startsWith("https://", true) || it.startsWith("http://", true) }
            .distinct()

        val search = root["search"] as? Map<*, *>
            ?: throw IllegalArgumentException("Definition is missing the search section.")
        val pathEntries = (search["paths"] as? List<*>).orEmpty()
        val paths = pathEntries.mapNotNull { item ->
            when (item) {
                is String -> item
                is Map<*, *> -> item["path"]?.toString()
                else -> null
            }
        }.map(String::trim).filter(String::isNotEmpty)
        require(paths.isNotEmpty()) { "Definition has no search paths." }

        val responseTypes = pathEntries.mapNotNull { item ->
            val path = item as? Map<*, *> ?: return@mapNotNull null
            val response = path["response"] as? Map<*, *> ?: return@mapNotNull null
            response["type"]?.toString()?.lowercase()
        }.distinct()

        val inputs = (search["inputs"] as? Map<*, *>).orEmpty().mapNotNull { (key, value) ->
            if (key == null || value == null) null else key.toString() to value.toString()
        }.toMap()

        val rows = search["rows"] as? Map<*, *>
        val rowSelector = rows?.get("selector")?.toString()?.takeIf(String::isNotBlank)
        val rowAttribute = rows?.get("attribute")?.toString()?.takeIf(String::isNotBlank)
        val fields = (search["fields"] as? Map<*, *>).orEmpty().mapNotNull { (key, value) ->
            val field = value as? Map<*, *> ?: return@mapNotNull null
            key?.toString()?.let { it to field.entries.associate { entry ->
                entry.key.toString() to entry.value
            } }
        }.toMap()

        val download = root["download"] as? Map<*, *>
        val downloadSelectors = (download?.get("selectors") as? List<*>).orEmpty()
            .mapNotNull { it as? Map<*, *> }
            .map { item -> item.entries.associate { it.key.toString() to it.value } }

        val headers = (search["headers"] as? Map<*, *>).orEmpty().keys
            .mapNotNull { it?.toString() }.sorted()
        val settings = (root["settings"] as? List<*>).orEmpty()
            .mapNotNull { (it as? Map<*, *>)?.get("name")?.toString() }
        val hasLogin = root["login"] is Map<*, *>

        val unsupported = buildList {
            if (search["inputs"] !is Map<*, *> && search["inputs"] != null) add("non-map search inputs")
            if (search["rows"] != null && rowSelector == null && rowAttribute == null) add("rows without a selector or attribute")
            if (search["fields"] !is Map<*, *>) add("missing or unsupported search fields")
            if (search["keywordsfilters"] != null) add("keywordsfilters")
            if (headers.isNotEmpty()) add("custom search headers")
            if (hasLogin) add("login flow")
            if (inputs.values.any { "{{" in it }) add("templated search inputs require the template evaluator")
            if (paths.any { "{{" in it }) add("templated search paths require the template evaluator")
            if (fields.values.any { field -> field.values.any { it is List<*> } }) {
                add("field filters require the filter pipeline")
            }
            if (fields.values.any { field -> field["selector"]?.toString()?.contains(Regex("""\[[^]]+\]""")) == true }) {
                add("nested JSON/array field selectors")
            }
        }.distinct()

        return CardigannDefinition(
            id = id,
            name = name,
            description = string("description"),
            type = string("type", "unknown"),
            language = string("language", "en"),
            links = links,
            searchPaths = paths,
            searchInputs = inputs,
            rowSelector = rowSelector,
            fields = fields,
            downloadSelectors = downloadSelectors,
            unsupportedFeatures = unsupported,
            responseTypes = responseTypes,
            rowAttribute = rowAttribute,
            searchHeaderNames = headers,
            settingNames = settings,
            requiresLogin = hasLogin
        )
    }

    companion object {
        const val MAX_DEFINITION_BYTES = 512 * 1024
        const val SUPPORTED_SCHEMA = "v11"
    }
}
