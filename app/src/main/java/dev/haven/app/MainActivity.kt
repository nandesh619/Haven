package dev.haven.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Environment
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.frostwire.jlibtorrent.LibTorrent
import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.SessionHandle
import com.frostwire.jlibtorrent.TorrentInfo
import com.frostwire.jlibtorrent.TorrentFlags
import java.io.File
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var output: TextView
    private lateinit var progressBar: ProgressBar
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var statusPolling = false
    private lateinit var loadTorrentButton: Button
    private lateinit var startButton: Button
    private lateinit var pauseButton: Button
    private lateinit var resumeButton: Button
    private lateinit var stopButton: Button
    private lateinit var removeButton: Button
    private val sessionManager: SessionManager? get() = TorrentDownloadService.sessionManager
    private var torrentHandle: com.frostwire.jlibtorrent.TorrentHandle? = null
    private var savedTorrentFile: File? = null
    private var torrentName: String = ""
    @Volatile private var controlState: String = "NOT STARTED"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 32)
        }
        content.addView(TextView(this).apply {
            text = "HAVEN — TORRENT ENGINE SPIKE\nVersion ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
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
        startButton = Button(this).apply {
            text = "Start download"
            isEnabled = false
            setOnClickListener { startDownload() }
        }
        pauseButton = Button(this).apply {
            text = "Pause"
            isEnabled = false
            setOnClickListener { changeTorrentState("Paused") { it.pause() } }
        }
        resumeButton = Button(this).apply {
            text = "Resume"
            isEnabled = false
            setOnClickListener { changeTorrentState("Downloading") { it.resume() } }
        }
        stopButton = Button(this).apply {
            text = "Stop (keep data)"
            isEnabled = false
            setOnClickListener { changeTorrentState("Stopped — data kept") { it.pause() } }
        }
        removeButton = Button(this).apply {
            text = "Remove torrent"
            isEnabled = false
            setOnClickListener { confirmRemoveTorrent() }
        }
        content.addView(startButton)
        content.addView(pauseButton)
        content.addView(resumeButton)
        content.addView(stopButton)
        content.addView(removeButton)
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progress = 0
            isIndeterminate = false
            setPadding(0, 16, 0, 8)
        }
        content.addView(progressBar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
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
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
        restoreSavedTorrent()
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
        output.text = "Copying selected torrent and parsing metadata…"
        executor.execute {
            val result = inspectTorrent(uri)
            runOnUiThread {
                if (!isFinishing) {
                    output.text = result
                    loadTorrentButton.isEnabled = true
                    startButton.isEnabled = savedTorrentFile != null && torrentHandle == null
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
            val persistentFile = File(filesDir, "torrents").apply { mkdirs() }
            val storedTorrent = File(persistentFile, "selected-" + System.currentTimeMillis() + ".torrent")
            temporaryTorrent.copyTo(storedTorrent, overwrite = true)
            val info = TorrentInfo(storedTorrent)
            try {
                torrentName = info.name()
                savedTorrentFile = storedTorrent
                getSharedPreferences(STATE_PREFS, MODE_PRIVATE).edit()
                    .putString(KEY_TORRENT_PATH, storedTorrent.absolutePath)
                    .putString(KEY_TORRENT_NAME, torrentName)
                    .putString(KEY_CONTROL_STATE, "READY")
                    .apply()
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
                report.appendLine("Ready: tap Start download to begin transferring data.")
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


    private fun startDownload() {
        val torrentFile = savedTorrentFile ?: run {
            output.text = "Select a .torrent file first."
            return
        }
        startButton.isEnabled = false
        output.text = "Starting native torrent session and adding download…"
        executor.execute {
            try {
                TorrentDownloadService.start(this)
                val manager = TorrentDownloadService.ensureSession()
                val info = TorrentInfo(torrentFile)
                try {
                    val destination = File(getExternalFilesDir(null) ?: filesDir, "downloads").apply { mkdirs() }
                    val existing = manager.find(info)
                    val handle = existing ?: run {
                        manager.download(info, destination)
                        manager.find(info)
                    } ?: throw IllegalStateException("libtorrent did not return the newly added torrent handle.")
                    // Manual controls require disabling libtorrent auto-management; otherwise it may resume a paused torrent.
                    handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                    // A newly added torrent is not auto-managed; explicitly resume it so Start works.
                    handle.resume()
                    torrentHandle = handle
                    TorrentDownloadService.publish(handle, torrentName)
                    controlState = "DOWNLOADING"
                    persistTorrentState("DOWNLOADING")
                    val status = handle.status()
                    runOnUiThread {
                        if (!isFinishing) {
                            output.text = "DOWNLOAD ADDED\nName: $torrentName\nDestination: $destination\nProgress: ${"%.1f".format(java.util.Locale.US, status.progress() * 100.0)}%\n\nUse Pause, Resume, Stop or Remove below. Stop keeps downloaded data."
                            pauseButton.isEnabled = true
                            resumeButton.isEnabled = true
                            stopButton.isEnabled = true
                            removeButton.isEnabled = true
                            progressBar.progress = (status.progress() * 1000).toInt().coerceIn(0, 1000)
                            startStatusUpdates()
                        }
                    }
                } finally {
                    info.close()
                }
            } catch (error: Throwable) {
                runOnUiThread {
                    output.text = "DOWNLOAD START FAILED\\n${error.javaClass.simpleName}: ${error.message ?: "No details"}"
                    startButton.isEnabled = true
                }
            }
        }
    }

    private fun changeTorrentState(label: String, action: (com.frostwire.jlibtorrent.TorrentHandle) -> Unit) {
        val handle = torrentHandle ?: return
        listOf(pauseButton, resumeButton, stopButton, removeButton).forEach { it.isEnabled = false }
        executor.execute {
            try {
                action(handle)
                TorrentDownloadService.refreshNotification()
                controlState = label.uppercase(java.util.Locale.US)
                persistTorrentState(controlState)
                val status = handle.status()
                runOnUiThread {
                    if (!isFinishing) {
                        output.text = "TORRENT: $label\nName: $torrentName\nProgress: ${"%.1f".format(java.util.Locale.US, status.progress() * 100.0)}%\nDownloaded: ${formatBytes(status.totalDone())}\n\nStop pauses transfers and keeps data in this app session. Process-restart resume is not implemented yet."
                        pauseButton.isEnabled = true
                        resumeButton.isEnabled = true
                        stopButton.isEnabled = true
                        removeButton.isEnabled = true
                    }
                }
            } catch (error: Throwable) {
                runOnUiThread {
                    output.text = "TORRENT CONTROL FAILED\\n${error.javaClass.simpleName}: ${error.message ?: "No details"}"
                    pauseButton.isEnabled = true
                    resumeButton.isEnabled = true
                    stopButton.isEnabled = true
                    removeButton.isEnabled = true
                }
            }
        }
    }

    private fun confirmRemoveTorrent() {
        val handle = torrentHandle ?: return
        android.app.AlertDialog.Builder(this)
            .setTitle("Remove torrent")
            .setMessage("Keep downloaded files, or delete them too?")
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Keep files") { _, _ -> removeTorrent(handle, false) }
            .setPositiveButton("Delete files") { _, _ -> removeTorrent(handle, true) }
            .show()
    }

    private fun removeTorrent(handle: com.frostwire.jlibtorrent.TorrentHandle, deleteFiles: Boolean) {
        listOf(pauseButton, resumeButton, stopButton, removeButton, startButton).forEach { it.isEnabled = false }
        executor.execute {
            try {
                val manager = sessionManager ?: throw IllegalStateException("Torrent session is not running.")
                if (deleteFiles) {
                    manager.remove(handle, SessionHandle.DELETE_FILES)
                } else {
                    manager.remove(handle)
                }
                torrentHandle = null
                TorrentDownloadService.clearTorrent()
                controlState = "REMOVED"
                getSharedPreferences(STATE_PREFS, MODE_PRIVATE).edit().clear().apply()
                stopStatusUpdates()
                runOnUiThread {
                    if (!isFinishing) {
                        output.text = if (deleteFiles) "Torrent removed and downloaded files deleted." else "Torrent removed. Downloaded files were kept."
                        startButton.isEnabled = savedTorrentFile != null
                    }
                }
            } catch (error: Throwable) {
                runOnUiThread {
                    output.text = "REMOVE FAILED\n${error.javaClass.simpleName}: ${error.message ?: "No details"}"
                    removeButton.isEnabled = true
                }
            }
        }
    }

    private fun persistTorrentState(state: String) {
        val file = savedTorrentFile ?: return
        getSharedPreferences(STATE_PREFS, MODE_PRIVATE).edit()
            .putString(KEY_TORRENT_PATH, file.absolutePath)
            .putString(KEY_TORRENT_NAME, torrentName)
            .putString(KEY_CONTROL_STATE, state)
            .apply()
    }

    /** Re-add the last selected torrent on launch; existing data is checked by libtorrent. */
    private fun restoreSavedTorrent() {
        val prefs = getSharedPreferences(STATE_PREFS, MODE_PRIVATE)
        val path = prefs.getString(KEY_TORRENT_PATH, null) ?: return
        val file = File(path)
        if (!file.isFile) {
            prefs.edit().clear().apply()
            output.text = "Previous torrent metadata was not found. Select the .torrent file again."
            return
        }
        val previousState = prefs.getString(KEY_CONTROL_STATE, "READY") ?: "READY"
        savedTorrentFile = file
        torrentName = prefs.getString(KEY_TORRENT_NAME, file.name) ?: file.name
        output.text = "Restoring previous torrent…"
        startButton.isEnabled = false
        executor.execute {
            try {
                TorrentDownloadService.start(this)
                val manager = TorrentDownloadService.ensureSession()
                val info = TorrentInfo(file)
                try {
                    val destination = File(getExternalFilesDir(null) ?: filesDir, "downloads").apply { mkdirs() }
                    val existing = manager.find(info)
                    val handle = existing ?: run { manager.download(info, destination); manager.find(info) }
                        ?: throw IllegalStateException("libtorrent did not return the restored torrent handle.")
                    handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                    if (previousState == "PAUSED" || previousState.startsWith("STOPPED")) handle.pause()
                    torrentHandle = handle
                    TorrentDownloadService.publish(handle, torrentName)
                    controlState = when {
                        previousState == "PAUSED" -> "PAUSED"
                        previousState.startsWith("STOPPED") -> "STOPPED — DATA KEPT"
                        else -> "DOWNLOADING"
                    }
                    persistTorrentState(controlState)
                    runOnUiThread {
                        if (!isFinishing) {
                            startButton.isEnabled = false
                            pauseButton.isEnabled = true
                            resumeButton.isEnabled = true
                            stopButton.isEnabled = true
                            removeButton.isEnabled = true
                            output.text = "TORRENT RESTORED\nName: $torrentName\nPrevious control state: $controlState\nExisting data will be checked by libtorrent."
                            startStatusUpdates()
                        }
                    }
                } finally { info.close() }
            } catch (error: Throwable) {
                runOnUiThread {
                    if (!isFinishing) {
                        output.text = "TORRENT RESTORE FAILED\n${error.javaClass.simpleName}: ${error.message ?: "No details"}\nSelect the torrent again to retry."
                        startButton.isEnabled = true
                    }
                }
            }
        }
    }
    private fun startStatusUpdates() {
        if (statusPolling) return
        statusPolling = true
        mainHandler.post(statusUpdateRunnable)
    }

    private fun stopStatusUpdates() {
        statusPolling = false
        mainHandler.removeCallbacks(statusUpdateRunnable)
    }

    private val statusUpdateRunnable: Runnable = object : Runnable {
        override fun run() {
            if (!statusPolling || isFinishing) return
            executor.execute {
                val snapshot = try { torrentHandle?.status() } catch (_: Throwable) { null }
                if (snapshot != null) {
                    val progress = (snapshot.progress() * 1000).toInt().coerceIn(0, 1000)
                    val error = snapshot.errorCode()
                    val errorText = if (error.isError()) "\nTorrent error: ${error.message()}" else ""
                    val report = "TORRENT STATUS\nName: $torrentName\nControl: $controlState\nEngine state: ${snapshot.state()}\nProgress: ${"%.1f".format(java.util.Locale.US, snapshot.progress() * 100.0)}%\nDownloaded: ${formatBytes(snapshot.totalDone())} / ${formatBytes(snapshot.totalWanted())}\nDownload: ${formatRate(snapshot.downloadRate().toLong())}\nUpload: ${formatRate(snapshot.uploadRate().toLong())}\nConnected peers: ${snapshot.numPeers()} (connections: ${snapshot.numConnections()})\nSeeds connected: ${snapshot.numSeeds()}\nPeers known: ${snapshot.listPeers()} (seeds known: ${snapshot.listSeeds()})\nTracker: ${snapshot.currentTracker().ifBlank { "waiting for announce / no working tracker yet" }}$errorText"
                    runOnUiThread {
                        if (!isFinishing && statusPolling) {
                            progressBar.progress = progress
                            output.text = report
                        }
                    }
                }
                if (statusPolling && !isFinishing) mainHandler.postDelayed(statusUpdateRunnable, 1000)
            }
        }
    }

    private fun formatRate(bytesPerSecond: Long): String = "${formatBytes(bytesPerSecond)}/s"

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
        stopStatusUpdates()
        executor.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_TORRENT = 4102
        private const val REQUEST_NOTIFICATIONS = 4103
        private const val STATE_PREFS = "haven_download_state"
        private const val KEY_TORRENT_PATH = "torrent_path"
        private const val KEY_TORRENT_NAME = "torrent_name"
        private const val KEY_CONTROL_STATE = "control_state"
        private const val MAX_TORRENT_BYTES = 32L * 1024L * 1024L
        private const val MAX_DISPLAYED_FILES = 100
    }
}
