package com.kozo.parlo.data.packs

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.kozo.parlo.MainActivity
import com.kozo.parlo.ParloApplication
import com.kozo.parlo.domain.model.LanguagePackStatus
import com.kozo.parlo.domain.model.PackDownloadStage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android Foreground Service (type `dataSync`) that keeps offline language pack downloads
 * and archive extraction running uninterrupted when the user swipes up, switches apps,
 * or turns off the screen.
 */
class PackDownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var hadBusyDownload = false
    private var lastNotificationUpdateMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val packManager = (application as ParloApplication).container.packManager

        if (intent?.action == ACTION_CANCEL_ALL) {
            packManager.cancelAllDownloads()
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        // Promote immediately to Foreground Service to satisfy Android 12+/14+ startForeground timing rules
        val initialNotification = buildProgressNotification(
            title = "Downloading offline language pack…",
            detail = "Running in background — you can switch apps safely",
            progressPct = 0,
            indeterminate = true,
        )
        promoteToForeground(initialNotification)
        acquireWakeLock()

        if (observerJob == null) {
            observerJob = serviceScope.launch {
                packManager.packStatuses.collect { statusMap ->
                    val busyPacks = statusMap.values.filter { it.isBusy }
                    if (busyPacks.isNotEmpty()) {
                        hadBusyDownload = true
                        val now = System.currentTimeMillis()
                        if (now - lastNotificationUpdateMs >= 300L) {
                            lastNotificationUpdateMs = now
                            updateProgressNotification(busyPacks)
                        }
                    } else if (hadBusyDownload) {
                        val failed = statusMap.values.filter { it.stage == PackDownloadStage.FAILED }
                        val installedCount = statusMap.values.count { it.isInstalled }
                        if (failed.isNotEmpty()) {
                            postCompletionNotification(
                                title = "Language pack download failed",
                                detail = "${failed.first().language.englishName}: ${failed.first().errorMessage ?: "Tap to retry"}",
                            )
                        } else if (installedCount > 0) {
                            postCompletionNotification(
                                title = "Offline language pack ready",
                                detail = "$installedCount / 6 languages installed for offline translation.",
                            )
                        }
                        stopSelfCleanly()
                    } else {
                        // Started when nothing is busy anymore (e.g. already installed)
                        stopSelfCleanly()
                    }
                }
            }
        }

        return START_NOT_STICKY
    }

    private fun promoteToForeground(notification: Notification) {
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID_PROGRESS, notification, fgType)
    }

    private fun updateProgressNotification(busyPacks: List<LanguagePackStatus>) {
        val primary = busyPacks.first()
        val pct = (primary.progress * 100f).toInt().coerceIn(0, 100)
        val stageVerb = when (primary.stage) {
            PackDownloadStage.EXTRACTING -> "Extracting"
            PackDownloadStage.VERIFYING -> "Installing"
            else -> "Downloading"
        }
        val extraSuffix = if (busyPacks.size > 1) " (+${busyPacks.size - 1} more)" else ""
        val title = "$stageVerb ${primary.language.englishName}$extraSuffix · $pct%"
        val detail = primary.activeComponentLabel ?: "Preparing offline models…"

        val notification = buildProgressNotification(
            title = title,
            detail = detail,
            progressPct = pct,
            indeterminate = false,
        )
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID_PROGRESS, notification)
    }

    private fun buildProgressNotification(
        title: String,
        detail: String,
        progressPct: Int,
        indeterminate: Boolean,
    ): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val cancelIntent = Intent(this, PackDownloadForegroundService::class.java).apply {
            action = ACTION_CANCEL_ALL
        }
        val cancelPending = PendingIntent.getService(
            this,
            1,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(100, progressPct, indeterminate)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPending)
            .build()
    }

    private fun postCompletionNotification(title: String, detail: String) {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            2,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(detail)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.notify(NOTIFICATION_ID_RESULT, notification) }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Parlo::PackDownloadWakeLock").apply {
            setReferenceCounted(false)
            // Safe 30-minute cap so WakeLock can never leak indefinitely
            acquire(30L * 60L * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
    }

    private fun stopSelfCleanly() {
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Offline Language Pack Downloads",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows progress while downloading and installing offline translation packs in the background."
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "parlo_pack_downloads"
        private const val NOTIFICATION_ID_PROGRESS = 4101
        private const val NOTIFICATION_ID_RESULT = 4102
        const val ACTION_START = "com.kozo.parlo.action.START_PACK_DOWNLOAD"
        const val ACTION_CANCEL_ALL = "com.kozo.parlo.action.CANCEL_ALL_PACK_DOWNLOADS"

        fun start(context: Context) {
            val intent = Intent(context.applicationContext, PackDownloadForegroundService::class.java).apply {
                action = ACTION_START
            }
            runCatching {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }
        }
    }
}
