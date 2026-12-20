package dev.haven.app

import android.content.Context
import com.frostwire.jlibtorrent.SessionHandle
import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.TorrentFlags
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.TorrentInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.LinkedHashMap

data class HavenTorrent(
    val id: String,
    val name: String,
    val filePath: String,
    val v1: String,
    val v2: String,
    var state: String,
    val handle: TorrentHandle
)

object TorrentRepository {
    private const val PREFS = "haven_multi_downloads"
    private const val KEY_ITEMS = "items"
    private val items = LinkedHashMap<String, HavenTorrent>()
    @Volatile private var manager: SessionManager? = null

    @Synchronized fun session(): SessionManager =
        manager ?: SessionManager().also { it.start(); manager = it }

    @Synchronized fun all(): List<HavenTorrent> = items.values.toList()
    @Synchronized fun get(id: String): HavenTorrent? = items[id]

    private fun hash(info: TorrentInfo): Pair<String, String> =
        (info.infoHashV1()?.toString().orEmpty()) to (info.infoHashV2()?.toString().orEmpty())

    private fun identity(v1: String, v2: String): String =
        if (v1.isNotBlank()) "v1:$v1" else "v2:$v2"

    @Synchronized fun add(context: Context, source: File): Pair<HavenTorrent, Boolean> {
        val info = TorrentInfo(source)
        try {
            val (v1, v2) = hash(info)
            require(v1.isNotBlank() || v2.isNotBlank()) { "Torrent has no usable info hash." }
            val duplicate = items.values.firstOrNull {
                (v1.isNotBlank() && it.v1.equals(v1, true)) ||
                    (v2.isNotBlank() && it.v2.equals(v2, true))
            }
            if (duplicate != null) return duplicate to false

            val directory = File(context.filesDir, "torrents").apply { mkdirs() }
            val stored = File(directory, identity(v1, v2).replace(Regex("[^A-Za-z0-9._-]"), "_") + ".torrent")
            if (!stored.exists()) source.copyTo(stored, overwrite = true)
            val destination = File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads").apply { mkdirs() }
            val session = session()
            val handle = session.find(info) ?: run {
                session.download(info, destination)
                session.find(info)
            } ?: throw IllegalStateException("libtorrent did not return the added torrent.")
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.resume()
            val id = identity(v1, v2)
            val entry = HavenTorrent(id, info.name(), stored.absolutePath, v1, v2, "DOWNLOADING", handle)
            items[id] = entry
            persist(context)
            return entry to true
        } finally { info.close() }
    }

    @Synchronized fun restore(context: Context) {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ITEMS, "[]") ?: "[]"
        val array = JSONArray(raw)
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val path = obj.optString("path")
            val file = File(path)
            if (!file.isFile) continue
            runCatching {
                val info = TorrentInfo(file)
                try {
                    val (v1, v2) = hash(info)
                    val id = identity(v1, v2)
                    if (items.containsKey(id)) return@runCatching
                    val destination = File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads").apply { mkdirs() }
                    val session = session()
                    val handle = session.find(info) ?: run { session.download(info, destination); session.find(info) }
                        ?: throw IllegalStateException("Could not restore torrent.")
                    handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                    val state = obj.optString("state", "DOWNLOADING")
                    if (state == "PAUSED" || state.startsWith("STOPPED")) handle.pause() else handle.resume()
                    items[id] = HavenTorrent(id, info.name(), path, v1, v2, state, handle)
                } finally { info.close() }
            }
        }
        persist(context)
    }

    @Synchronized fun control(context: Context, id: String, action: String) {
        val item = items[id] ?: return
        when (action) {
            "PAUSE" -> { item.handle.pause(); item.state = "PAUSED" }
            "RESUME" -> { item.handle.resume(); item.state = "DOWNLOADING" }
            "STOP" -> { item.handle.pause(); item.state = "STOPPED — DATA KEPT" }
            "REMOVE_KEEP" -> { session().remove(item.handle); items.remove(id) }
            "REMOVE_DELETE" -> { session().remove(item.handle, SessionHandle.DELETE_FILES); items.remove(id) }
        }
        persist(context)
    }

    @Synchronized fun persist(context: Context) {
        val array = JSONArray()
        items.values.forEach { item ->
            array.put(JSONObject().put("id", item.id).put("name", item.name)
                .put("path", item.filePath).put("v1", item.v1).put("v2", item.v2).put("state", item.state))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_ITEMS, array.toString()).apply()
    }
}
