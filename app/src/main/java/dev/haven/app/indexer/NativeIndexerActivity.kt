package dev.haven.app.indexer

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.haven.app.TorrentDownloadService
import dev.haven.app.TorrentIdentity
import dev.haven.app.TorrentRepository
import dev.haven.app.quality.EnrichedRelease
import dev.haven.app.quality.ReleaseEnricher
import java.io.BufferedInputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

class NativeIndexerActivity : Activity() {
    private val searchExecutor = Executors.newSingleThreadExecutor()
    private val metadataExecutor = Executors.newSingleThreadExecutor()
    private val aggregator = NativeSearchAggregator()
    private val enricher = ReleaseEnricher()

    private lateinit var queryInput: EditText
    private lateinit var searchStatus: TextView
    private lateinit var searchResults: LinearLayout
    private lateinit var catalogStatus: TextView
    private lateinit var catalogList: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        root.addView(TextView(this).apply { text = "NATIVE INDEXERS & SEARCH"; textSize = 23f })
        root.addView(TextView(this).apply {
            text = "One search searches every enabled built-in and added indexer in parallel."
            textSize = 14f; setPadding(0, 8, 0, 14)
        })

        queryInput = EditText(this).apply { hint = "Search across enabled indexers"; setSingleLine(true) }
        root.addView(queryInput)
        root.addView(Button(this).apply { text = "Search all enabled indexers"; setOnClickListener { runSearch() } })
        searchStatus = TextView(this).apply { setPadding(0, 10, 0, 8); textSize = 13f }
        root.addView(searchStatus)
        searchResults = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(searchResults)

        root.addView(TextView(this).apply { text = "INDEXER CATALOG"; textSize = 18f; setPadding(0, 20, 0, 8) })
        root.addView(Button(this).apply { text = "＋ Import Cardigann YAML"; setOnClickListener { openDefinitionPicker() } })
        catalogStatus = TextView(this).apply { setPadding(0, 10, 0, 8); textSize = 13f }
        root.addView(catalogStatus)
        catalogList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(catalogList)

        setContentView(ScrollView(this).apply {
            addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
        renderCatalog()
    }

    private fun runSearch() {
        val term = queryInput.text.toString().trim()
        if (term.isBlank()) { queryInput.error = "Enter a search term"; return }
        searchStatus.text = "Searching enabled indexers…"
        searchResults.removeAllViews()
        searchExecutor.execute {
            val torznab = TorznabIndexerCatalog.all(this).filter { it.enabled }
            val cardigann = NativeIndexerCatalog.all(this)
                .filter { it.enabled && it.definition.isDirectSearchSupported }
            val tasks = buildList {
                torznab.forEach { indexer ->
                    add(IndexerSearchTask(indexer.name) { q -> TorznabClient(indexer).search(q) })
                }
                cardigann.forEach { entry ->
                    add(IndexerSearchTask(entry.definition.name) { q ->
                        CardigannSearchClient(entry.definition).search(q)
                    })
                }
            }
            if (tasks.isEmpty()) {
                runOnUiThread {
                    if (!isUiAlive()) return@runOnUiThread
                    searchStatus.text = "No searchable indexers are enabled yet. Enable a supported indexer in the catalog or add a compatible definition."
                }
                return@execute
            }
            val response = aggregator.search(term, tasks)
            val ranked = enricher.sortByQualityAndSeeders(
                items = response.results,
                titleSelector = { it.title },
                sizeSelector = { it.sizeBytes },
                seedersSelector = { it.seeders }
            )
            runOnUiThread {
                if (!isUiAlive()) return@runOnUiThread
                renderSearchResults(ranked, response)
            }
        }
    }

    private fun renderSearchResults(
        items: List<Pair<IndexerSearchResult, EnrichedRelease>>,
        response: AggregateSearchResponse
    ) {
        searchResults.removeAllViews()
        val accepted = items.count { it.second.assessment.accepted }
        val errorNote = if (response.errors.isEmpty()) "" else
            "\nErrors: " + response.errors.entries.joinToString("; ") { "${it.key}: ${it.value}" }
        searchStatus.text = "Searched ${response.searchedCount} indexer(s) • ${items.size} unique result(s) • $accepted accepted.$errorNote"
        items.forEach { (item, enriched) ->
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 10, 12, 10) }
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
            searchResults.addView(card)
        }
    }

    private fun addResult(item: IndexerSearchResult, button: Button) {
        val magnet = item.magnetUrl ?: item.downloadUrl?.takeIf { it.startsWith("magnet:", ignoreCase = true) }
        if (magnet != null) {
            val hash = TorrentIdentity.extractMagnetHash(magnet)
            val existing = hash?.let { TorrentRepository.findByHash(it) }
            if (existing != null) {
                searchStatus.text = "Already in library: ${existing.name}"
                return
            }
        }
        button.isEnabled = false
        searchStatus.text = "Fetching torrent metadata…"
        metadataExecutor.execute {
            val added = runCatching {
                val temp = File(cacheDir, "native-" + System.nanoTime() + ".torrent")
                try {
                    if (magnet != null) {
                        val metadata = TorrentRepository.session().fetchMagnet(magnet, 90, cacheDir)
                            ?: throw IllegalStateException("Could not fetch magnet metadata within 90 seconds.")
                        temp.writeBytes(metadata)
                    } else {
                        val url = item.downloadUrl ?: throw IllegalStateException("No download URL available.")
                        val safe = HttpSafety.openWithSafeRedirects(
                            initialUrl = url,
                            connectTimeoutMs = 15_000,
                            readTimeoutMs = 60_000,
                            headers = mapOf("User-Agent" to "Haven-Android/0.9")
                        )
                        try {
                            val code = safe.connection.responseCode
                            if (code !in 200..299) throw IllegalStateException("Torrent download failed (HTTP $code).")
                            BufferedInputStream(safe.connection.inputStream).use { input ->
                                HttpSafety.copyBoundedToFile(input, temp, MAX_TORRENT_BYTES, "Torrent download")
                            }
                        } finally {
                            safe.connection.disconnect()
                        }
                    }
                    TorrentRepository.add(this, temp)
                } finally {
                    temp.delete()
                }
            }
            runOnUiThread {
                if (!isUiAlive()) return@runOnUiThread
                added.onSuccess {
                    searchStatus.text = if (it.second) "Added to Haven: ${it.first.name}" else "Already in library: ${it.first.name}"
                    TorrentDownloadService.refreshNotification()
                }.onFailure {
                    searchStatus.text = "Could not add result: " + (it.message ?: "Unknown error")
                    button.isEnabled = true
                }
            }
        }
    }

    private fun openDefinitionPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/yaml", "application/x-yaml", "text/yaml", "text/plain", "application/octet-stream"))
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, REQUEST_DEFINITIONS)
    }

    @Deprecated("Deprecated by Android; retained for compatibility with the platform Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_DEFINITIONS || resultCode != RESULT_OK || data == null) return
        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip -> for (i in 0 until clip.itemCount) uris += clip.getItemAt(i).uri }
        data.data?.let { if (uris.isEmpty()) uris += it }
        catalogStatus.text = "Importing ${uris.size} definition(s)…"
        searchExecutor.execute {
            var imported = 0
            val errors = mutableListOf<String>()
            uris.forEach { uri ->
                runCatching {
                    val bytes = contentResolver.openInputStream(uri)?.use { input ->
                        HttpSafety.readBoundedBytes(input, CardigannDefinitionParser.MAX_DEFINITION_BYTES, "Definition")
                    } ?: throw IllegalArgumentException("Cannot read selected file")
                    val source = String(bytes, Charsets.UTF_8)
                    val definition = CardigannDefinitionParser().parse(source)
                    NativeIndexerCatalog.put(this, source, definition)
                    imported++
                }.onFailure { errors += (it.message ?: it.javaClass.simpleName) }
            }
            runOnUiThread {
                if (!isUiAlive()) return@runOnUiThread
                catalogStatus.text = "Imported $imported definition(s)." +
                    if (errors.isEmpty()) "" else "\nSkipped: " + errors.joinToString("; ")
                renderCatalog()
            }
        }
    }

    private fun renderCatalog() {
        catalogList.removeAllViews()
        val torznabCount = TorznabIndexerCatalog.all(this).count { it.enabled }
        val entries = NativeIndexerCatalog.all(this)
        val directReady = entries.count { it.enabled && it.definition.isDirectSearchSupported }
        catalogList.addView(TextView(this).apply {
            text = "ACTIVE SEARCH SOURCES: $torznabCount Torznab • $directReady Cardigann"
            textSize = 13f; setPadding(0, 4, 0, 10)
        })
        if (entries.isEmpty()) {
            catalogList.addView(TextView(this).apply {
                text = "No Cardigann sources are available yet. Bundled sources will appear here automatically; optional YAML imports remain supported."
                setPadding(0, 6, 0, 12)
            })
            return
        }
        entries.forEach { entry ->
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 10, 12, 10) }
            card.addView(TextView(this).apply { text = entry.definition.name; textSize = 17f })
            val supportNote = if (entry.definition.isDirectSearchSupported) {
                "Ready for direct search"
            } else {
                "Blocked: " + entry.definition.blockingFeatures.ifEmpty { listOf("missing HTTP link or search path") }.joinToString()
            }
            card.addView(TextView(this).apply {
                text = "${entry.definition.type} • ${entry.definition.language} • ${entry.definition.id}\n$supportNote"
                textSize = 12f; setPadding(0, 4, 0, 4)
            })
            card.addView(CheckBox(this).apply {
                text = "Enabled"; isChecked = entry.enabled
                setOnCheckedChangeListener { _, checked ->
                    NativeIndexerCatalog.setEnabled(this@NativeIndexerActivity, entry.definition.id, checked)
                    renderCatalog()
                }
            })
            card.addView(Button(this).apply {
                text = "Remove"
                setOnClickListener { NativeIndexerCatalog.remove(this@NativeIndexerActivity, entry.definition.id); renderCatalog() }
            })
            catalogList.addView(card)
        }
    }

    private fun isUiAlive(): Boolean = !isFinishing && !isDestroyed

    private fun readableSize(bytes: Long?): String {
        if (bytes == null || bytes <= 0L) return "Size unknown"
        var value = bytes.toDouble()
        val units = arrayOf("B", "KiB", "MiB", "GiB", "TiB")
        var index = 0
        while (value >= 1024 && index < units.lastIndex) { value /= 1024; index++ }
        return String.format(Locale.US, "%.1f %s", value, units[index])
    }

    override fun onDestroy() {
        searchExecutor.shutdownNow()
        metadataExecutor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_DEFINITIONS = 4201
        private const val MAX_TORRENT_BYTES = 32L * 1024L * 1024L
    }
}
