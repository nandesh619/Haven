package dev.haven.app.indexer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Local catalog of Torznab endpoints imported from Prowlarr. */
object TorznabIndexerCatalog {
    private const val PREFS = "haven_indexer_catalog"
    private const val KEY = "indexers"

    fun all(context: Context): List<TorznabIndexer> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        val array = JSONArray(raw)
        return (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val name = item.optString("name").trim()
            val endpoint = item.optString("baseUrl").trim()
            if (name.isBlank() || !(endpoint.startsWith("http://") || endpoint.startsWith("https://"))) null
            else TorznabIndexer(name, endpoint, item.optString("apiKey"), item.optBoolean("enabled", true))
        }
    }

    fun replace(context: Context, indexers: List<TorznabIndexer>): Int {
        val unique = indexers.distinctBy { it.baseUrl.trim().lowercase() }
        val array = JSONArray()
        unique.forEach { item ->
            array.put(JSONObject().put("name", item.name).put("baseUrl", item.baseUrl)
                .put("apiKey", item.apiKey).put("enabled", item.enabled))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, array.toString()).apply()
        return unique.size
    }
}
