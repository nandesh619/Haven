package dev.haven.app.prowlarr

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.haven.app.TorrentDownloadService
import dev.haven.app.TorrentRepository
import dev.haven.app.indexer.TorznabIndexerCatalog
import java.io.File
import java.util.concurrent.Executors

class ProwlarrActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var url: EditText
    private lateinit var apiKey: EditText
    private lateinit var query: EditText
    private lateinit var status: TextView
    private lateinit var results: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val saved = ProwlarrSettingsStore.load(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        root.addView(TextView(this).apply { text = "PROWLARR"; textSize = 24f })
        url = EditText(this).apply { hint = "Prowlarr URL (http://host:9696)"; setSingleLine(true); setText(saved.url) }
        apiKey = EditText(this).apply { hint = "API key"; setSingleLine(true); setText(saved.apiKey); inputType = 129 }
        query = EditText(this).apply { hint = "Search movies or TV"; setSingleLine(true) }
        root.addView(url); root.addView(apiKey)
        root.addView(Button(this).apply { text = "Save & Test Connection"; setOnClickListener { connect() } })
        root.addView(Button(this).apply { text = "Import enabled torrent indexers"; setOnClickListener { importIndexers() } })
        root.addView(query)
        root.addView(Button(this).apply { text = "Search"; setOnClickListener { search() } })
        status = TextView(this).apply { text = "Configure your Prowlarr server."; setPadding(0, 12, 0, 12) }
        root.addView(status)
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(results)
        setContentView(ScrollView(this).apply {
            addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
    }

    private fun client(): ProwlarrClient {
        val settings = ProwlarrSettings(url.text.toString(), apiKey.text.toString())
        require(settings.url.isNotBlank() && settings.apiKey.isNotBlank()) { "Enter both URL and API key." }
        ProwlarrSettingsStore.save(this, settings)
        return ProwlarrClient(settings.url, settings.apiKey)
    }

    private fun connect() {
        val api = runCatching { client() }.getOrElse { status.text = it.message ?: "Invalid settings"; return }
        status.text = "Connecting…"
        worker.execute {
            val result = runCatching { api.testConnection() }
            runOnUiThread {
                result.onSuccess { status.text = "Connected. " + it.size + " indexers; " + it.count { indexer -> indexer.enabled } + " enabled." }
                    .onFailure { status.text = "Connection failed: " + (it.message ?: "Unknown error") }
            }
        }
    }

    private fun importIndexers() {
        val api = runCatching { client() }.getOrElse { status.text = it.message ?: "Invalid settings"; return }
        status.text = "Importing enabled torrent indexers…"
        worker.execute {
            val result = runCatching { api.importTorrentIndexers() }
            runOnUiThread {
                result.onSuccess { imported ->
                    val count = TorznabIndexerCatalog.replace(this, imported)
                    status.text = "Imported $count enabled torrent indexer(s) into Haven. Stored locally."
                }.onFailure { status.text = "Import failed: " + (it.message ?: "Unknown error") }
            }
        }
    }

    private fun search() {
        val term = query.text.toString().trim()
        if (term.isBlank()) { query.error = "Enter a search term"; return }
        val api = runCatching { client() }.getOrElse { status.text = it.message ?: "Invalid settings"; return }
        status.text = "Searching…"
        worker.execute {
            val result = runCatching { api.search(term) }
            runOnUiThread {
                result.onSuccess { showResults(it) }
                    .onFailure { status.text = "Search failed: " + (it.message ?: "Unknown error") }
            }
        }
    }

    private fun showResults(items: List<ProwlarrResult>) {
        results.removeAllViews()
        status.text = "Found " + items.size + " result(s)."
        items.forEach { item ->
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 12, 12, 12) }
            card.addView(TextView(this).apply { text = item.title; textSize = 16f })
            card.addView(TextView(this).apply {
                text = item.indexer + " • " + readableSize(item.sizeBytes) +
                    "\nSeeders: " + (item.seeders?.toString() ?: "?") +
                    " • Leechers: " + (item.leechers?.toString() ?: "?")
                textSize = 12f
            })
            val download = Button(this).apply {
                text = "Download with Haven"
                isEnabled = item.magnetUrl != null || item.downloadUrl != null
                setOnClickListener { addResult(item, this) }
            }
            card.addView(download)
            results.addView(card)
            results.addView(TextView(this).apply { text = " " })
        }
    }

    private fun addResult(item: ProwlarrResult, button: Button) {
        button.isEnabled = false
        status.text = "Fetching torrent metadata…"
        worker.execute {
            val added = runCatching {
                val magnet = item.magnetUrl ?: item.downloadUrl?.takeIf { it.startsWith("magnet:", ignoreCase = true) }
                val temp = File(cacheDir, "prowlarr-" + System.nanoTime() + ".torrent")
                try {
                    if (magnet != null) {
                        val metadata = TorrentRepository.session().fetchMagnet(magnet, 90, cacheDir)
                            ?: throw IllegalStateException("Could not fetch magnet metadata within 90 seconds. Check seeders and DHT connectivity.")
                        temp.writeBytes(metadata)
                    } else {
                        val settings = ProwlarrSettingsStore.load(this)
                        ProwlarrClient(settings.url, settings.apiKey).downloadTorrent(item, temp)
                    }
                    TorrentRepository.add(this, temp)
                } finally { temp.delete() }
            }
            runOnUiThread {
                added.onSuccess {
                    status.text = if (it.second) "Added to Haven: " + it.first.name else "Already in library: " + it.first.name
                    TorrentDownloadService.refreshNotification()
                }.onFailure {
                    status.text = "Could not add result: " + (it.message ?: "Unknown error")
                    button.isEnabled = true
                }
            }
        }
    }

    private fun readableSize(bytes: Long): String {
        if (bytes <= 0) return "Size unknown"
        var value = bytes.toDouble()
        val units = arrayOf("B", "KiB", "MiB", "GiB", "TiB")
        var index = 0
        while (value >= 1024 && index < units.lastIndex) { value /= 1024; index++ }
        return String.format(java.util.Locale.US, "%.1f %s", value, units[index])
    }

    override fun onDestroy() { worker.shutdown(); super.onDestroy() }
}
