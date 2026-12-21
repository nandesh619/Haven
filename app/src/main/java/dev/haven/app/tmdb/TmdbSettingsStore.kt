package dev.haven.app.tmdb

import android.content.Context
import dev.haven.app.security.SecretStore

object TmdbSettingsStore {
    private const val PREFS = "haven_tmdb"
    private const val TOKEN = "read_access_token"

    fun load(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = prefs.getString(TOKEN, "").orEmpty()
        val token = SecretStore.decrypt(stored)
        if (stored.isNotEmpty() && !SecretStore.isEncrypted(stored) && token.isNotEmpty()) {
            prefs.edit().putString(TOKEN, SecretStore.encrypt(token)).apply()
        }
        return token
    }

    fun save(context: Context, token: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(TOKEN, SecretStore.encrypt(token.trim())).apply()
    }
}
