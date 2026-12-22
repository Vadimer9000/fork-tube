package ru.forktube.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.forktube.core.StreamQuality
import ru.forktube.core.VideoItem
import ru.forktube.core.VideoPlatform

/**
 * Shared singleton managing the single native ExoPlayer instance + reactive playback state,
 * backed by [NativePlaybackService] (Media3 MediaSessionService) for true background audio.
 */
@OptIn(UnstableApi::class)
object PlayerHub {
    private var exoPlayer: ExoPlayer? = null

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _currentQuality = MutableStateFlow<StreamQuality?>(null)
    val currentQuality: StateFlow<StreamQuality?> = _currentQuality.asStateFlow()

    private val _activeVideo = MutableStateFlow<VideoItem?>(null)
    val activeVideo: StateFlow<VideoItem?> = _activeVideo.asStateFlow()

    fun getOrCreatePlayer(context: Context): ExoPlayer {
        exoPlayer?.let { return it }
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        return ExoPlayer.Builder(context.applicationContext)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { player ->
                player.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(playing: Boolean) {
                        _isPlaying.value = playing
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        _isBuffering.value = state == Player.STATE_BUFFERING
                        if (player.duration > 0) _durationMs.value = player.duration
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        _errorMessage.value = "Ошибка воспроизведения (${error.errorCodeName})"
                        _isBuffering.value = false
                    }
                })
                exoPlayer = player
            }
    }

    fun playStream(
        context: Context,
        item: VideoItem,
        quality: StreamQuality,
        startPositionMs: Long = 0L,
        speed: Float = 1.0f
    ) {
        val player = getOrCreatePlayer(context)
        _errorMessage.value = null
        _isBuffering.value = true
        _activeVideo.value = item
        _currentQuality.value = quality

        val referer = when (item.platform) {
            VideoPlatform.RUTUBE -> "https://rutube.ru/"
            VideoPlatform.YOUTUBE -> "https://www.youtube.com/"
        }
        val headers = mapOf("Referer" to referer)
        val dsFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)
            .apply {
                quality.userAgent?.takeIf { it.isNotBlank() }?.let { setUserAgent(it) }
            }

        val metadata = MediaMetadata.Builder()
            .setTitle(item.title)
            .setArtist(item.channelName.ifBlank { item.platform.displayName })
            .setArtworkUri(item.thumbnailUrl.takeIf { it.isNotBlank() }?.let(Uri::parse))
            .build()

        val mediaItem = MediaItem.Builder()
            .setMediaId("${item.platform.storageValue}:${item.id}")
            .setUri(quality.url)
            .setMediaMetadata(metadata)
            .build()

        val source = when {
            quality.isHls || quality.url.contains(".m3u8", ignoreCase = true) -> {
                HlsMediaSource.Factory(dsFactory).createMediaSource(mediaItem)
            }
            !quality.audioUrl.isNullOrBlank() -> {
                val videoSrc = ProgressiveMediaSource.Factory(dsFactory).createMediaSource(mediaItem)
                val audioItem = MediaItem.fromUri(quality.audioUrl!!)
                val audioSrc = ProgressiveMediaSource.Factory(dsFactory).createMediaSource(audioItem)
                MergingMediaSource(videoSrc, audioSrc)
            }
            else -> ProgressiveMediaSource.Factory(dsFactory).createMediaSource(mediaItem)
        }

        player.setMediaSource(source)
        player.setPlaybackSpeed(speed.coerceIn(0.5f, 2.5f))
        if (startPositionMs > 2_000L) {
            player.seekTo(startPositionMs)
        }
        player.prepare()
        player.playWhenReady = true

        // Start foreground MediaSessionService for background audio & lock-screen controls
        runCatching {
            val intent = Intent(context, NativePlaybackService::class.java)
            context.startService(intent)
        }
    }

    fun syncProgress() {
        val p = exoPlayer ?: return
        _positionMs.value = p.currentPosition.coerceAtLeast(0L)
        if (p.duration > 0L) _durationMs.value = p.duration
    }

    fun togglePlayPause() {
        val p = exoPlayer ?: return
        if (p.isPlaying) p.pause() else p.play()
    }

    fun pause() {
        exoPlayer?.pause()
    }

    fun seekBy(deltaMs: Long) {
        val p = exoPlayer ?: return
        val maxDur = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val target = (p.currentPosition + deltaMs).coerceIn(0L, maxDur)
        p.seekTo(target)
        _positionMs.value = target
    }

    fun seekTo(positionMs: Long) {
        val p = exoPlayer ?: return
        val target = positionMs.coerceAtLeast(0L)
        p.seekTo(target)
        _positionMs.value = target
    }

    fun setSpeed(speed: Float) {
        exoPlayer?.setPlaybackSpeed(speed.coerceIn(0.5f, 2.5f))
    }

    fun stopAndClear() {
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        _activeVideo.value = null
        _currentQuality.value = null
        _isPlaying.value = false
        _isBuffering.value = false
        _positionMs.value = 0L
        _durationMs.value = 0L
        _errorMessage.value = null
    }

    fun release() {
        exoPlayer?.release()
        exoPlayer = null
        _activeVideo.value = null
        _currentQuality.value = null
        _isPlaying.value = false
        _isBuffering.value = false
    }
}

/**
 * Media3 foreground service providing lock-screen controls, notification playback controls,
 * Bluetooth/TV media keys, and background audio playback.
 */
@OptIn(UnstableApi::class)
class NativePlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = PlayerHub.getOrCreatePlayer(this)
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }
}
