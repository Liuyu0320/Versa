package com.versa.mobile.player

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
import com.versa.mobile.MainActivity
import com.versa.mobile.R

/**
 * Foreground media playback service keeping Ximalaya audiobooks playing when the
 * screen is turned off or the user switches to another app, with notification controls.
 */
class AudioPlaybackService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> controller?.onTogglePlayPause()
            ACTION_PREV -> controller?.onPrev()
            ACTION_NEXT -> controller?.onNext()
            ACTION_STOP -> {
                controller?.onStopService()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Versa 正在播放" }
                val subtitle = intent.getStringExtra(EXTRA_SUBTITLE).orEmpty()
                val playing = intent.getBooleanExtra(EXTRA_PLAYING, true)
                postNotification(title, subtitle, playing)
            }
        }
        return START_NOT_STICKY
    }

    private fun postNotification(title: String, subtitle: String, playing: Boolean) {
        ensureChannel()
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val togglePi = serviceAction(1, ACTION_TOGGLE)
        val prevPi = serviceAction(2, ACTION_PREV)
        val nextPi = serviceAction(3, ACTION_NEXT)
        val stopPi = serviceAction(4, ACTION_STOP)

        val noIcon: android.graphics.drawable.Icon? = null
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_versa_logo)
            .setContentTitle(title)
            .setContentText(subtitle.ifBlank { if (playing) "后台听书中" else "已暂停" })
            .setContentIntent(openApp)
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(Notification.Action.Builder(noIcon, "上一集", prevPi).build())
            .addAction(Notification.Action.Builder(noIcon, if (playing) "暂停" else "播放", togglePi).build())
            .addAction(Notification.Action.Builder(noIcon, "下一集", nextPi).build())
            .addAction(Notification.Action.Builder(noIcon, "关闭", stopPi).build())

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
            Intent(this, AudioPlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(CHANNEL_ID, "Versa 后台播放", NotificationManager.IMPORTANCE_LOW).apply {
                description = "喜马拉雅听书与后台音频播放控制"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    interface Controller {
        fun onTogglePlayPause()
        fun onPrev()
        fun onNext()
        fun onStopService()
    }

    companion object {
        private const val CHANNEL_ID = "versa_audio_playback"
        private const val NOTIF_ID = 4091
        private const val ACTION_UPDATE = "com.versa.mobile.audio.UPDATE"
        private const val ACTION_TOGGLE = "com.versa.mobile.audio.TOGGLE"
        private const val ACTION_PREV = "com.versa.mobile.audio.PREV"
        private const val ACTION_NEXT = "com.versa.mobile.audio.NEXT"
        private const val ACTION_STOP = "com.versa.mobile.audio.STOP"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_SUBTITLE = "subtitle"
        private const val EXTRA_PLAYING = "playing"

        @Volatile
        var controller: Controller? = null

        fun update(context: Context, title: String, subtitle: String, playing: Boolean) {
            val intent = Intent(context, AudioPlaybackService::class.java)
                .setAction(ACTION_UPDATE)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_SUBTITLE, subtitle)
                .putExtra(EXTRA_PLAYING, playing)
            runCatching {
                context.startForegroundService(intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, AudioPlaybackService::class.java))
            }
        }
    }
}
