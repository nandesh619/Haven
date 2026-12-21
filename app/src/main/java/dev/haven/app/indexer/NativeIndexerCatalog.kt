package dev.haven.app.indexer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class StoredCardigannDefinition(
    val definition: CardigannDefinition,
    val source: String,
    val enabled: Boolean,
    val builtIn: Boolean = false
)

/**
 * One catalog for bundled and user-imported Cardigann definitions.
 *
 * Bundled definitions live in the app assets indexers directory. User enable/disable
 * choices are stored separately so app updates can replace definitions without
 * resetting preferences. Bundled entries cannot be removed by the user.
 */
object NativeIndexerCatalog {
    private const val PREFS = "haven_native_indexers"
    private const val KEY = "definitions"
    private const val BUILT_IN_PREFS = "haven_builtin_indexer_state"
    private const val ASSET_DIRECTORY = "indexers"

    fun all(context: Context): List<StoredCardigannDefinition> {
        val bundled = loadBuiltIns(context)
        val imported = loadImported(context)
        val importedIds = imported.mapTo(mutableSetOf()) { it.definition.id }
        return (bundled.filterNot { it.definition.id in importedIds } + imported)
            .sortedBy { it.definition.name.lowercase() }
    }

    private fun loadBuiltIns(context: Context): List<StoredCardigannDefinition> {
        val states = context.getSharedPreferences(BUILT_IN_PREFS, Context.MODE_PRIVATE)
        val parser = CardigannDefinitionParser()
        return runCatching { context.assets.list(ASSET_DIRECTORY).orEmpty().toList() }
            .getOrDefault(emptyList())
            .filter { it.endsWith(".yml", true) || it.endsWith(".yaml", true) }
            .mapNotNull { filename ->
                runCatching {
                    val source = context.assets.open("$ASSET_DIRECTORY/$filename").bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val definition = parser.parse(source)
                    // Bundled catalog is deliberately limited to public, explicitly categorized
                    // torrent sources. Account-based sources are added only after free-access
                    // terms and login support have been verified.
                    if (definition.type != "public" || !definition.supportsRequestedMedia) return@runCatching null
                    StoredCardigannDefinition(
                        definition = definition,
                        source = source,
                        enabled = states.getBoolean(definition.id, true),
                        builtIn = true
                    )
                }.getOrNull()?.let { it }
            }
    }

    private fun loadImported(context: Context): List<StoredCardigannDefinition> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        val array = JSONArray(raw)
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val source = item.optString("source")
            runCatching {
                StoredCardigannDefinition(
                    CardigannDefinitionParser().parse(source),
                    source,
                    item.optBoolean("enabled", true)
                )
            }.getOrNull()
        }
    }

    fun put(context: Context, source: String, definition: CardigannDefinition) {
        val entries = loadImported(context).associateBy { it.definition.id }.toMutableMap()
        entries[definition.id] = StoredCardigannDefinition(definition, source, entries[definition.id]?.enabled ?: true)
        save(context, entries.values)
    }

    fun setEnabled(context: Context, id: String, enabled: Boolean) {
        val builtIn = loadBuiltIns(context).firstOrNull { it.definition.id == id }
        if (builtIn != null) {
            context.getSharedPreferences(BUILT_IN_PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(id, enabled).apply()
            return
        }
        save(context, loadImported(context).map {
            if (it.definition.id == id) it.copy(enabled = enabled) else it
        })
    }

    fun remove(context: Context, id: String) {
        if (loadBuiltIns(context).any { it.definition.id == id }) return
        save(context, loadImported(context).filterNot { it.definition.id == id })
    }

    private fun save(context: Context, entries: Collection<StoredCardigannDefinition>) {
        val array = JSONArray()
        entries.forEach { array.put(JSONObject().put("source", it.source).put("enabled", it.enabled)) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, array.toString()).apply()
    }
}
