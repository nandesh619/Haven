package dev.haven.app.prowlarr

import android.content.Context

data class ProwlarrSettings(val url: String, val apiKey: String)

object ProwlarrSettingsStore {
    private const val PREFS = "haven_prowlarr"
    fun load(context: Context): ProwlarrSettings {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return ProwlarrSettings(prefs.getString("url", "").orEmpty(), prefs.getString("api_key", "").orEmpty())
    }
    fun save(context: Context, settings: ProwlarrSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("url", settings.url.trim().trimEnd('/'))
            .putString("api_key", settings.apiKey.trim()).apply()
    }
}
