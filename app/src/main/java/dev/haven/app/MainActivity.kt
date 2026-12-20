package dev.haven.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.frostwire.jlibtorrent.LibTorrent
import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.TorrentInfo
import java.io.File
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var output: TextView
    private lateinit var loadTorrentButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 32)
        }
        content.addView(TextView(this).apply {
            text = "HAVEN — TORRENT ENGINE SPIKE"
            textSize = 22f
        })
        content.addView(TextView(this).apply {
            text = "Native ARM64 engine, torrent metadata and storage compatibility test"
            textSize = 14f
            setPadding(0, 12, 0, 20)
        })
        content.addView(Button(this).apply {
            text = "Run native engine test"
            setOnClickListener {
                isEnabled = false
                output.text = "Testing native library and session startup…"
                executor.execute {
                    val result = runEngineTest()
                    runOnUiThread {
                        output.text = result
                        isEnabled = true
                    }
                }
            }
        })
        loadTorrentButton = Button(this).apply {
            text = "Load .torrent and inspect metadata"
            setOnClickListener { openTorrentPicker() }
        }
        content.addView(loadTorrentButton)
        output = TextView(this).apply {
            textSize = 13f
            setPadding(0, 20, 0, 0)
            text = buildStorageReport()
        }
        content.addView(output)
        val scroll = ScrollView(this).apply {
            addView(content, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        setContentView(scroll)
    }

    private fun openTorrentPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/x-bittorrent", "application/octet-stream"))
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_TORRENT)
    }

    @Deprecated("Deprecated by Android; retained for compatibility with the platform Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_TORRENT || resultCode != RESULT_OK) return
        val uri = data?.data ?: run {
            output.text = "No torrent file was selected."
            return
        }
        loadTorrentButton.isEnabled = false
        output.text = "Copying selected torrent into app cache and parsing metadata…"
        executor.execute {
            val result = inspectTorrent(uri)
            runOnUiThread {
                if (!isFinishing) {
                    output.text = result
                    loadTorrentButton.isEnabled = true
                }
            }
        }
    }

    private fun inspectTorrent(uri: Uri): String {
        val temporaryTorrent = File(cacheDir, "selected-" + System.nanoTime() + ".torrent")
        return try {
            val input = contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("Android could not open the selected document.")
            input.use { source ->
                temporaryTorrent.outputStream().use { destination -> source.copyTo(destination) }
            }
            val length = temporaryTorrent.length()
            if (length <= 0L) throw IllegalArgumentException("The selected file is empty.")
            if (length > MAX_TORRENT_BYTES) {
                throw IllegalArgumentException("Torrent file is larger than the 32 MiB safety limit.")
            }
            val info = TorrentInfo(temporaryTorrent)
            try {
                val files = info.files()
                val report = StringBuilder()
                report.appendLine("TORRENT METADATA: PARSED")
                report.appendLine("Name: ${info.name()}")
                report.appendLine("Files: ${files.numFiles()}")
                report.appendLine("Total size: ${formatBytes(info.totalSize())}")
                report.appendLine("Info hash v1: ${info.infoHashV1()?.toString() ?: "not present"}")
                report.appendLine("Info hash v2: ${info.infoHashV2()?.toString() ?: "not present"}")
                report.appendLine()
                report.appendLine("FILE LIST")
                val displayCount = minOf(files.numFiles(), MAX_DISPLAYED_FILES)
                for (index in 0 until displayCount) {
                    report.appendLine("${index + 1}. ${files.filePath(index)}")
                    report.appendLine("   ${formatBytes(files.fileSize(index))}")
                }
                if (files.numFiles() > displayCount) {
                    report.appendLine("… and ${files.numFiles() - displayCount} more files")
                }
                report.appendLine()
                report.appendLine("RESULT: METADATA PARSE PASSED")
                report.toString()
            } finally {
                info.close()
            }
        } catch (error: Throwable) {
            "TORRENT METADATA: FAILED\n${error.javaClass.simpleName}: ${error.message ?: "No details"}"
        } finally {
            temporaryTorrent.delete()
        }
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val units = arrayOf("KiB", "MiB", "GiB", "TiB")
        var value = bytes.toDouble()
        var unit = -1
        do {
            value /= 1024.0
            unit++
        } while (value >= 1024.0 && unit < units.lastIndex)
        return String.format(java.util.Locale.US, "%.2f %s", value, units[unit])
    }

    private fun runEngineTest(): String {
        val report = StringBuilder()
        var manager: SessionManager? = null
        try {
            report.appendLine("NATIVE LIBRARY: LOADED")
            report.appendLine("jlibtorrent: ${LibTorrent.jlibtorrentVersion()}")
            report.appendLine("libtorrent: ${LibTorrent.version()}")
            report.appendLine("revision: ${LibTorrent.revision()}")
            report.appendLine("ABI: ${android.os.Build.SUPPORTED_ABIS.joinToString()}")
            manager = SessionManager()
            manager.start()
            report.appendLine()
            report.appendLine("SESSION START: SUCCESS")
            report.appendLine("Native libtorrent session initialized.")
            manager.stop()
            manager = null
            report.appendLine("SESSION STOP: SUCCESS")
            report.appendLine()
            report.appendLine("RESULT: ENGINE SMOKE TEST PASSED")
        } catch (error: Throwable) {
            try { manager?.stop() } catch (_: Throwable) { }
            report.appendLine()
            report.appendLine("RESULT: FAILED")
            report.appendLine("${error.javaClass.name}: ${error.message}")
            error.stackTrace.take(8).forEach { report.appendLine("  at $it") }
        }
        report.appendLine()
        report.append(buildStorageReport())
        return report.toString()
    }

    private fun buildStorageReport(): String {
        val report = StringBuilder()
        report.appendLine("STORAGE LOCATIONS")
        report.appendLine("Internal: ${getExternalFilesDir(null)?.absolutePath ?: "unavailable"}")
        getExternalFilesDirs(null).forEachIndexed { index, directory ->
            if (directory == null) {
                report.appendLine("External[$index]: unavailable")
            } else {
                val removable = Environment.isExternalStorageRemovable(directory)
                val probe = File(directory, "haven-storage-probe.tmp")
                val writable = try {
                    probe.writeText("Haven storage test")
                    probe.delete()
                } catch (_: Throwable) { false }
                report.appendLine("External[$index]: ${directory.absolutePath}")
                report.appendLine("  removable=$removable writable=$writable")
            }
        }
        return report.toString()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_TORRENT = 4102
        private const val MAX_TORRENT_BYTES = 32L * 1024L * 1024L
        private const val MAX_DISPLAYED_FILES = 100
    }
}
