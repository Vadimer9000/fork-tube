package ru.forktube.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.forktube.core.PlaybackDiagnosticEntry
import ru.forktube.core.PlaybackDiagnostics
import ru.forktube.core.PlaybackEventStage
import ru.forktube.core.StreamQuality
import ru.forktube.core.SubtitleTrack
import ru.forktube.core.VideoItem
import ru.forktube.core.hasQueryParam

enum class SleepTimerOption(val label: String, val minutes: Int) {
    OFF("Выкл", 0),
    MIN_15("15 мин", 15),
    MIN_30("30 мин", 30),
    MIN_60("60 мин", 60),
    END_OF_VIDEO("До конца видео", -1)
}

/**
 * Shared singleton managing the single native ExoPlayer instance + reactive playback state,
 * backed by [NativePlaybackService] (Media3 MediaSessionService) for background audio.
 *
 * Key guarantees:
 * - Strictly applies each [StreamQuality.headers] / [StreamQuality.audioHeaders] per source
 *   (no global headers or Cookie/Referer leakage between native and web clients).
 * - Supports HLS, DASH, MergingMediaSource (adaptive video+audio), Progressive MP4, and subtitles.
 * - Silently rotates through fallback sources on HTTP 403/410 without flashing transient errors.
 * - Triggers [onReextractNeeded] once when a URL expires or all cached qualities fail with 403/410,
 *   resuming playback at the exact same position.
 */
@OptIn(UnstableApi::class)
object PlayerHub {
    private var exoPlayer: ExoPlayer? = null
    private var appContext: Context? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var fallbackQueue: List<StreamQuality> = emptyList()
    private var activeIndex: Int = 0
    private var activeSpeed: Float = 1.0f
    private var reextractAttemptedForVideoId: String? = null
    private var lastAttemptStartedMs: Long = 0L

    /** Registered by MainActivity to silently re-extract fresh URLs on 403/410 or expiry. */
    @Volatile
    var onReextractNeeded: ((item: VideoItem, resumePositionMs: Long, failedClient: String) -> Unit)? = null

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _isRetryingSource = MutableStateFlow(false)
    val isRetryingSource: StateFlow<Boolean> = _isRetryingSource.asStateFlow()

    private val _loadingStatusText = MutableStateFlow("Загрузка видео…")
    val loadingStatusText: StateFlow<String> = _loadingStatusText.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _bufferedPositionMs = MutableStateFlow(0L)
    val bufferedPositionMs: StateFlow<Long> = _bufferedPositionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _isLiveStream = MutableStateFlow(false)
    val isLiveStream: StateFlow<Boolean> = _isLiveStream.asStateFlow()

    private val _videoAspectRatio = MutableStateFlow(16f / 9f)
    val videoAspectRatio: StateFlow<Float> = _videoAspectRatio.asStateFlow()

    private val _isVerticalVideo = MutableStateFlow(false)
    val isVerticalVideo: StateFlow<Boolean> = _isVerticalVideo.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _errorHttpCode = MutableStateFlow<Int?>(null)
    val errorHttpCode: StateFlow<Int?> = _errorHttpCode.asStateFlow()

    private val _loginRequired = MutableStateFlow(false)
    val loginRequired: StateFlow<Boolean> = _loginRequired.asStateFlow()

    private val _hasEnded = MutableStateFlow(false)
    val hasEnded: StateFlow<Boolean> = _hasEnded.asStateFlow()

    private val _currentQuality = MutableStateFlow<StreamQuality?>(null)
    val currentQuality: StateFlow<StreamQuality?> = _currentQuality.asStateFlow()

    private val _activeSubtitle = MutableStateFlow<SubtitleTrack?>(null)
    val activeSubtitle: StateFlow<SubtitleTrack?> = _activeSubtitle.asStateFlow()

    private val _activeVideo = MutableStateFlow<VideoItem?>(null)
    val activeVideo: StateFlow<VideoItem?> = _activeVideo.asStateFlow()

    private val _isAudioOnly = MutableStateFlow(false)
    val isAudioOnly: StateFlow<Boolean> = _isAudioOnly.asStateFlow()

    private val _isLooping = MutableStateFlow(false)
    val isLooping: StateFlow<Boolean> = _isLooping.asStateFlow()

    private val _sleepTimerOption = MutableStateFlow(SleepTimerOption.OFF)
    val sleepTimerOption: StateFlow<SleepTimerOption> = _sleepTimerOption.asStateFlow()

    private val _sleepDeadlineMs = MutableStateFlow(0L)
    val sleepDeadlineMs: StateFlow<Long> = _sleepDeadlineMs.asStateFlow()

    fun getOrCreatePlayer(context: Context): ExoPlayer {
        appContext = context.applicationContext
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
                        if (state == Player.STATE_READY) {
                            _isRetryingSource.value = false
                            _errorMessage.value = null
                            _errorHttpCode.value = null
                            _hasEnded.value = false
                            val curQ = _currentQuality.value
                            val curItem = _activeVideo.value
                            if (curQ != null && curItem != null && lastAttemptStartedMs > 0L) {
                                PlaybackDiagnostics.record(
                                    PlaybackDiagnosticEntry(
                                        timestampMs = System.currentTimeMillis(),
                                        platform = curItem.platform,
                                        videoId = curItem.id,
                                        stage = PlaybackEventStage.PLAYBACK,
                                        sourceClient = curQ.sourceClient,
                                        streamType = curQ.kind.label,
                                        quality = curQ.shortLabel,
                                        httpCode = 200,
                                        playabilityStatus = "READY",
                                        withAuth = curQ.withAuth,
                                        hasNParam = hasQueryParam(curQ.url, "n"),
                                        streamHost = curQ.url,
                                        latencyMs = System.currentTimeMillis() - lastAttemptStartedMs,
                                        ok = true,
                                        note = "playback started"
                                    )
                                )
                                lastAttemptStartedMs = 0L
                            }
                        }
                        if (state == Player.STATE_ENDED) {
                            _hasEnded.value = true
                            if (_sleepTimerOption.value == SleepTimerOption.END_OF_VIDEO) {
                                cancelSleepTimer()
                                player.pause()
                            }
                        }
                        if (player.duration > 0L && player.duration != C.TIME_UNSET) {
                            _durationMs.value = player.duration
                        }
                    }

                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        if (videoSize.width > 0 && videoSize.height > 0) {
                            val ratio = (videoSize.width * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                            if (ratio.isFinite() && ratio > 0.1f) {
                                _videoAspectRatio.value = ratio
                                _isVerticalVideo.value = ratio < 0.92f
                            }
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        val httpCause = generateSequence<Throwable>(error.cause) { it.cause }
                            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                            .firstOrNull()
                        val httpCode = httpCause?.responseCode
                        val isBadHttp = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                            httpCode == 403 || httpCode == 410 || httpCode == 404

                        val curItem = _activeVideo.value
                        val curQ = _currentQuality.value
                        if (curItem != null) {
                            PlaybackDiagnostics.record(
                                PlaybackDiagnosticEntry(
                                    timestampMs = System.currentTimeMillis(),
                                    platform = curItem.platform,
                                    videoId = curItem.id,
                                    stage = PlaybackEventStage.PLAYBACK,
                                    sourceClient = curQ?.sourceClient.orEmpty(),
                                    streamType = curQ?.kind?.label ?: "-",
                                    quality = curQ?.shortLabel ?: "-",
                                    httpCode = httpCode,
                                    playabilityStatus = error.errorCodeName,
                                    withAuth = curQ?.withAuth == true,
                                    hasNParam = curQ?.url?.let { hasQueryParam(it, "n") } ?: false,
                                    streamHost = curQ?.url.orEmpty(),
                                    latencyMs = if (lastAttemptStartedMs > 0L) System.currentTimeMillis() - lastAttemptStartedMs else 0L,
                                    ok = false,
                                    note = PlaybackDiagnostics.sanitizeText(error.message ?: error.errorCodeName)
                                )
                            )
                        }

                        val ctx = appContext
                        val resumeAt = player.currentPosition.coerceAtLeast(0L)

                        // 1. Try next source in fallback queue silently without flashing HTTP 403
                        val nextIdx = activeIndex + 1
                        if (isBadHttp && ctx != null && curItem != null && nextIdx < fallbackQueue.size) {
                            activeIndex = nextIdx
                            val nextQuality = fallbackQueue[nextIdx]
                            _isRetryingSource.value = true
                            _loadingStatusText.value = "Подбор источника (${nextQuality.sourceClient.ifBlank { nextQuality.kind.label }})…"
                            mainHandler.post {
                                loadStreamInternal(ctx, curItem, nextQuality, resumeAt, activeSpeed, _activeSubtitle.value)
                            }
                            return
                        }

                        // 2. If 403/410 (likely expired signed URL), trigger ONE automatic re-extraction
                        if ((httpCode == 403 || httpCode == 410 || curQ?.isExpired() == true) &&
                            curItem != null &&
                            reextractAttemptedForVideoId != curItem.id
                        ) {
                            val cb = onReextractNeeded
                            if (cb != null) {
                                reextractAttemptedForVideoId = curItem.id
                                _isRetryingSource.value = true
                                _errorMessage.value = null
                                _loadingStatusText.value = "Обновление ссылки на поток…"
                                mainHandler.post {
                                    cb(curItem, resumeAt, curQ?.sourceClient.orEmpty())
                                }
                                return
                            }
                        }

                        val detail = if (httpCode != null) "HTTP $httpCode" else error.errorCodeName
                        _errorHttpCode.value = httpCode
                        _errorMessage.value = "Не удалось воспроизвести поток ($detail)"
                        _isRetryingSource.value = false
                        _isBuffering.value = false
                    }
                })
                exoPlayer = player
            }
    }

    fun playWithFallbacks(
        context: Context,
        item: VideoItem,
        qualities: List<StreamQuality>,
        preferred: StreamQuality,
        startPositionMs: Long = 0L,
        speed: Float = 1.0f,
        subtitle: SubtitleTrack? = _activeSubtitle.value,
        isReextract: Boolean = false
    ) {
        if (!isReextract && _activeVideo.value?.id != item.id) {
            reextractAttemptedForVideoId = null
            _activeSubtitle.value = null
            _loginRequired.value = false
            _isVerticalVideo.value = item.isShort
            _videoAspectRatio.value = if (item.isShort) 9f / 16f else 16f / 9f
        }
        val now = System.currentTimeMillis()
        val ordered = buildList {
            add(preferred)
            qualities.forEach { if (it.url != preferred.url) add(it) }
        }.let { list ->
            val fresh = list.filter { !it.isExpired(now) }
            if (fresh.isNotEmpty()) fresh else list
        }

        // If preferred URL already expired before play, trigger re-extract immediately
        if (preferred.isExpired(now) && ordered.all { it.isExpired(now) } && !isReextract) {
            val cb = onReextractNeeded
            if (cb != null && reextractAttemptedForVideoId != item.id) {
                reextractAttemptedForVideoId = item.id
                _isRetryingSource.value = true
                _loadingStatusText.value = "Обновление истёкшей ссылки…"
                cb(item, startPositionMs, preferred.sourceClient)
                return
            }
        }

        fallbackQueue = ordered
        activeIndex = 0
        activeSpeed = speed.coerceIn(0.5f, 2.5f)
        _isLiveStream.value = item.isLive
        _hasEnded.value = false
        loadStreamInternal(context, item, ordered.first(), startPositionMs, activeSpeed, subtitle)
    }

    fun setUnavailableError(item: VideoItem, message: String, loginRequired: Boolean) {
        _activeVideo.value = item
        _isLiveStream.value = item.isLive
        _durationMs.value = if (item.durationSec > 0L) item.durationSec * 1000L else 0L
        _isBuffering.value = false
        _isRetryingSource.value = false
        _loginRequired.value = loginRequired
        _errorMessage.value = message
    }

    fun setLoadingState(item: VideoItem, statusText: String = "Загрузка видео…") {
        _activeVideo.value = item
        _isLiveStream.value = item.isLive
        _durationMs.value = 0L
        _positionMs.value = 0L
        _bufferedPositionMs.value = 0L
        _errorMessage.value = null
        _errorHttpCode.value = null
        _loginRequired.value = false
        _isRetryingSource.value = false
        _isBuffering.value = true
        _loadingStatusText.value = statusText
        _hasEnded.value = false
        _isVerticalVideo.value = item.isShort
        _videoAspectRatio.value = if (item.isShort) 9f / 16f else 16f / 9f
    }

    fun switchToNextFallbackSource(context: Context): Boolean {
        val item = _activeVideo.value ?: return false
        val nextIdx = activeIndex + 1
        if (nextIdx >= fallbackQueue.size) return false
        activeIndex = nextIdx
        val nextQ = fallbackQueue[nextIdx]
        val pos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _positionMs.value
        _isRetryingSource.value = true
        _loadingStatusText.value = "Переключение на ${nextQ.sourceClient.ifBlank { nextQ.kind.label }}…"
        loadStreamInternal(context, item, nextQ, pos, activeSpeed, _activeSubtitle.value)
        return true
    }

    fun selectSubtitle(context: Context, subtitle: SubtitleTrack?) {
        _activeSubtitle.value = subtitle
        val item = _activeVideo.value ?: return
        val quality = _currentQuality.value ?: return
        val pos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _positionMs.value
        loadStreamInternal(context, item, quality, pos, activeSpeed, subtitle)
    }

    private fun buildHttpFactory(headers: Map<String, String>, fallbackUserAgent: String?): DefaultHttpDataSource.Factory {
        val cleanHeaders = LinkedHashMap<String, String>(headers)
        val ua = cleanHeaders.remove("User-Agent")
            ?: cleanHeaders.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let {
                cleanHeaders.remove(it.key)
                it.value
            }
            ?: fallbackUserAgent
        return DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
            .setDefaultRequestProperties(cleanHeaders)
            .apply {
                if (!ua.isNullOrBlank()) setUserAgent(ua)
            }
    }

    private fun loadStreamInternal(
        context: Context,
        item: VideoItem,
        quality: StreamQuality,
        startPositionMs: Long,
        speed: Float,
        subtitle: SubtitleTrack?
    ) {
        val player = getOrCreatePlayer(context)
        _errorMessage.value = null
        _errorHttpCode.value = null
        _loginRequired.value = false
        _isBuffering.value = true
        _activeVideo.value = item
        _currentQuality.value = quality
        _isLiveStream.value = item.isLive
        lastAttemptStartedMs = System.currentTimeMillis()

        val dsFactory = buildHttpFactory(quality.headers, quality.userAgent)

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

        val baseSource: MediaSource = when {
            quality.isDash || quality.url.contains(".mpd", ignoreCase = true) -> {
                DashMediaSource.Factory(dsFactory).createMediaSource(mediaItem)
            }
            quality.isHls || quality.url.contains(".m3u8", ignoreCase = true) -> {
                HlsMediaSource.Factory(dsFactory).createMediaSource(mediaItem)
            }
            !quality.audioUrl.isNullOrBlank() -> {
                val videoSrc = ProgressiveMediaSource.Factory(dsFactory).createMediaSource(mediaItem)
                val audioHeaders = quality.audioHeaders.ifEmpty { quality.headers }
                val audioDsFactory = buildHttpFactory(audioHeaders, quality.userAgent)
                val audioItem = MediaItem.fromUri(quality.audioUrl!!)
                val audioSrc = ProgressiveMediaSource.Factory(audioDsFactory).createMediaSource(audioItem)
                MergingMediaSource(videoSrc, audioSrc)
            }
            else -> ProgressiveMediaSource.Factory(dsFactory).createMediaSource(mediaItem)
        }

        val finalSource = if (subtitle != null && subtitle.url.isNotBlank()) {
            val subDsFactory = buildHttpFactory(subtitle.headers.ifEmpty { quality.headers }, quality.userAgent)
            val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitle.url))
                .setMimeType(subtitle.mimeType)
                .setLanguage(subtitle.languageCode)
                .setLabel(subtitle.label)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            val subSource = SingleSampleMediaSource.Factory(subDsFactory)
                .createMediaSource(subConfig, C.TIME_UNSET)
            MergingMediaSource(baseSource, subSource)
        } else {
            baseSource
        }

        player.setMediaSource(finalSource)
        player.setPlaybackSpeed(speed.coerceIn(0.5f, 2.5f))
        if (startPositionMs > 2_000L && !item.isLive) {
            player.seekTo(startPositionMs)
        }
        player.prepare()
        player.playWhenReady = true

        runCatching {
            context.startService(Intent(context, NativePlaybackService::class.java))
        }
    }

    fun syncProgress() {
        val p = exoPlayer ?: return
        _positionMs.value = p.currentPosition.coerceAtLeast(0L)
        _bufferedPositionMs.value = p.bufferedPosition.coerceAtLeast(0L)
        if (p.duration > 0L && p.duration != C.TIME_UNSET) {
            _durationMs.value = p.duration
        }
        if (p.isCurrentMediaItemLive) {
            _isLiveStream.value = true
        }
        val deadline = _sleepDeadlineMs.value
        if (deadline > 0L && System.currentTimeMillis() >= deadline) {
            cancelSleepTimer()
            p.pause()
        }
    }

    fun setSleepTimer(option: SleepTimerOption) {
        _sleepTimerOption.value = option
        _sleepDeadlineMs.value = if (option.minutes > 0) {
            System.currentTimeMillis() + option.minutes * 60_000L
        } else 0L
    }

    fun cancelSleepTimer() {
        _sleepTimerOption.value = SleepTimerOption.OFF
        _sleepDeadlineMs.value = 0L
    }

    fun togglePlayPause() {
        val p = exoPlayer ?: return
        if (p.isPlaying) p.pause() else p.play()
    }

    fun pause() {
        exoPlayer?.pause()
    }

    fun play() {
        exoPlayer?.play()
    }

    fun seekBy(deltaMs: Long) {
        val p = exoPlayer ?: return
        val maxDur = p.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: Long.MAX_VALUE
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
        activeSpeed = speed.coerceIn(0.5f, 2.5f)
        exoPlayer?.setPlaybackSpeed(activeSpeed)
    }

    fun setAudioOnly(enabled: Boolean) {
        _isAudioOnly.value = enabled
        val p = exoPlayer ?: return
        p.trackSelectionParameters = p.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, enabled)
            .build()
    }

    fun toggleLoop() {
        val next = !_isLooping.value
        _isLooping.value = next
        exoPlayer?.repeatMode = if (next) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    fun stopAndClear() {
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        fallbackQueue = emptyList()
        activeIndex = 0
        reextractAttemptedForVideoId = null
        _isAudioOnly.value = false
        _activeVideo.value = null
        _currentQuality.value = null
        _activeSubtitle.value = null
        _isPlaying.value = false
        _isBuffering.value = false
        _isRetryingSource.value = false
        _isLiveStream.value = false
        _positionMs.value = 0L
        _bufferedPositionMs.value = 0L
        _durationMs.value = 0L
        _errorMessage.value = null
        _errorHttpCode.value = null
        _loginRequired.value = false
        _hasEnded.value = false
        cancelSleepTimer()
    }

    fun release() {
        exoPlayer?.release()
        exoPlayer = null
        fallbackQueue = emptyList()
        _activeVideo.value = null
        _currentQuality.value = null
        _isPlaying.value = false
        _isBuffering.value = false
        _isRetryingSource.value = false
        _isLiveStream.value = false
    }
}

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
