package com.smartfilemaster.pro.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.smartfilemaster.pro.MainActivity
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.util.AppLanguage

class AudioPlaybackService : Service() {

    private val controller by lazy { AudioPlaybackController.getInstance(applicationContext) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> controller.togglePlayPause()
            ACTION_NEXT -> controller.skipToNext()
            ACTION_PREVIOUS -> controller.skipToPrevious()
            ACTION_STOP -> {
                controller.stopAndRelease()
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val state = controller.state.value
        if (state.currentTrackPath == null) {
            val emptyNotif = buildNotification(state)
            startForegroundCompat(emptyNotif)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification(state)
        if (state.isPlaying) {
            startForegroundCompat(notification)
        } else {
            // Keep notification visible with Play/Stop actions without requiring active foreground lock
            startForegroundCompat(notification)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIFICATION_ID, notification)
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!controller.state.value.isPlaying) {
            controller.stopAndRelease()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun startForegroundCompat(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun ensureNotificationChannel(name: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID)?.name != name) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    name,
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = name
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(state: AudioPlaybackState): Notification {
        val localized = AppLanguage.localizedContext(this)
        ensureNotificationChannel(localized.getString(R.string.audio_channel_name))
        val meta = state.metadata
        val title = meta?.title ?: localized.getString(R.string.app_name)
        val artist = meta?.artist?.takeIf { it.isNotBlank() }
            ?: localized.getString(R.string.audio_unknown_artist)

        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val prevAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_media_previous),
            localized.getString(R.string.cd_previous_track),
            servicePendingIntent(ACTION_PREVIOUS, 101),
        ).build()

        val playPauseAction = Notification.Action.Builder(
            Icon.createWithResource(
                this,
                if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            ),
            localized.getString(R.string.cd_play_pause),
            servicePendingIntent(ACTION_PLAY_PAUSE, 102),
        ).build()

        val nextAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_media_next),
            localized.getString(R.string.cd_next_track),
            servicePendingIntent(ACTION_NEXT, 103),
        ).build()

        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
            localized.getString(R.string.cd_stop_playback),
            servicePendingIntent(ACTION_STOP, 104),
        ).build()

        val mediaStyle = Notification.MediaStyle()
            .setShowActionsInCompactView(0, 1, 2)
        controller.getMediaSessionToken()?.let { token ->
            mediaStyle.setMediaSession(token)
        }

        builder
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(artist)
            .setContentIntent(contentIntent)
            .setOngoing(state.isPlaying)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setStyle(mediaStyle)
            .addAction(prevAction)
            .addAction(playPauseAction)
            .addAction(nextAction)
            .addAction(stopAction)

        meta?.artwork?.let { bmp ->
            builder.setLargeIcon(bmp)
        }

        return builder.build()
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, AudioPlaybackService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL_ID = "audio_playback_channel"
        const val NOTIFICATION_ID = 4102
        const val ACTION_SYNC_NOTIFICATION = "com.smartfilemaster.pro.media.ACTION_SYNC_NOTIFICATION"
        const val ACTION_PLAY_PAUSE = "com.smartfilemaster.pro.media.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.smartfilemaster.pro.media.ACTION_NEXT"
        const val ACTION_PREVIOUS = "com.smartfilemaster.pro.media.ACTION_PREVIOUS"
        const val ACTION_STOP = "com.smartfilemaster.pro.media.ACTION_STOP"
    }
}
