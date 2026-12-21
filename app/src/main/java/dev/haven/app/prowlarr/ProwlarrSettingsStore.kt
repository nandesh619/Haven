package dev.haven.app.prowlarr

import android.content.Context
import dev.haven.app.security.SecretStore

data class ProwlarrSettings(val url: String, val apiKey: String)

object ProwlarrSettingsStore {
    private const val PREFS = "haven_prowlarr"

    fun load(context: Context): ProwlarrSettings {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val url = prefs.getString("url", "").orEmpty()
        val storedKey = prefs.getString("api_key", "").orEmpty()
        val key = SecretStore.decrypt(storedKey)
        if (storedKey.isNotEmpty() && !SecretStore.isEncrypted(storedKey) && key.isNotEmpty()) {
            // Migrate legacy plaintext key into Keystore-encrypted form.
            runCatching {
                prefs.edit().putString("api_key", SecretStore.encrypt(key)).apply()
            }
        }
        return ProwlarrSettings(url, key)
    }

    fun save(context: Context, settings: ProwlarrSettings) {
        val encryptedKey = SecretStore.encrypt(settings.apiKey.trim())
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("url", settings.url.trim().trimEnd('/'))
            .putString("api_key", encryptedKey)
            .apply()
    }
}
