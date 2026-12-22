package ru.forktube.app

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
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle

/**
 * Foreground media service keeping WebView audio alive when the screen turns off
 * or the user leaves the app. Relays play/pause/stop actions back via [controlCallback].
 */
class BackgroundPlaybackService : Service() {
    private var mediaSession: MediaSessionCompat? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var currentTitle: String = "ForkTube"
    private var currentSubtitle: String = "Фоновое воспроизведение"
    private var isPlaying: Boolean = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        mediaSession = MediaSessionCompat(this, "ForkTubeSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    controlCallback?.invoke(ControlAction.PLAY)
                }

                override fun onPause() {
                    controlCallback?.invoke(ControlAction.PAUSE)
                }

                override fun onStop() {
                    controlCallback?.invoke(ControlAction.STOP)
                    stopPlaybackService()
                }
            })
            isActive = true
        }
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ForkTube:BackgroundAudio")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_UPDATE -> {
                currentTitle = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: "ForkTube"
                currentSubtitle = intent.getStringExtra(EXTRA_SUBTITLE)?.takeIf { it.isNotBlank() } ?: "Фоновое воспроизведение"
                isPlaying = intent.getBooleanExtra(EXTRA_PLAYING, false)
                updateWakeLock(isPlaying)
                updateMediaSession(currentTitle, currentSubtitle, isPlaying)
                promoteForeground(buildNotification(currentTitle, currentSubtitle, isPlaying))
            }

            ACTION_TOGGLE -> {
                controlCallback?.invoke(if (isPlaying) ControlAction.PAUSE else ControlAction.PLAY)
            }

            ACTION_STOP -> {
                controlCallback?.invoke(ControlAction.STOP)
                stopPlaybackService()
            }
        }
        return START_NOT_STICKY
    }

    private fun updateWakeLock(active: Boolean) {
        val lock = wakeLock ?: return
        if (active && !lock.isHeld) {
            lock.acquire(4 * 60 * 60 * 1000L) // bounded 4h safety timeout
        } else if (!active && lock.isHeld) {
            lock.release()
        }
    }

    private fun updateMediaSession(title: String, subtitle: String, playing: Boolean) {
        val session = mediaSession ?: return
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, subtitle)
                .build()
        )
        val state = if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_STOP
                )
                .setState(state, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, if (playing) 1f else 0f)
                .build()
        )
    }

    private fun promoteForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(title: String, subtitle: String, playing: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val toggleIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, BackgroundPlaybackService::class.java).setAction(ACTION_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, BackgroundPlaybackService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleIcon = if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val toggleLabel = if (playing) "Пауза" else "Воспроизвести"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .addAction(toggleIcon, toggleLabel, toggleIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Закрыть", stopIntent)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession?.sessionToken)
                    .setShowActionsInCompactView(0, 1)
            )
            .build()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Воспроизведение в фоне",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Управление видео и аудио ForkTube в фоновом режиме"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun stopPlaybackService() {
        updateWakeLock(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onDestroy() {
        updateWakeLock(false)
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    enum class ControlAction { PLAY, PAUSE, STOP }

    companion object {
        private const val CHANNEL_ID = "forktube_playback"
        private const val NOTIFICATION_ID = 4021
        private const val ACTION_UPDATE = "ru.forktube.app.ACTION_UPDATE"
        private const val ACTION_TOGGLE = "ru.forktube.app.ACTION_TOGGLE"
        private const val ACTION_STOP = "ru.forktube.app.ACTION_STOP"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_SUBTITLE = "subtitle"
        private const val EXTRA_PLAYING = "playing"

        @Volatile
        var controlCallback: ((ControlAction) -> Unit)? = null

        fun update(context: Context, title: String, subtitle: String, playing: Boolean) {
            val intent = Intent(context, BackgroundPlaybackService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_SUBTITLE, subtitle)
                putExtra(EXTRA_PLAYING, playing)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, BackgroundPlaybackService::class.java))
            }
        }
    }
}
