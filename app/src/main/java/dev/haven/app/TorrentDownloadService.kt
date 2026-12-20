package dev.haven.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.TorrentInfo
import com.frostwire.jlibtorrent.TorrentFlags
import java.io.File
import java.util.Locale

class TorrentDownloadService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onCreate() {
        super.onCreate()
        instance = this
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        handler.post(notificationRefresh)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                torrentHandle?.let { runCatching { it.pause() } }
                getSharedPreferences("haven_download_state", Context.MODE_PRIVATE).edit().putString("control_state", "PAUSED").apply()
            }
            ACTION_RESUME -> {
                torrentHandle?.let { runCatching { it.resume() } }
                getSharedPreferences("haven_download_state", Context.MODE_PRIVATE).edit().putString("control_state", "DOWNLOADING").apply()
            }
        }
        if (torrentHandle == null && intent?.action == null) restorePersistedTorrent()
        refreshNotification()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        instance = null
        super.onDestroy()
    }

    private val notificationRefresh = object : Runnable {
        override fun run() {
            refreshNotification()
            handler.postDelayed(this, 1000L)
        }
    }


    private fun restorePersistedTorrent() {
        runCatching {
            val prefs = getSharedPreferences("haven_download_state", Context.MODE_PRIVATE)
            val path = prefs.getString("torrent_path", null) ?: return
            val file = File(path)
            if (!file.isFile) return
            val info = TorrentInfo(file)
            try {
                val manager = ensureSession()
                val destination = File(getExternalFilesDir(null) ?: filesDir, "downloads").apply { mkdirs() }
                val handle = manager.find(info) ?: run {
                    manager.download(info, destination)
                    manager.find(info)
                } ?: return
                handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                val previous = prefs.getString("control_state", "DOWNLOADING") ?: "DOWNLOADING"
                if (previous == "PAUSED" || previous.startsWith("STOPPED")) handle.pause()
                publish(handle, prefs.getString("torrent_name", info.name()) ?: info.name())
            } finally {
                info.close()
            }
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Haven downloads", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Active torrent download progress and controls"
            notifications.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val status = runCatching { torrentHandle?.status() }.getOrNull()
        val progress = status?.let { (it.progress() * 100).toInt().coerceIn(0, 100) } ?: 0
        val title = torrentName.ifBlank { "Haven download service" }
        val detail = if (status == null) "Download service is ready" else
            "$progress% • ↓ ${formatRate(status.downloadRate().toLong())} • ${status.numPeers()} peers"
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val pause = Notification.Action.Builder(android.R.drawable.ic_media_pause, "Pause", actionIntent(ACTION_PAUSE)).build()
        val resume = Notification.Action.Builder(android.R.drawable.ic_media_play, "Resume", actionIntent(ACTION_RESUME)).build()
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(detail)
            .setContentIntent(open)
            .setOngoing(status != null)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, status == null)
            .addAction(pause)
            .addAction(resume)
            .build()
    }

    private fun actionIntent(action: String): PendingIntent =
        PendingIntent.getService(this, if (action == ACTION_PAUSE) 2 else 3,
            Intent(this, TorrentDownloadService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun formatRate(bytes: Long): String {
        if (bytes < 1024) return "$bytes B/s"
        val units = arrayOf("KiB", "MiB", "GiB")
        var value = bytes.toDouble()
        var index = -1
        do { value /= 1024.0; index++ } while (value >= 1024 && index < units.lastIndex)
        return String.format(Locale.US, "%.1f %s/s", value, units[index])
    }

    companion object {
        private const val CHANNEL_ID = "haven_downloads"
        private const val NOTIFICATION_ID = 4101
        private const val ACTION_PAUSE = "dev.haven.app.action.PAUSE"
        private const val ACTION_RESUME = "dev.haven.app.action.RESUME"
        @Volatile private var instance: TorrentDownloadService? = null
        @Volatile var sessionManager: SessionManager? = null
            private set
        @Volatile var torrentHandle: TorrentHandle? = null
            private set
        @Volatile var torrentName: String = ""

        fun start(context: Context) {
            val intent = Intent(context, TorrentDownloadService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        @Synchronized fun ensureSession(): SessionManager =
            sessionManager ?: SessionManager().also { it.start(); sessionManager = it }

        fun publish(handle: TorrentHandle, name: String) {
            torrentHandle = handle
            torrentName = name
            refreshNotification()
        }

        fun clearTorrent() {
            torrentHandle = null
            torrentName = ""
            refreshNotification()
        }

        fun refreshNotification() {
            instance?.let { service ->
                runCatching { service.notifications.notify(NOTIFICATION_ID, service.buildNotification()) }
            }
        }
    }
}
