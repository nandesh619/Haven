package dev.haven.app

import android.app.Activity
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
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
    private lateinit var output: TextView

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
            text = "Native ARM64 engine and removable-storage compatibility test"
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

        output = TextView(this).apply {
            textSize = 13f
            setPadding(0, 20, 0, 0)
            text = buildStorageReport()
        }
        content.addView(output)

        val scroll = ScrollView(this).apply { addView(content) }
        setContentView(scroll)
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
            try {
                manager?.stop()
            } catch (_: Throwable) {
                // Preserve the original initialization error.
            }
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
                } catch (_: Throwable) {
                    false
                }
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
}
