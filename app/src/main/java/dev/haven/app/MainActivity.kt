package dev.haven.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var content: LinearLayout
    private lateinit var summary: TextView
    private lateinit var list: LinearLayout
    private lateinit var output: TextView
    private lateinit var addButton: Button
    @Volatile private var rendering = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 28, 28, 28) }
        content.addView(TextView(this).apply {
            text = "HAVEN — MULTI-TORRENT\nVersion ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
            textSize = 23f
        })
        content.addView(TextView(this).apply {
            text = "Multiple simultaneous downloads • SQLite library • v1/v2 duplicate protection"
            textSize = 14f; setPadding(0, 10, 0, 16)
        })
        addButton = Button(this).apply {
            text = "＋ Add .torrent files"
            setOnClickListener { openTorrentPicker() }
        }
        content.addView(addButton)
        content.addView(Button(this).apply {
            text = "Select Media Library Folder"
            setOnClickListener { openLibraryFolderPicker() }
        })
        content.addView(Button(this).apply {
            text = "Scan Media Library"
            setOnClickListener { scanMediaLibrary() }
        })
        content.addView(Button(this).apply {
            text = "Prowlarr Search"
            setOnClickListener { startActivity(Intent(this@MainActivity, dev.haven.app.prowlarr.ProwlarrActivity::class.java)) }
        })
        content.addView(Button(this).apply {
            text = "Native Indexers & Search"
            setOnClickListener { startActivity(Intent(this@MainActivity, dev.haven.app.indexer.NativeIndexerActivity::class.java)) }
        })
        content.addView(Button(this).apply {
            text = "Engine Status"
            setOnClickListener {
                isEnabled = false
                executor.execute {
                    val result = runCatching { TorrentRepository.engineReport() }
                        .getOrElse { "NATIVE ENGINE: FAILED\n${it.javaClass.simpleName}: ${it.message}" }
                    runOnUiThread {
                        if (isUiAlive()) {
                            output.text = result
                            isEnabled = true
                        }
                    }
                }
            }
        })
        summary = TextView(this).apply { textSize = 14f; setPadding(0, 16, 0, 12) }
        content.addView(summary)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)
        output = TextView(this).apply { textSize = 12f; setPadding(0, 18, 0, 0) }
        content.addView(output)
        setContentView(ScrollView(this).apply {
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
        TorrentDownloadService.start(this)
        executor.execute {
            runCatching { TorrentRepository.restore(this) }
            runOnUiThread { if (isUiAlive()) renderTorrents() }
        }
    }

    override fun onStart() {
        super.onStart()
        mainHandler.removeCallbacks(refreshRunnable)
        mainHandler.post(refreshRunnable)
    }

    override fun onStop() {
        mainHandler.removeCallbacks(refreshRunnable)
        super.onStop()
    }

    private fun openLibraryFolderPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_LIBRARY_FOLDER)
    }

    private fun scanMediaLibrary() {
        val rawUri = getSharedPreferences(LIBRARY_PREFS, MODE_PRIVATE).getString(LIBRARY_TREE_URI, null)
        if (rawUri.isNullOrBlank()) {
            output.text = "Select a media library folder first."
            return
        }
        output.text = "Scanning selected folder…"
        executor.execute {
            val report = runCatching {
                val result = dev.haven.app.library.SafLibraryScanner(contentResolver).scan(Uri.parse(rawUri))
                val videos = result.videoFiles
                buildString {
                    appendLine("MEDIA LIBRARY SCAN")
                    appendLine("Files inspected: ${result.files.size}")
                    appendLine("Video files found: ${videos.size}")
                    appendLine("Folders inaccessible: ${result.inaccessibleFolders}")
                    if (result.truncated) appendLine("Scan limit reached (20,000 files); results are partial.")
                    appendLine()
                    videos.take(30).forEach { appendLine("• ${it.displayName}") }
                    if (videos.size > 30) appendLine("…and ${videos.size - 30} more")
                }
            }.getOrElse { "Library scan failed: ${it.message ?: it.javaClass.simpleName}" }
            runOnUiThread { if (isUiAlive()) output.text = report }
        }
    }

    private fun openTorrentPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/x-bittorrent", "application/octet-stream"))
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, REQUEST_TORRENT)
    }

    @Deprecated("Deprecated by Android; retained for compatibility with the platform Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_LIBRARY_FOLDER && resultCode == RESULT_OK && data?.data != null) {
            val uri = data.data!!
            val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
            getSharedPreferences(LIBRARY_PREFS, MODE_PRIVATE).edit()
                .putString(LIBRARY_TREE_URI, uri.toString()).apply()
            output.text = "Library folder selected. Tap Scan Media Library to inspect it."
            return
        }
        if (requestCode != REQUEST_TORRENT || resultCode != RESULT_OK || data == null) return
        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(uris::add) }
        data.data?.let { if (uris.isEmpty()) uris.add(it) }
        if (uris.isEmpty()) { output.text = "No torrent files selected."; return }
        addButton.isEnabled = false
        output.text = "Adding ${uris.size} torrent file(s)…"
        executor.execute {
            val messages = mutableListOf<String>()
            uris.forEach { uri ->
                val temp = File(cacheDir, "incoming-${System.nanoTime()}.torrent")
                try {
                    contentResolver.openInputStream(uri)?.use { input ->
                        dev.haven.app.indexer.HttpSafety.copyBoundedToFile(input, temp, MAX_TORRENT_BYTES, "Torrent file")
                    } ?: throw IllegalArgumentException("Cannot read selected document")
                    require(temp.length() > 0L) { "Selected torrent file is empty." }
                    val (entry, added) = TorrentRepository.add(this, temp)
                    messages += if (added) "Added: ${entry.name}" else "Duplicate: ${entry.name} — existing torrent kept"
                } catch (error: Throwable) {
                    messages += "Failed: ${error.message ?: error.javaClass.simpleName}"
                } finally {
                    temp.delete()
                }
            }
            TorrentDownloadService.refreshNotification()
            runOnUiThread {
                if (isUiAlive()) {
                    addButton.isEnabled = true
                    output.text = messages.joinToString("\n")
                    renderTorrents()
                }
            }
        }
    }

    private fun renderTorrents() {
        if (!isUiAlive() || rendering) return
        rendering = true
        try {
            val entries = TorrentRepository.all()
            list.removeAllViews()
            val active = entries.count { it.state == "DOWNLOADING" }
            summary.text = "LIBRARY: ${entries.size} torrent(s) • $active downloading"
            if (entries.isEmpty()) {
                list.addView(TextView(this).apply { text = "No torrents yet. Tap Add .torrent files to begin."; setPadding(0, 16, 0, 16) })
            }
            entries.forEach { item ->
                val status = runCatching { item.handle.status() }.getOrNull()
                val pct = status?.let { it.progress() * 100.0 } ?: 0.0
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(16, 14, 16, 14)
                    setBackgroundResource(android.R.drawable.dialog_holo_light_frame)
                }
                card.addView(TextView(this).apply { text = item.name; textSize = 17f })
                card.addView(TextView(this).apply {
                    text = "${String.format(Locale.US, "%.1f", pct)}% • ${item.state}\n" +
                        "↓ ${status?.let { formatRate(it.downloadRate().toLong()) } ?: "—"}   " +
                        "↑ ${status?.let { formatRate(it.uploadRate().toLong()) } ?: "—"}\n" +
                        "Peers: ${status?.numPeers() ?: 0} • ${status?.let { formatBytes(it.totalDone()) } ?: "0 B"} / ${status?.let { formatBytes(it.totalWanted()) } ?: "—"}"
                    textSize = 12f; setPadding(0, 6, 0, 8)
                })
                val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                fun control(label: String, action: String) {
                    controls.addView(Button(this).apply {
                        text = label
                        setOnClickListener {
                            if (action == "REMOVE_DIALOG") {
                                AlertDialog.Builder(this@MainActivity)
                                    .setTitle("Remove ${item.name}?")
                                    .setMessage("Keep downloaded data, or delete it too?")
                                    .setNegativeButton("Cancel", null)
                                    .setNeutralButton("Keep files") { _, _ -> runTorrentControl(item.id, "REMOVE_KEEP") }
                                    .setPositiveButton("Delete files") { _, _ -> runTorrentControl(item.id, "REMOVE_DELETE") }
                                    .show()
                            } else {
                                runTorrentControl(item.id, action)
                            }
                        }
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
                control("Pause", "PAUSE")
                control("Resume", "RESUME")
                control("Stop", "STOP")
                control("Remove", "REMOVE_DIALOG")
                card.addView(controls)
                list.addView(card)
                list.addView(TextView(this).apply { text = " " })
            }
        } finally {
            rendering = false
        }
    }

    private fun runTorrentControl(id: String, action: String) {
        executor.execute {
            runCatching { TorrentRepository.control(this@MainActivity, id, action) }
                .onFailure { error ->
                    runOnUiThread { if (isUiAlive()) output.text = "Control failed: ${error.message}" }
                }
            TorrentDownloadService.refreshNotification()
            runOnUiThread { if (isUiAlive()) renderTorrents() }
        }
    }

    private val refreshRunnable = object : Runnable {
        override fun run() {
            if (isUiAlive()) {
                renderTorrents()
                mainHandler.postDelayed(this, REFRESH_INTERVAL_MS)
            }
        }
    }

    private fun isUiAlive(): Boolean = !isFinishing && !isDestroyed

    private fun formatRate(bytes: Long) = "${formatBytes(bytes)}/s"
    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val units = arrayOf("KiB", "MiB", "GiB", "TiB")
        var value = bytes.toDouble(); var index = -1
        do { value /= 1024.0; index++ } while (value >= 1024.0 && index < units.lastIndex)
        return String.format(Locale.US, "%.2f %s", value, units[index])
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        executor.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_TORRENT = 4102
        private const val REQUEST_LIBRARY_FOLDER = 4104
        private const val LIBRARY_PREFS = "haven_media_library"
        private const val LIBRARY_TREE_URI = "tree_uri"
        private const val REQUEST_NOTIFICATIONS = 4103
        private const val REFRESH_INTERVAL_MS = 3000L
        private const val MAX_TORRENT_BYTES = 32L * 1024L * 1024L
    }
}
