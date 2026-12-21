package dev.haven.app

import android.content.Context
import com.frostwire.jlibtorrent.LibTorrent
import com.frostwire.jlibtorrent.SessionHandle
import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.TorrentFlags
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.TorrentInfo
import org.json.JSONArray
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
    private const val LEGACY_PREFS = "haven_multi_downloads"
    private const val LEGACY_KEY_ITEMS = "items"
    private val items = LinkedHashMap<String, HavenTorrent>()
    @Volatile private var manager: SessionManager? = null
    @Volatile private var db: TorrentMetadataDb? = null

    @Synchronized fun session(): SessionManager =
        manager ?: SessionManager().also { it.start(); manager = it }

    private fun database(context: Context): TorrentMetadataDb =
        db ?: TorrentMetadataDb(context.applicationContext).also { db = it }

    @Synchronized fun all(): List<HavenTorrent> = items.values.toList()
    @Synchronized fun get(id: String): HavenTorrent? = items[id]

    @Synchronized fun findByHash(infoHash: String): HavenTorrent? {
        val needle = infoHash.trim().lowercase()
        if (needle.isEmpty()) return null
        return items.values.firstOrNull {
            it.v1.equals(needle, ignoreCase = true) || it.v2.equals(needle, ignoreCase = true)
        }
    }

    @Synchronized fun engineReport(): String {
        val s = session()
        return buildString {
            appendLine("NATIVE ENGINE: RUNNING")
            appendLine("jlibtorrent: ${LibTorrent.jlibtorrentVersion()}")
            appendLine("libtorrent: ${LibTorrent.version()}")
            appendLine("Active torrents: ${items.size}")
            appendLine("Session running: ${s.isRunning}")
            append("ABI: ${android.os.Build.SUPPORTED_ABIS.joinToString()}")
        }
    }

    private fun hash(info: TorrentInfo): Pair<String, String> =
        (info.infoHashV1()?.toString().orEmpty()) to (info.infoHashV2()?.toString().orEmpty())

    private fun findDuplicate(v1: String, v2: String): HavenTorrent? =
        items.values.firstOrNull { TorrentIdentity.matches(it.v1, it.v2, v1, v2) }

    @Synchronized fun add(context: Context, source: File): Pair<HavenTorrent, Boolean> {
        val appContext = context.applicationContext
        val info = TorrentInfo(source)
        try {
            val (v1, v2) = hash(info)
            require(v1.isNotBlank() || v2.isNotBlank()) { "Torrent has no usable info hash." }
            val duplicate = findDuplicate(v1, v2)
            if (duplicate != null) return duplicate to false

            val id = TorrentIdentity.canonicalId(v1, v2)
            val directory = File(appContext.filesDir, "torrents").apply { mkdirs() }
            val stored = File(directory, id.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".torrent")
            if (!stored.exists()) source.copyTo(stored, overwrite = true)
            val destination = File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "downloads")
                .apply { mkdirs() }
            val session = session()
            val handle = session.find(info) ?: run {
                session.download(info, destination)
                session.find(info)
            } ?: throw IllegalStateException("libtorrent did not return the added torrent.")
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.resume()
            val entry = HavenTorrent(id, info.name(), stored.absolutePath, v1, v2, "DOWNLOADING", handle)
            items[id] = entry
            database(appContext).upsert(entry.toRecord())
            return entry to true
        } finally {
            info.close()
        }
    }

    @Synchronized fun restore(context: Context) {
        val appContext = context.applicationContext
        val store = database(appContext)
        migrateLegacyPrefsIfNeeded(appContext, store)
        val records = store.loadAll()
        val destination = File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "downloads")
            .apply { mkdirs() }
        for (record in records) {
            val file = File(record.filePath)
            if (!file.isFile) {
                store.delete(record.id)
                continue
            }
            runCatching {
                val info = TorrentInfo(file)
                try {
                    val (v1, v2) = hash(info)
                    if (v1.isBlank() && v2.isBlank()) return@runCatching
                    // Deduplicate across both v1 and v2 hashes (handles hybrid torrents safely).
                    if (findDuplicate(v1, v2) != null) return@runCatching
                    val id = TorrentIdentity.canonicalId(v1, v2)
                    val session = session()
                    val handle = session.find(info) ?: run {
                        session.download(info, destination)
                        session.find(info)
                    } ?: throw IllegalStateException("Could not restore torrent.")
                    handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                    val state = record.state.ifBlank { "DOWNLOADING" }
                    if (state == "PAUSED" || state.startsWith("STOPPED")) handle.pause() else handle.resume()
                    val entry = HavenTorrent(id, info.name(), record.filePath, v1, v2, state, handle)
                    items[id] = entry
                } finally {
                    info.close()
                }
            }
        }
    }

    @Synchronized fun control(context: Context, id: String, action: String) {
        val appContext = context.applicationContext
        val item = items[id] ?: return
        val store = database(appContext)
        when (action) {
            "PAUSE" -> {
                item.handle.pause()
                item.state = "PAUSED"
                store.upsert(item.toRecord())
            }
            "RESUME" -> {
                item.handle.resume()
                item.state = "DOWNLOADING"
                store.upsert(item.toRecord())
            }
            "STOP" -> {
                item.handle.pause()
                item.state = "STOPPED — DATA KEPT"
                store.upsert(item.toRecord())
            }
            "REMOVE_KEEP" -> {
                session().remove(item.handle)
                items.remove(id)
                store.delete(id)
                runCatching { File(item.filePath).delete() }
            }
            "REMOVE_DELETE" -> {
                session().remove(item.handle, SessionHandle.DELETE_FILES)
                items.remove(id)
                store.delete(id)
                runCatching { File(item.filePath).delete() }
            }
        }
    }

    @Synchronized fun pauseAll(context: Context) {
        all().forEach { control(context, it.id, "PAUSE") }
    }

    @Synchronized fun resumeAll(context: Context) {
        all().forEach { control(context, it.id, "RESUME") }
    }

    private fun migrateLegacyPrefsIfNeeded(context: Context, store: TorrentMetadataDb) {
        val prefs = context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(LEGACY_KEY_ITEMS, null) ?: return
        if (store.loadAll().isEmpty()) {
            runCatching {
                val array = JSONArray(raw)
                val migrated = mutableListOf<StoredTorrentRecord>()
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf(String::isNotBlank) ?: continue
                    val path = obj.optString("path").takeIf(String::isNotBlank) ?: continue
                    migrated += StoredTorrentRecord(
                        id = id,
                        name = obj.optString("name", "Torrent"),
                        filePath = path,
                        v1 = obj.optString("v1"),
                        v2 = obj.optString("v2"),
                        state = obj.optString("state", "DOWNLOADING")
                    )
                }
                if (migrated.isNotEmpty()) store.replaceAll(migrated)
            }
        }
        prefs.edit().remove(LEGACY_KEY_ITEMS).apply()
    }

    private fun HavenTorrent.toRecord() = StoredTorrentRecord(id, name, filePath, v1, v2, state)
}
