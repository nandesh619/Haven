package dev.haven.app.prowlarr

import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.haven.app.TorrentDownloadService
import dev.haven.app.TorrentIdentity
import dev.haven.app.TorrentRepository
import dev.haven.app.indexer.TorznabIndexerCatalog
import dev.haven.app.quality.EnrichedRelease
import dev.haven.app.quality.ReleaseEnricher
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

class ProwlarrActivity : Activity() {
    private val networkExecutor = Executors.newSingleThreadExecutor()
    private val metadataExecutor = Executors.newSingleThreadExecutor()
    private val enricher = ReleaseEnricher()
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
        networkExecutor.execute {
            val result = runCatching { api.testConnection() }
            runOnUiThread {
                if (!isUiAlive()) return@runOnUiThread
                result.onSuccess {
                    status.text = "Connected. ${it.size} indexers; ${it.count { indexer -> indexer.enabled }} enabled."
                }.onFailure {
                    status.text = "Connection failed: " + (it.message ?: "Unknown error")
                }
            }
        }
    }

    private fun importIndexers() {
        val api = runCatching { client() }.getOrElse { status.text = it.message ?: "Invalid settings"; return }
        status.text = "Importing enabled torrent indexers…"
        networkExecutor.execute {
            val result = runCatching { api.importTorrentIndexers() }
            runOnUiThread {
                if (!isUiAlive()) return@runOnUiThread
                result.onSuccess { imported ->
                    val count = TorznabIndexerCatalog.replace(this, imported)
                    status.text = "Imported $count enabled torrent indexer(s) into Haven (encrypted API keys)."
                }.onFailure {
                    status.text = "Import failed: " + (it.message ?: "Unknown error")
                }
            }
        }
    }

    private fun search() {
        val term = query.text.toString().trim()
        if (term.isBlank()) { query.error = "Enter a search term"; return }
        val api = runCatching { client() }.getOrElse { status.text = it.message ?: "Invalid settings"; return }
        status.text = "Searching…"
        networkExecutor.execute {
            val result = runCatching {
                val raw = api.search(term)
                enricher.sortByQualityAndSeeders(
                    items = raw,
                    titleSelector = { it.title },
                    sizeSelector = { it.sizeBytes.takeIf { s -> s > 0L } },
                    seedersSelector = { it.seeders }
                )
            }
            runOnUiThread {
                if (!isUiAlive()) return@runOnUiThread
                result.onSuccess { showResults(it) }
                    .onFailure { status.text = "Search failed: " + (it.message ?: "Unknown error") }
            }
        }
    }

    private fun showResults(items: List<Pair<ProwlarrResult, EnrichedRelease>>) {
        results.removeAllViews()
        val accepted = items.count { it.second.assessment.accepted }
        status.text = "Found ${items.size} result(s) • $accepted matching quality profile."
        items.forEach { (item, enriched) ->
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 12, 12, 12) }
            card.addView(TextView(this).apply { text = item.title; textSize = 16f })
            if (enriched.badgeLine.isNotBlank()) {
                card.addView(TextView(this).apply { text = enriched.badgeLine; textSize = 12f })
            }
            card.addView(TextView(this).apply {
                text = enriched.qualitySummary + "\n" +
                    item.indexer + " • " + readableSize(item.sizeBytes) +
                    " • S: " + (item.seeders?.toString() ?: "?") +
                    " / L: " + (item.leechers?.toString() ?: "?")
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
        val magnet = item.magnetUrl ?: item.downloadUrl?.takeIf { it.startsWith("magnet:", ignoreCase = true) }
        if (magnet != null) {
            val hash = TorrentIdentity.extractMagnetHash(magnet)
            val existing = hash?.let { TorrentRepository.findByHash(it) }
            if (existing != null) {
                status.text = "Already in library: ${existing.name}"
                return
            }
        }
        button.isEnabled = false
        status.text = "Fetching torrent metadata…"
        metadataExecutor.execute {
            val added = runCatching {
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
                } finally {
                    temp.delete()
                }
            }
            runOnUiThread {
                if (!isUiAlive()) return@runOnUiThread
                added.onSuccess {
                    status.text = if (it.second) "Added to Haven: ${it.first.name}" else "Already in library: ${it.first.name}"
                    TorrentDownloadService.refreshNotification()
                }.onFailure {
                    status.text = "Could not add result: " + (it.message ?: "Unknown error")
                    button.isEnabled = true
                }
            }
        }
    }

    private fun isUiAlive(): Boolean = !isFinishing && !isDestroyed

    private fun readableSize(bytes: Long): String {
        if (bytes <= 0) return "Size unknown"
        var value = bytes.toDouble()
        val units = arrayOf("B", "KiB", "MiB", "GiB", "TiB")
        var index = 0
        while (value >= 1024 && index < units.lastIndex) { value /= 1024; index++ }
        return String.format(Locale.US, "%.1f %s", value, units[index])
    }

    override fun onDestroy() {
        networkExecutor.shutdownNow()
        metadataExecutor.shutdownNow()
        super.onDestroy()
    }
}
