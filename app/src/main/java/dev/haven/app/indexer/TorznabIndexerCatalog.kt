package dev.haven.app.indexer

import android.content.Context
import dev.haven.app.security.SecretStore
import org.json.JSONArray
import org.json.JSONObject

/** Local catalog of Torznab endpoints imported from Prowlarr, with encrypted API keys. */
object TorznabIndexerCatalog {
    private const val PREFS = "haven_indexer_catalog"
    private const val KEY = "indexers"

    fun all(context: Context): List<TorznabIndexer> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        val array = JSONArray(raw)
        var migrated = false
        val indexers = (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val name = item.optString("name").trim()
            val endpoint = item.optString("baseUrl").trim()
            if (name.isBlank() || !(endpoint.startsWith("http://") || endpoint.startsWith("https://"))) {
                return@mapNotNull null
            }
            val storedKey = item.optString("apiKey")
            if (storedKey.isNotEmpty() && !SecretStore.isEncrypted(storedKey)) {
                migrated = true
            }
            TorznabIndexer(
                name = name,
                baseUrl = endpoint,
                apiKey = SecretStore.decrypt(storedKey),
                enabled = item.optBoolean("enabled", true)
            )
        }
        if (migrated) {
            runCatching { replace(context, indexers) }
        }
        return indexers
    }

    fun replace(context: Context, indexers: List<TorznabIndexer>): Int {
        val unique = indexers.distinctBy { it.baseUrl.trim().lowercase() }
        val array = JSONArray()
        unique.forEach { item ->
            array.put(
                JSONObject()
                    .put("name", item.name)
                    .put("baseUrl", item.baseUrl)
                    .put("apiKey", SecretStore.encrypt(item.apiKey))
                    .put("enabled", item.enabled)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, array.toString())
            .apply()
        return unique.size
    }
}
