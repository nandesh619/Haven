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
import com.frostwire.jlibtorrent.LibTorrent
import com.frostwire.jlibtorrent.SessionManager
import java.io.File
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
            text = "Multiple simultaneous downloads • hash-based duplicate protection • persistent library"
            textSize = 14f; setPadding(0, 10, 0, 16)
        })
        addButton = Button(this).apply {
            text = "＋ Add .torrent files"
            setOnClickListener { openTorrentPicker() }
        }
        content.addView(addButton)
        content.addView(Button(this).apply {
            text = "Prowlarr Search"
            setOnClickListener { startActivity(Intent(this@MainActivity, dev.haven.app.prowlarr.ProwlarrActivity::class.java)) }
        })
        content.addView(Button(this).apply {
            text = "Native Indexers"
            setOnClickListener { startActivity(Intent(this@MainActivity, dev.haven.app.indexer.NativeIndexerActivity::class.java)) }
        })
        content.addView(Button(this).apply {
            text = "Run native engine test"
            setOnClickListener {
                isEnabled = false
                executor.execute {
                    val result = runCatching {
                        val manager = SessionManager(); manager.start()
                        val report = "NATIVE ENGINE: PASSED\njlibtorrent: ${LibTorrent.jlibtorrentVersion()}\nlibtorrent: ${LibTorrent.version()}\nABI: ${android.os.Build.SUPPORTED_ABIS.joinToString()}"
                        manager.stop(); report
                    }.getOrElse { "NATIVE ENGINE: FAILED\n${it.javaClass.simpleName}: ${it.message}" }
                    runOnUiThread { output.text = result; isEnabled = true }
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
            runOnUiThread { renderTorrents() }
        }
        mainHandler.post(refreshRunnable)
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
                        temp.outputStream().use { output -> input.copyTo(output) }
                    } ?: throw IllegalArgumentException("Cannot read selected document")
                    require(temp.length() in 1..MAX_TORRENT_BYTES) { "Invalid or oversized torrent file (32 MiB limit)." }
                    val (entry, added) = TorrentRepository.add(this, temp)
                    messages += if (added) "Added: ${entry.name}" else "Duplicate: ${entry.name} — existing torrent kept"
                } catch (error: Throwable) {
                    messages += "Failed: ${error.message ?: error.javaClass.simpleName}"
                } finally { temp.delete() }
            }
            TorrentDownloadService.refreshNotification()
            runOnUiThread {
                addButton.isEnabled = true
                output.text = messages.joinToString("\n")
                renderTorrents()
            }
        }
    }

    private fun renderTorrents() {
        if (isFinishing) return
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
                text = "${String.format(java.util.Locale.US, "%.1f", pct)}% • ${item.state}\n" +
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
    }

    private fun runTorrentControl(id: String, action: String) {
        executor.execute {
            runCatching { TorrentRepository.control(this@MainActivity, id, action) }
                .onFailure { error -> runOnUiThread { output.text = "Control failed: ${error.message}" } }
            TorrentDownloadService.refreshNotification()
            runOnUiThread { renderTorrents() }
        }
    }

    private val refreshRunnable = object : Runnable {
        override fun run() {
            if (!isFinishing) {
                if (!rendering) renderTorrents()
                TorrentDownloadService.refreshNotification()
                mainHandler.postDelayed(this, 3000L)
            }
        }
    }

    private fun formatRate(bytes: Long) = "${formatBytes(bytes)}/s"
    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val units = arrayOf("KiB", "MiB", "GiB", "TiB")
        var value = bytes.toDouble(); var index = -1
        do { value /= 1024.0; index++ } while (value >= 1024.0 && index < units.lastIndex)
        return String.format(java.util.Locale.US, "%.2f %s", value, units[index])
    }

    private fun runEngineTest(): String = "Use the native engine test button."
    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        executor.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_TORRENT = 4102
        private const val REQUEST_NOTIFICATIONS = 4103
        private const val MAX_TORRENT_BYTES = 32L * 1024L * 1024L
    }
}
