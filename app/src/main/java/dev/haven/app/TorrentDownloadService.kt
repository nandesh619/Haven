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
import java.util.Locale
import java.util.concurrent.Executors

class TorrentDownloadService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onCreate() {
        super.onCreate()
        instance = this
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        handler.post(notificationRefresh)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        worker.execute {
            when (action) {
                ACTION_PAUSE_ALL -> runCatching { TorrentRepository.pauseAll(this) }
                ACTION_RESUME_ALL -> runCatching { TorrentRepository.resumeAll(this) }
                null -> runCatching { TorrentRepository.restore(this) }
            }
            refreshNotification()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        worker.shutdownNow()
        instance = null
        super.onDestroy()
    }

    private val notificationRefresh = object : Runnable {
        override fun run() {
            refreshNotification()
            handler.postDelayed(this, REFRESH_INTERVAL_MS)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Haven downloads", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Combined progress for active Haven torrent downloads"
            notifications.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val entries = TorrentRepository.all()
        val active = entries.filter { it.state == "DOWNLOADING" }
        val total = entries.sumOf { runCatching { it.handle.status().totalWanted() }.getOrDefault(0L) }
        val done = entries.sumOf { runCatching { it.handle.status().totalDone() }.getOrDefault(0L) }
        val speed = active.sumOf { runCatching { it.handle.status().downloadRate().toLong() }.getOrDefault(0L) }
        val progress = if (total > 0L) ((done.toDouble() / total) * 100.0).toInt().coerceIn(0, 100) else 0
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pause = Notification.Action.Builder(
            android.R.drawable.ic_media_pause, "Pause all", actionIntent(ACTION_PAUSE_ALL)
        ).build()
        val resume = Notification.Action.Builder(
            android.R.drawable.ic_media_play, "Resume all", actionIntent(ACTION_RESUME_ALL)
        ).build()
        val detail = if (entries.isEmpty()) "No active torrents" else
            "${entries.size} torrents • ${active.size} downloading • ↓ ${formatRate(speed)}"
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Haven downloads")
            .setContentText(detail)
            .setStyle(Notification.BigTextStyle().bigText(detail + if (total > 0) "\nCombined progress: $progress%" else ""))
            .setContentIntent(open)
            .setOngoing(entries.isNotEmpty())
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, total == 0L && entries.isNotEmpty())
            .addAction(pause)
            .addAction(resume)
            .build()
    }

    private fun actionIntent(action: String): PendingIntent =
        PendingIntent.getService(
            this, if (action == ACTION_PAUSE_ALL) 2 else 3,
            Intent(this, TorrentDownloadService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun formatRate(bytes: Long): String {
        if (bytes < 1024) return "$bytes B/s"
        val units = arrayOf("KiB", "MiB", "GiB")
        var value = bytes.toDouble(); var index = -1
        do { value /= 1024.0; index++ } while (value >= 1024 && index < units.lastIndex)
        return String.format(Locale.US, "%.1f %s/s", value, units[index])
    }

    companion object {
        private const val CHANNEL_ID = "haven_downloads"
        private const val NOTIFICATION_ID = 4101
        private const val REFRESH_INTERVAL_MS = 3000L
        private const val ACTION_PAUSE_ALL = "dev.haven.app.action.PAUSE_ALL"
        private const val ACTION_RESUME_ALL = "dev.haven.app.action.RESUME_ALL"
        @Volatile private var instance: TorrentDownloadService? = null

        fun start(context: Context) {
            val intent = Intent(context, TorrentDownloadService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun refreshNotification() {
            instance?.let { service ->
                runCatching { service.notifications.notify(NOTIFICATION_ID, service.buildNotification()) }
            }
        }
    }
}
