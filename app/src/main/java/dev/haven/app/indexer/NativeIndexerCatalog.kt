package dev.haven.app.indexer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class StoredCardigannDefinition(val definition: CardigannDefinition, val source: String, val enabled: Boolean)

object NativeIndexerCatalog {
    private const val PREFS = "haven_native_indexers"
    private const val KEY = "definitions"

    fun all(context: Context): List<StoredCardigannDefinition> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        val array = JSONArray(raw)
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val source = item.optString("source")
            runCatching { StoredCardigannDefinition(CardigannDefinitionParser().parse(source), source, item.optBoolean("enabled", true)) }.getOrNull()
        }.sortedBy { it.definition.name.lowercase() }
    }

    fun put(context: Context, source: String, definition: CardigannDefinition) {
        val entries = all(context).associateBy { it.definition.id }.toMutableMap()
        entries[definition.id] = StoredCardigannDefinition(definition, source, entries[definition.id]?.enabled ?: true)
        save(context, entries.values)
    }

    fun setEnabled(context: Context, id: String, enabled: Boolean) =
        save(context, all(context).map { if (it.definition.id == id) it.copy(enabled = enabled) else it })

    fun remove(context: Context, id: String) = save(context, all(context).filterNot { it.definition.id == id })

    private fun save(context: Context, entries: Collection<StoredCardigannDefinition>) {
        val array = JSONArray()
        entries.forEach { array.put(JSONObject().put("source", it.source).put("enabled", it.enabled)) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, array.toString()).apply()
    }
}
