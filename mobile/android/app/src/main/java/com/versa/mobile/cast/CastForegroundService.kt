package com.versa.mobile.cast

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.versa.mobile.MainActivity
import com.versa.mobile.R

/**
 * Foreground keep-alive service for active LAN TV casting.
 *
 * Why this is essential:
 * The Go core runs an in-process LAN media proxy (`lanProxy`) that relays headers,
 * cookies, overseas proxy traffic (YouTube / TikTok), CENC decryption (Hongguo),
 * muxed DASH (Bilibili), live FLV->HLS transmuxing (Live), and local novel assets
 * (Fanqie) to the TV over Wi-Fi. Holding a foreground service + partial WakeLock
 * + high-perf WifiLock guarantees the user can freely switch to WeChat, browsers,
 * or games—or turn off the phone screen—without Android freezing the cast relay.
 */
class CastForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> controller?.onCastTogglePlayPause()
            ACTION_SEEK_FWD -> controller?.onCastSeekForward()
            ACTION_NEXT_EP -> controller?.onCastNextEpisode()
            ACTION_STOP -> {
                controller?.onCastStopFromNotification()
                releaseLocks()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                val deviceName = intent.getStringExtra(EXTRA_DEVICE).orEmpty().ifBlank { "智能电视" }
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "正在投屏" }
                val playing = intent.getBooleanExtra(EXTRA_PLAYING, true)
                val isLive = intent.getBooleanExtra(EXTRA_LIVE, false)
                val hasNext = intent.getBooleanExtra(EXTRA_HAS_NEXT, false)
                val isImage = intent.getBooleanExtra(EXTRA_IS_IMAGE, false)
                acquireLocks()
                postNotification(deviceName, title, playing, isLive, hasNext, isImage)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseLocks()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        if (wakeLock == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = runCatching {
                pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Versa:CastRelayWakeLock")?.apply {
                    setReferenceCounted(false)
                }
            }.getOrNull()
        }
        runCatching {
            if (wakeLock?.isHeld == false) wakeLock?.acquire(6L * 60L * 60L * 1000L) // max 6h safety cap
        }

        if (wifiLock == null) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = runCatching {
                wm?.createWifiLock(mode, "Versa:CastRelayWifiLock")?.apply {
                    setReferenceCounted(false)
                }
            }.getOrNull()
        }
        runCatching {
            if (wifiLock?.isHeld == false) wifiLock?.acquire()
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wifiLock = null
    }

    private fun postNotification(
        deviceName: String,
        title: String,
        playing: Boolean,
        isLive: Boolean,
        hasNext: Boolean,
        isImage: Boolean,
    ) {
        ensureChannel()
        val openRemote = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_OPEN_CAST_REMOTE, true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val noIcon: android.graphics.drawable.Icon? = null
        val stateDesc = when {
            isImage -> "画面已投屏 · 切后台不影响电视显示"
            playing -> "播放中 · 可自由切换其他软件"
            else -> "已暂停 · 后台保持连接"
        }
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_versa_logo)
            .setContentTitle("正在投屏 · $deviceName")
            .setContentText("$title — $stateDesc")
            .setContentIntent(openRemote)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)

        if (!isImage) {
            builder.addAction(
                Notification.Action.Builder(noIcon, if (playing) "暂停" else "继续", serviceAction(11, ACTION_TOGGLE)).build(),
            )
            if (hasNext) {
                builder.addAction(
                    Notification.Action.Builder(noIcon, "下一集", serviceAction(12, ACTION_NEXT_EP)).build(),
                )
            } else if (!isLive) {
                builder.addAction(
                    Notification.Action.Builder(noIcon, "快进15s", serviceAction(13, ACTION_SEEK_FWD)).build(),
                )
            }
        }
        builder.addAction(
            Notification.Action.Builder(noIcon, "断开投屏", serviceAction(14, ACTION_STOP)).build(),
        )

        val notification = builder.build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun serviceAction(reqCode: Int, action: String): PendingIntent =
        PendingIntent.getService(
            this,
            reqCode,
            Intent(this, CastForegroundService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(CHANNEL_ID, "Versa 电视投屏", NotificationManager.IMPORTANCE_LOW).apply {
                description = "保持电视投屏流在后台稳定传输，支持在通知栏直接控制"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    interface Controller {
        fun onCastTogglePlayPause()
        fun onCastSeekForward()
        fun onCastNextEpisode()
        fun onCastStopFromNotification()
    }

    companion object {
        const val EXTRA_OPEN_CAST_REMOTE = "com.versa.mobile.OPEN_CAST_REMOTE"
        private const val CHANNEL_ID = "versa_tv_cast"
        private const val NOTIF_ID = 4092
        private const val ACTION_UPDATE = "com.versa.mobile.cast.UPDATE"
        private const val ACTION_TOGGLE = "com.versa.mobile.cast.TOGGLE"
        private const val ACTION_SEEK_FWD = "com.versa.mobile.cast.SEEK_FWD"
        private const val ACTION_NEXT_EP = "com.versa.mobile.cast.NEXT_EP"
        private const val ACTION_STOP = "com.versa.mobile.cast.STOP"
        private const val EXTRA_DEVICE = "device"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_PLAYING = "playing"
        private const val EXTRA_LIVE = "live"
        private const val EXTRA_HAS_NEXT = "has_next"
        private const val EXTRA_IS_IMAGE = "is_image"

        @Volatile
        var controller: Controller? = null

        fun update(
            context: Context,
            deviceName: String,
            title: String,
            playing: Boolean,
            isLive: Boolean,
            hasNext: Boolean,
            isImage: Boolean,
        ) {
            val intent = Intent(context, CastForegroundService::class.java)
                .setAction(ACTION_UPDATE)
                .putExtra(EXTRA_DEVICE, deviceName)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_PLAYING, playing)
                .putExtra(EXTRA_LIVE, isLive)
                .putExtra(EXTRA_HAS_NEXT, hasNext)
                .putExtra(EXTRA_IS_IMAGE, isImage)
            runCatching { context.startForegroundService(intent) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, CastForegroundService::class.java)) }
        }
    }
}
