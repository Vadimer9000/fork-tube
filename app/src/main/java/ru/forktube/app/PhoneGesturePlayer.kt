package ru.forktube.app

import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Comment
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import ru.forktube.core.ChannelRef
import ru.forktube.core.ForkTubeColors
import ru.forktube.core.ForkTubeSettings
import ru.forktube.core.LocalPlatformAccent
import ru.forktube.core.SponsorSegment
import ru.forktube.core.StreamQuality
import ru.forktube.core.SubtitleTrack
import ru.forktube.core.VideoDetails
import ru.forktube.core.VideoItem
import ru.forktube.core.buildShareUrl
import ru.forktube.core.parseTimestampToSeconds
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

private enum class GestureHudMode { NONE, BRIGHTNESS, VOLUME, SEEK }

/**
 * Polished YouTube-style native phone player:
 * - Video-only manual brightness (left vertical drag) & ambient light Auto-Brightness (NEVER dims whole app!)
 * - Thin YouTube-style scrubber with buffer bar + SponsorBlock segment markers
 * - Error overlay strictly INSIDE the 16:9 container with Retry / Switch Source / Web Player / Log (+ Sign In only on LOGIN_REQUIRED)
 * - No false "ЭФИР" badge when duration is unknown/errored
 * - Short quality labels in overlay, detailed type/client in quality sheet
 * - Non-duplicated action row under channel (Like/Dislike, Share, Watch Later, Playlist, Copy, Comments, Web)
 * - Clickable timestamps (02:35) and URLs in expandable description
 * - Subtitles (CC) picker + size/background styling, Autoplay next, Sleep timer
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneGestureVideoPlayerScreen(
    settings: ForkTubeSettings,
    details: VideoDetails?,
    isLoadingDetails: Boolean,
    detailsError: String?,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isRetryingSource: Boolean,
    loadingStatusText: String,
    positionMs: Long,
    bufferedPositionMs: Long,
    durationMs: Long,
    isLiveStream: Boolean,
    isVerticalVideo: Boolean,
    playerError: String?,
    loginRequired: Boolean,
    selectedQuality: StreamQuality?,
    activeSubtitle: SubtitleTrack?,
    sponsorSegments: List<SponsorSegment>,
    skippedToastLabel: String?,
    sleepTimerOption: SleepTimerOption,
    isAudioOnly: Boolean,
    isFullscreen: Boolean,
    isSubscribed: Boolean,
    inWatchLater: Boolean,
    inPipMode: Boolean,
    watchLaterIds: Set<String>,
    resumePositions: Map<String, Long>,
    onMinimize: () -> Unit,
    onRetry: () -> Unit,
    onSwitchSource: () -> Unit,
    onSelectQuality: (StreamQuality) -> Unit,
    onSelectSubtitle: (SubtitleTrack?) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onUpdateSettings: ((ForkTubeSettings) -> ForkTubeSettings) -> Unit,
    onToggleAudioOnly: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onToggleSubscribe: (ChannelRef) -> Unit,
    onToggleWatchLater: (VideoItem) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onOpenChannel: (ChannelRef) -> Unit,
    onOpenRelated: (VideoItem) -> Unit,
    onOpenComments: () -> Unit,
    onUndoSponsorSkip: () -> Unit,
    onEnterPip: () -> Unit,
    onOpenSignIn: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenFallbackWeb: (String, String) -> Unit
) {
    val context = LocalContext.current
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    val maxVolume = remember(audioManager) {
        audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
    }
    val accent = LocalPlatformAccent.current

    var controlsVisible by remember { mutableStateOf(true) }
    var controlsLocked by remember { mutableStateOf(false) }
    var descExpanded by remember { mutableStateOf(false) }
    var showQualitySheet by remember { mutableStateOf(false) }
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    // Video-only brightness (auto via ambient light sensor OR manual left-side vertical drag)
    var videoBrightness by remember(settings.videoBrightness) { mutableFloatStateOf(settings.videoBrightness) }
    var autoBrightnessFactor by remember { mutableFloatStateOf(1.0f) }

    // Ambient light sensor strictly scoped to the video player surface!
    DisposableEffect(context, settings.autoBrightnessEnabled) {
        if (!settings.autoBrightnessEnabled) {
            return@DisposableEffect onDispose { }
        }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val lightSensor = sm?.getDefaultSensor(Sensor.TYPE_LIGHT)
        if (sm == null || lightSensor == null) {
            return@DisposableEffect onDispose { }
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val lux = event?.values?.firstOrNull()?.coerceAtLeast(0f) ?: return
                // Smooth logarithmic mapping: dark room (0-10 lux) -> dimmer video (~0.45..0.65),
                // normal room (100 lux) -> ~0.95, bright outdoors (>1000 lux) -> 1.15..1.30
                val normalized = (ln((lux + 2f).toDouble()) / ln(1500.0)).toFloat().coerceIn(0f, 1f)
                val target = 0.42f + normalized * 0.88f
                autoBrightnessFactor = autoBrightnessFactor * 0.75f + target * 0.25f
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sm.registerListener(listener, lightSensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(listener) }
    }

    val effectiveVideoBrightness = if (settings.autoBrightnessEnabled) autoBrightnessFactor else videoBrightness

    // Double-tap seek feedback
    var seekFeedbackSec by remember { mutableIntStateOf(0) }
    var seekFeedbackTrigger by remember { mutableIntStateOf(0) }

    // Drag gesture HUD
    var hudMode by remember { mutableStateOf(GestureHudMode.NONE) }
    var hudPercent by remember { mutableIntStateOf(0) }
    var scrubDeltaMs by remember { mutableLongStateOf(0L) }
    var scrubStartMs by remember { mutableLongStateOf(0L) }

    val effectiveError = playerError ?: detailsError
    val showLoadingSpinner = (isLoadingDetails || isBuffering || isRetryingSource) && effectiveError == null
    val hasActiveError = effectiveError != null && !showLoadingSpinner

    // Auto-hide controls
    LaunchedEffect(controlsVisible, isPlaying, controlsLocked, showQualitySheet, showSubtitleSheet, showSettingsSheet, hasActiveError) {
        if (controlsVisible && isPlaying && !hasActiveError && !showQualitySheet && !showSubtitleSheet && !showSettingsSheet) {
            delay(if (controlsLocked) 2200L else 3600L)
            controlsVisible = false
        }
    }

    // Auto-clear double-tap feedback
    LaunchedEffect(seekFeedbackTrigger) {
        if (seekFeedbackSec != 0) {
            delay(900L)
            seekFeedbackSec = 0
        }
    }

    val videoContainerModifier = Modifier
        .fillMaxWidth()
        .then(
            if (isFullscreen || inPipMode) Modifier.fillMaxSize()
            else Modifier.aspectRatio(if (isVerticalVideo) 9f / 10f else 16f / 9f)
        )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ForkTubeColors.Background)
            .then(if (inPipMode || isFullscreen) Modifier else Modifier.statusBarsPadding())
    ) {
        // Video / Gesture area (error overlay lives strictly INSIDE this container!)
        Box(
            modifier = videoContainerModifier
                .background(Color.Black)
                .pointerInput(controlsLocked, isFullscreen, durationMs, inPipMode, hasActiveError) {
                    if (inPipMode || hasActiveError) return@pointerInput
                    detectTapGestures(
                        onTap = { controlsVisible = !controlsVisible },
                        onDoubleTap = { offset ->
                            if (controlsLocked) return@detectTapGestures
                            val width = size.width.toFloat().coerceAtLeast(1f)
                            when {
                                offset.x < width * 0.34f -> {
                                    PlayerHub.seekBy(-10_000L)
                                    seekFeedbackSec = if (seekFeedbackSec < 0) seekFeedbackSec - 10 else -10
                                    seekFeedbackTrigger++
                                }
                                offset.x > width * 0.66f -> {
                                    PlayerHub.seekBy(10_000L)
                                    seekFeedbackSec = if (seekFeedbackSec > 0) seekFeedbackSec + 10 else 10
                                    seekFeedbackTrigger++
                                }
                                else -> PlayerHub.togglePlayPause()
                            }
                        }
                    )
                }
                .pointerInput(controlsLocked, isFullscreen, durationMs, inPipMode, positionMs, hasActiveError) {
                    if (inPipMode || controlsLocked || hasActiveError) return@pointerInput
                    var dragTotalX = 0f
                    var dragTotalY = 0f
                    var determined = GestureHudMode.NONE
                    var startBrightness = 1.0f
                    var startVolume = 0.5f

                    detectDragGestures(
                        onDragStart = {
                            dragTotalX = 0f
                            dragTotalY = 0f
                            determined = GestureHudMode.NONE
                            scrubStartMs = positionMs
                            scrubDeltaMs = 0L
                            startBrightness = effectiveVideoBrightness
                            val curV = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                            startVolume = curV.toFloat() / maxVolume.toFloat()
                        },
                        onDragEnd = {
                            if (determined == GestureHudMode.BRIGHTNESS) {
                                onUpdateSettings { it.copy(autoBrightnessEnabled = false, videoBrightness = videoBrightness) }
                            } else if (determined == GestureHudMode.SEEK && scrubDeltaMs != 0L && durationMs > 0L) {
                                PlayerHub.seekTo((scrubStartMs + scrubDeltaMs).coerceIn(0L, durationMs))
                            } else if (determined == GestureHudMode.NONE && !isFullscreen && dragTotalY > 140f && abs(dragTotalY) > abs(dragTotalX)) {
                                onMinimize()
                            }
                            hudMode = GestureHudMode.NONE
                            scrubDeltaMs = 0L
                        },
                        onDragCancel = {
                            hudMode = GestureHudMode.NONE
                            scrubDeltaMs = 0L
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            dragTotalX += dragAmount.x
                            dragTotalY += dragAmount.y

                            if (determined == GestureHudMode.NONE && (abs(dragTotalX) > 22f || abs(dragTotalY) > 22f)) {
                                determined = if (abs(dragTotalX) > abs(dragTotalY) * 1.2f) {
                                    GestureHudMode.SEEK
                                } else {
                                    if (change.position.x < size.width / 2f) GestureHudMode.BRIGHTNESS
                                    else GestureHudMode.VOLUME
                                }
                            }

                            when (determined) {
                                GestureHudMode.BRIGHTNESS -> {
                                    val delta = -dragTotalY / (size.height.toFloat().coerceAtLeast(1f) * 1.0f)
                                    val next = (startBrightness + delta).coerceIn(0.15f, 1.4f)
                                    videoBrightness = next
                                    if (settings.autoBrightnessEnabled) {
                                        onUpdateSettings { it.copy(autoBrightnessEnabled = false, videoBrightness = next) }
                                    }
                                    hudMode = GestureHudMode.BRIGHTNESS
                                    hudPercent = ((next - 0.15f) / 1.25f * 100f).roundToInt().coerceIn(0, 100)
                                }
                                GestureHudMode.VOLUME -> {
                                    val delta = -dragTotalY / (size.height.toFloat().coerceAtLeast(1f) * 1.15f)
                                    val next = (startVolume + delta).coerceIn(0f, 1f)
                                    val targetVol = (next * maxVolume).roundToInt()
                                    audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                    hudMode = GestureHudMode.VOLUME
                                    hudPercent = (next * 100f).roundToInt()
                                }
                                GestureHudMode.SEEK -> {
                                    if (durationMs > 0L) {
                                        val msPerPx = (90_000f / size.width.toFloat().coerceAtLeast(1f))
                                        scrubDeltaMs = (dragTotalX * msPerPx).toLong()
                                        hudMode = GestureHudMode.SEEK
                                    }
                                }
                                GestureHudMode.NONE -> Unit
                            }
                        }
                    )
                }
        ) {
            if (isAudioOnly && details != null && !inPipMode) {
                Box(modifier = Modifier.fillMaxSize().background(ForkTubeColors.Surface)) {
                    AsyncImage(
                        model = details.item.thumbnailUrl,
                        contentDescription = details.item.title,
                        contentScale = ContentScale.Crop,
                        alpha = 0.28f,
                        modifier = Modifier.fillMaxSize()
                    )
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Headphones, null, tint = accent, modifier = Modifier.size(38.dp))
                        Text("Фоновый режим (только звук)", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                        OutlinedButton(
                            onClick = onToggleAudioOnly,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, accent)
                        ) {
                            Text("Вернуть видео", color = Color.White)
                        }
                    }
                }
            } else {
                ExoPlayerSurface(
                    modifier = Modifier.fillMaxSize(),
                    subtitleSizeSp = settings.subtitleSizeSp,
                    subtitleBgOpacity = settings.subtitleBgOpacity
                )
                // Strictly video-only brightness scrim (does NOT touch controls or rest of app!)
                VideoOnlyBrightnessOverlay(
                    brightness = effectiveVideoBrightness,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Loading / source rotation spinner (NO static Play icon, NO flashing HTTP 403!)
            if (showLoadingSpinner && !inPipMode) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            color = accent,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(34.dp)
                        )
                        if (isLoadingDetails || isRetryingSource) {
                            Text(
                                text = loadingStatusText.ifBlank { "Загрузка видео…" },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.9f)
                            )
                        }
                    }
                }
            }

            // Error overlay strictly INSIDE the 16:9 container
            if (hasActiveError && !inPipMode) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.88f))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.ErrorOutline, null, tint = accent, modifier = Modifier.size(20.dp))
                            Text(
                                text = effectiveError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CompactErrorAction("Повторить", Icons.Rounded.Refresh, accent, primary = true, onClick = onRetry)
                            CompactErrorAction("Источник", Icons.Rounded.SwapHoriz, accent, onClick = onSwitchSource)
                            if (details != null && details.fallbackWebUrl.isNotBlank()) {
                                CompactErrorAction("Веб-плеер", Icons.Rounded.OpenInBrowser, accent) {
                                    onOpenFallbackWeb(details.item.title, details.fallbackWebUrl)
                                }
                            }
                            CompactErrorAction("Лог", Icons.Rounded.BugReport, accent, onClick = onOpenDiagnostics)
                            if (loginRequired) {
                                CompactErrorAction("Войти", Icons.Rounded.PlayArrow, accent, onClick = onOpenSignIn)
                            }
                        }
                    }
                }
            }

            // SponsorBlock skipped toast + Undo button
            if (!skippedToastLabel.isNullOrBlank() && !inPipMode) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Black.copy(alpha = 0.82f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 48.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(skippedToastLabel, style = MaterialTheme.typography.labelSmall, color = Color.White)
                        Text(
                            "Отменить",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = accent,
                            modifier = Modifier.clickable(onClick = onUndoSponsorSkip)
                        )
                    }
                }
            }

            // Double-tap seek feedback pill
            if (seekFeedbackSec != 0 && !inPipMode) {
                val align = if (seekFeedbackSec < 0) Alignment.CenterStart else Alignment.CenterEnd
                Box(
                    modifier = Modifier
                        .align(align)
                        .padding(horizontal = 28.dp)
                        .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(24.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = if (seekFeedbackSec > 0) "+${seekFeedbackSec}с" else "${seekFeedbackSec}с",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }

            // Brightness / Volume / Seek drag HUD
            if (!inPipMode && hudMode != GestureHudMode.NONE) {
                when (hudMode) {
                    GestureHudMode.BRIGHTNESS, GestureHudMode.VOLUME -> {
                        val align = if (hudMode == GestureHudMode.BRIGHTNESS) Alignment.CenterStart else Alignment.CenterEnd
                        val icon = if (hudMode == GestureHudMode.BRIGHTNESS) Icons.Rounded.BrightnessMedium else Icons.Rounded.VolumeUp
                        val label = if (hudMode == GestureHudMode.BRIGHTNESS) "Видео" else "Звук"
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.Black.copy(alpha = 0.78f),
                            modifier = Modifier.align(align).padding(horizontal = 24.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Box(
                                    modifier = Modifier
                                        .width(4.dp)
                                        .height(60.dp)
                                        .background(Color.White.copy(alpha = 0.25f), RoundedCornerShape(2.dp))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .fillMaxHeight((hudPercent / 100f).coerceIn(0f, 1f))
                                            .background(accent, RoundedCornerShape(2.dp))
                                    )
                                }
                                Text("$hudPercent%", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                Text(label, style = MaterialTheme.typography.labelSmall, color = ForkTubeColors.TextSecondary)
                            }
                        }
                    }
                    GestureHudMode.SEEK -> {
                        val target = (scrubStartMs + scrubDeltaMs).coerceIn(0L, durationMs.coerceAtLeast(0L))
                        val deltaSec = scrubDeltaMs / 1000L
                        val sign = if (deltaSec >= 0) "+" else ""
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.Black.copy(alpha = 0.80f),
                            modifier = Modifier.align(Alignment.Center)
                        ) {
                            Text(
                                text = "${formatTimeMs(target)}  (${sign}${deltaSec}с)",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }
                    GestureHudMode.NONE -> Unit
                }
            }

            // Player controls overlay (clean gradient scrim for legibility on bright/vertical videos)
            if (controlsVisible && !inPipMode && !hasActiveError) {
                if (controlsLocked) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Surface(
                            onClick = { controlsLocked = false },
                            shape = RoundedCornerShape(24.dp),
                            color = Color.Black.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.LockOpen, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Text("Разблокировать", style = MaterialTheme.typography.labelMedium, color = Color.White)
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.65f),
                                    0.35f to Color.Black.copy(alpha = 0.22f),
                                    0.65f to Color.Black.copy(alpha = 0.22f),
                                    1f to Color.Black.copy(alpha = 0.72f)
                                )
                            )
                    ) {
                        // Top bar: minimize, auto-brightness (video only), headphones, PiP, CC, lock, settings
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = if (isFullscreen) onToggleFullscreen else onMinimize) {
                                Icon(
                                    if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.KeyboardArrowDown,
                                    "Свернуть",
                                    tint = Color.White
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onUpdateSettings { it.copy(autoBrightnessEnabled = !it.autoBrightnessEnabled) } },
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.BrightnessAuto,
                                        "Автояркость видео",
                                        tint = if (settings.autoBrightnessEnabled) accent else Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(onClick = onToggleAudioOnly, modifier = Modifier.size(38.dp)) {
                                    Icon(
                                        Icons.Rounded.Headphones,
                                        "Фон / только звук",
                                        tint = if (isAudioOnly) accent else Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(onClick = onEnterPip, modifier = Modifier.size(38.dp)) {
                                    Icon(Icons.Rounded.PictureInPictureAlt, "PiP", tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                                if (details != null && details.subtitles.isNotEmpty()) {
                                    IconButton(onClick = { showSubtitleSheet = true }, modifier = Modifier.size(38.dp)) {
                                        Icon(
                                            Icons.Rounded.ClosedCaption,
                                            "Субтитры",
                                            tint = if (activeSubtitle != null) accent else Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                IconButton(onClick = { controlsLocked = true }, modifier = Modifier.size(38.dp)) {
                                    Icon(Icons.Rounded.Lock, "Блокировка", tint = Color.White, modifier = Modifier.size(19.dp))
                                }
                                IconButton(onClick = { showSettingsSheet = true }, modifier = Modifier.size(38.dp)) {
                                    Icon(Icons.Rounded.Settings, "Настройки плеера", tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                            }
                        }

                        // Center transport controls (hidden while loading spinner is active!)
                        if (!showLoadingSpinner) {
                            Row(
                                modifier = Modifier.align(Alignment.Center),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(26.dp)
                            ) {
                                IconButton(onClick = { PlayerHub.seekBy(-10_000L) }) {
                                    Icon(Icons.Rounded.Replay10, "-10с", tint = Color.White, modifier = Modifier.size(30.dp))
                                }
                                IconButton(
                                    onClick = { PlayerHub.togglePlayPause() },
                                    modifier = Modifier
                                        .size(54.dp)
                                        .background(Color.Black.copy(alpha = 0.56f), CircleShape)
                                ) {
                                    Icon(
                                        if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        if (isPlaying) "Пауза" else "Играть",
                                        tint = Color.White,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }
                                IconButton(onClick = { PlayerHub.seekBy(10_000L) }) {
                                    Icon(Icons.Rounded.Forward10, "+10с", tint = Color.White, modifier = Modifier.size(30.dp))
                                }
                            }
                        }

                        // Bottom bar: thin YouTube-style scrubber + time/live + short quality + fullscreen
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            if (durationMs > 0L && !isLiveStream) {
                                YouTubeStyleScrubber(
                                    positionMs = positionMs,
                                    bufferedPositionMs = bufferedPositionMs,
                                    durationMs = durationMs,
                                    accent = accent,
                                    sponsorSegments = sponsorSegments,
                                    onSeek = { PlayerHub.seekTo(it) }
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                // NEVER show "ЭФИР" for unknown/zero duration — strictly only when isLiveStream == true!
                                when {
                                    isLiveStream -> {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Box(modifier = Modifier.size(7.dp).background(accent, CircleShape))
                                            Text("ЭФИР", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = Color.White)
                                        }
                                    }
                                    durationMs > 0L -> {
                                        Text(
                                            text = "${formatTimeMs(positionMs)} / ${formatTimeMs(durationMs)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White
                                        )
                                    }
                                    else -> Spacer(Modifier.width(1.dp))
                                }

                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (settings.playbackSpeed != 1.0f) {
                                        Text(
                                            text = "${settings.playbackSpeed}×",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accent,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color.Black.copy(alpha = 0.5f))
                                                .clickable { showSettingsSheet = true }
                                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                        )
                                    }
                                    if (details != null && details.qualities.isNotEmpty()) {
                                        Text(
                                            text = selectedQuality?.shortLabel ?: "Авто",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            maxLines = 1,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color.Black.copy(alpha = 0.55f))
                                                .clickable { showQualitySheet = true }
                                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                        )
                                    }
                                    IconButton(onClick = onToggleFullscreen, modifier = Modifier.size(34.dp)) {
                                        Icon(
                                            if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                            "Полный экран",
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (inPipMode || isFullscreen) return@Column

        // Below player content
        val info = details ?: run {
            if (isLoadingDetails) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    FeedShimmerSkeleton(count = 2)
                }
            }
            return@Column
        }

        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = info.item.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ForkTubeColors.TextPrimary
                    )

                    // Metadata line with proper Russian units & like icon
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val meta = listOf(info.item.viewsText, info.item.publishedText)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(meta, style = MaterialTheme.typography.bodySmall, color = ForkTubeColors.TextSecondary)
                        }
                        if (info.likesText.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Icon(Icons.Rounded.ThumbUp, null, tint = ForkTubeColors.TextSecondary, modifier = Modifier.size(13.dp))
                                Text(info.likesText, style = MaterialTheme.typography.bodySmall, color = ForkTubeColors.TextSecondary)
                            }
                        }
                    }

                    // Channel row + Subscribe
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val ref = ChannelRef(info.item.channelId, info.item.platform, info.item.channelName, info.item.channelAvatarUrl)
                        AsyncImage(
                            model = info.item.channelAvatarUrl,
                            contentDescription = info.item.channelName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(ForkTubeColors.SurfaceElevated)
                                .clickable(enabled = ref.id.isNotBlank()) { onOpenChannel(ref) }
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = ref.id.isNotBlank()) { onOpenChannel(ref) }
                        ) {
                            Text(info.item.channelName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = ForkTubeColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (info.subscribersText.isNotBlank()) {
                                Text(info.subscribersText, style = MaterialTheme.typography.bodySmall, color = ForkTubeColors.TextSecondary)
                            }
                        }
                        if (ref.id.isNotBlank()) {
                            Button(
                                onClick = { onToggleSubscribe(ref) },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isSubscribed) ForkTubeColors.SurfaceElevated else accent,
                                    contentColor = Color.White
                                )
                            ) {
                                Text(if (isSubscribed) "Подписка" else "Подписаться", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    // YouTube-style action row (NO duplicated Background/Loop/PiP!)
                    val shareUrl = buildShareUrl(info.item.platform, info.item.id)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (info.likesText.isNotBlank()) {
                            PlayerChip(
                                icon = Icons.Rounded.ThumbUp,
                                label = info.likesText,
                                selected = false,
                                accent = accent,
                                onClick = { copyToClipboard(context, "Ссылка", shareUrl, "Ссылка скопирована") }
                            )
                        }
                        if (info.dislikesText.isNotBlank()) {
                            PlayerChip(
                                icon = Icons.Rounded.ThumbDown,
                                label = info.dislikesText,
                                selected = false,
                                accent = accent,
                                onClick = {}
                            )
                        }
                        PlayerChip(
                            icon = Icons.Rounded.Share,
                            label = "Поделиться",
                            selected = false,
                            accent = accent,
                            onClick = { shareText(context, "${info.item.title}\n$shareUrl") }
                        )
                        PlayerChip(
                            icon = if (inWatchLater) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            label = if (inWatchLater) "В «Позже»" else "Позже",
                            selected = inWatchLater,
                            accent = accent,
                            onClick = { onToggleWatchLater(info.item) }
                        )
                        PlayerChip(
                            icon = Icons.Rounded.PlaylistAdd,
                            label = "Плейлист",
                            selected = false,
                            accent = accent,
                            onClick = { onAddToPlaylist(info.item) }
                        )
                        PlayerChip(
                            icon = Icons.Rounded.ContentCopy,
                            label = "Ссылка",
                            selected = false,
                            accent = accent,
                            onClick = { copyToClipboard(context, "Ссылка", shareUrl, "Ссылка скопирована") }
                        )
                        PlayerChip(
                            icon = Icons.Rounded.Comment,
                            label = "Комментарии",
                            selected = false,
                            accent = accent,
                            onClick = onOpenComments
                        )
                        if (info.fallbackWebUrl.isNotBlank()) {
                            PlayerChip(
                                icon = Icons.Rounded.OpenInBrowser,
                                label = "На сайте",
                                selected = false,
                                accent = accent,
                                onClick = { onOpenFallbackWeb(info.item.title, info.fallbackWebUrl) }
                            )
                        }
                    }

                    // Expandable description with clickable timestamps & URLs
                    if (info.description.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ForkTubeColors.Surface,
                            border = BorderStroke(1.dp, ForkTubeColors.BorderSubtle),
                            modifier = Modifier.fillMaxWidth().clickable { descExpanded = !descExpanded }
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                ClickableDescriptionText(
                                    text = info.description,
                                    accent = accent,
                                    maxLines = if (descExpanded) Int.MAX_VALUE else 3,
                                    onSeekSec = { sec -> PlayerHub.seekTo(sec * 1000L) },
                                    onOpenUrl = { url ->
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }
                                    },
                                    onToggleExpand = { descExpanded = !descExpanded }
                                )
                                Text(
                                    text = if (descExpanded) "Свернуть" else "Ещё…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = ForkTubeColors.BorderSubtle)
            }

            if (info.related.isNotEmpty()) {
                item {
                    Text(
                        "Далее",
                        style = MaterialTheme.typography.labelMedium,
                        color = ForkTubeColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
                items(info.related, key = { "rel:${it.platform.storageValue}:${it.id}" }) { rel ->
                    PhoneVideoCard(
                        item = rel,
                        inWatchLater = "${rel.platform.storageValue}:${rel.id}" in watchLaterIds,
                        resumePositionMs = resumePositions[rel.id] ?: rel.resumePositionMs,
                        onClick = { onOpenRelated(rel) },
                        onChannelClick = if (rel.channelId.isNotBlank()) {
                            { onOpenChannel(ChannelRef(rel.channelId, rel.platform, rel.channelName, rel.channelAvatarUrl)) }
                        } else null,
                        onToggleWatchLater = { onToggleWatchLater(rel) },
                        onAddToPlaylist = { onAddToPlaylist(rel) }
                    )
                    HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                }
            }
        }
    }

    // Quality selection bottom sheet (detailed format/source shown here, NOT in narrow overlay button!)
    if (showQualitySheet && details != null) {
        ModalBottomSheet(
            onDismissRequest = { showQualitySheet = false },
            containerColor = ForkTubeColors.Surface,
            contentColor = ForkTubeColors.TextPrimary
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text(
                    "Качество видео",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
                details.qualities.forEach { q ->
                    val selected = selectedQuality?.url == q.url
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showQualitySheet = false
                                onUpdateSettings { it.copy(preferredQualityHeight = if (q.isHls || q.isDash) 0 else q.height) }
                                onSelectQuality(q)
                            }
                            .padding(horizontal = 18.dp, vertical = 13.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(q.sheetLabel, style = MaterialTheme.typography.bodyMedium, color = if (selected) accent else ForkTubeColors.TextPrimary)
                        if (selected) {
                            Box(modifier = Modifier.size(8.dp).background(accent, CircleShape))
                        }
                    }
                }
            }
        }
    }

    // Subtitle selection bottom sheet
    if (showSubtitleSheet && details != null) {
        ModalBottomSheet(
            onDismissRequest = { showSubtitleSheet = false },
            containerColor = ForkTubeColors.Surface,
            contentColor = ForkTubeColors.TextPrimary
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text(
                    "Субтитры",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showSubtitleSheet = false
                            onSelectSubtitle(null)
                        }
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Выключены", color = if (activeSubtitle == null) accent else ForkTubeColors.TextPrimary)
                    if (activeSubtitle == null) Box(Modifier.size(8.dp).background(accent, CircleShape))
                }
                details.subtitles.forEach { st ->
                    val selected = activeSubtitle?.id == st.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showSubtitleSheet = false
                                onSelectSubtitle(st)
                            }
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(st.label, color = if (selected) accent else ForkTubeColors.TextPrimary)
                        if (selected) Box(Modifier.size(8.dp).background(accent, CircleShape))
                    }
                }
            }
        }
    }

    // In-player settings sheet (Speed, Quality, Auto-brightness, Autoplay Next, Sleep Timer, Diagnostics)
    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            containerColor = ForkTubeColors.Surface,
            contentColor = ForkTubeColors.TextPrimary
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Параметры плеера", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

                Text("Скорость", style = MaterialTheme.typography.labelMedium, color = ForkTubeColors.TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f).forEach { spd ->
                        val active = abs(settings.playbackSpeed - spd) < 0.05f
                        PlayerChip(null, if (spd == 1.0f) "1×" else "${spd}×", active, accent) { onSetSpeed(spd) }
                    }
                }

                Text("Таймер сна", style = MaterialTheme.typography.labelMedium, color = ForkTubeColors.TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SleepTimerOption.entries.forEach { opt ->
                        PlayerChip(
                            icon = if (opt == SleepTimerOption.OFF) null else Icons.Rounded.Timer,
                            label = opt.label,
                            selected = sleepTimerOption == opt,
                            accent = accent
                        ) { PlayerHub.setSleepTimer(opt) }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Автояркость (только видео)", style = MaterialTheme.typography.bodyMedium)
                        Text("Не меняет яркость интерфейса", style = MaterialTheme.typography.labelSmall, color = ForkTubeColors.TextSecondary)
                    }
                    Switch(
                        checked = settings.autoBrightnessEnabled,
                        onCheckedChange = { onUpdateSettings { s -> s.copy(autoBrightnessEnabled = it) } },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = accent)
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Автовоспроизведение следующего", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings.autoplayNext,
                        onCheckedChange = { onUpdateSettings { s -> s.copy(autoplayNext = it) } },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = accent)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        showSettingsSheet = false
                        onSwitchSource()
                    }, shape = RoundedCornerShape(8.dp)) {
                        Icon(Icons.Rounded.SwapHoriz, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Сменить источник")
                    }
                    OutlinedButton(onClick = {
                        showSettingsSheet = false
                        onOpenDiagnostics()
                    }, shape = RoundedCornerShape(8.dp)) {
                        Icon(Icons.Rounded.BugReport, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Лог")
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactErrorAction(
    label: String,
    icon: ImageVector,
    accent: Color,
    primary: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (primary) accent else ForkTubeColors.SurfaceElevated,
        border = if (primary) null else BorderStroke(1.dp, ForkTubeColors.Border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1)
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun ClickableDescriptionText(
    text: String,
    accent: Color,
    maxLines: Int,
    onSeekSec: (Long) -> Unit,
    onOpenUrl: (String) -> Unit,
    onToggleExpand: () -> Unit
) {
    val tokenRx = remember {
        Regex("""(https?://[^\s<>]+)|(\b(?:\d{1,2}:)?\d{1,2}:\d{2}\b)""")
    }
    val annotated = remember(text, accent) {
        buildAnnotatedString {
            append(text)
            tokenRx.findAll(text).forEach { m ->
                val range = m.range
                val url = m.groupValues[1]
                val ts = m.groupValues[2]
                if (url.isNotBlank()) {
                    addStyle(SpanStyle(color = accent, textDecoration = TextDecoration.Underline), range.first, range.last + 1)
                    addStringAnnotation("URL", url, range.first, range.last + 1)
                } else if (ts.isNotBlank() && parseTimestampToSeconds(ts) != null) {
                    addStyle(SpanStyle(color = accent, fontWeight = FontWeight.Medium), range.first, range.last + 1)
                    addStringAnnotation("TS", ts, range.first, range.last + 1)
                }
            }
        }
    }
    ClickableText(
        text = annotated,
        style = MaterialTheme.typography.bodySmall.copy(color = ForkTubeColors.TextSecondary),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        onClick = { offset ->
            val urlAnn = annotated.getStringAnnotations("URL", offset, offset).firstOrNull()
            val tsAnn = annotated.getStringAnnotations("TS", offset, offset).firstOrNull()
            when {
                urlAnn != null -> onOpenUrl(urlAnn.item)
                tsAnn != null -> parseTimestampToSeconds(tsAnn.item)?.let(onSeekSec)
                else -> onToggleExpand()
            }
        }
    )
}

@Composable
private fun PlayerChip(
    icon: ImageVector?,
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) ForkTubeColors.SurfaceFocused else ForkTubeColors.SurfaceElevated,
        border = BorderStroke(1.dp, if (selected) accent else ForkTubeColors.Border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (icon != null) {
                Icon(icon, null, tint = if (selected) accent else ForkTubeColors.TextSecondary, modifier = Modifier.size(16.dp))
            }
            Text(label, style = MaterialTheme.typography.labelSmall, color = ForkTubeColors.TextPrimary, maxLines = 1)
        }
    }
}
