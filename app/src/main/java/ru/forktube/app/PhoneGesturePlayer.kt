package ru.forktube.app

import android.app.Activity
import android.content.Context
import android.media.AudioManager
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.BrightnessMedium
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
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import ru.forktube.core.ChannelRef
import ru.forktube.core.ForkTubeColors
import ru.forktube.core.LocalPlatformAccent
import ru.forktube.core.StreamQuality
import ru.forktube.core.VideoDetails
import ru.forktube.core.VideoItem
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class GestureHudMode { NONE, BRIGHTNESS, VOLUME, SEEK }

/**
 * YouTube Premium-style native phone player with full gesture support:
 * - Single tap: show/hide controls
 * - Double tap left / right: seek -10s / +10s (accumulates)
 * - Double tap center: play / pause
 * - Vertical drag left: screen brightness HUD
 * - Vertical drag right: media volume HUD
 * - Horizontal drag: smooth seek scrub preview
 * - Fast swipe down (portrait): minimize to mini-player
 * - Headphones button: switch to audio-only background mode (works on YouTube & RuTube)
 */
@Composable
fun PhoneGestureVideoPlayerScreen(
    details: VideoDetails?,
    isLoadingDetails: Boolean,
    detailsError: String?,
    isPlaying: Boolean,
    isBuffering: Boolean,
    positionMs: Long,
    durationMs: Long,
    playerError: String?,
    selectedQuality: StreamQuality?,
    playbackSpeed: Float,
    isAudioOnly: Boolean,
    isLooping: Boolean,
    isFullscreen: Boolean,
    isSubscribed: Boolean,
    inWatchLater: Boolean,
    inPipMode: Boolean,
    watchLaterIds: Set<String>,
    onMinimize: () -> Unit,
    onRetry: () -> Unit,
    onSelectQuality: (StreamQuality) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onToggleAudioOnly: () -> Unit,
    onToggleLoop: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onToggleSubscribe: (ChannelRef) -> Unit,
    onToggleWatchLater: (VideoItem) -> Unit,
    onOpenChannel: (ChannelRef) -> Unit,
    onOpenRelated: (VideoItem) -> Unit,
    onEnterPip: () -> Unit,
    onOpenSignIn: () -> Unit,
    onOpenFallbackWeb: (String, String) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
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
    var showQualityMenu by remember { mutableStateOf(false) }
    var showSpeedMenu by remember { mutableStateOf(false) }

    // Double-tap seek feedback
    var seekFeedbackSec by remember { mutableIntStateOf(0) }
    var seekFeedbackTrigger by remember { mutableIntStateOf(0) }

    // Drag gesture HUD
    var hudMode by remember { mutableStateOf(GestureHudMode.NONE) }
    var hudPercent by remember { mutableIntStateOf(0) }
    var scrubDeltaMs by remember { mutableLongStateOf(0L) }
    var scrubStartMs by remember { mutableLongStateOf(0L) }

    // Auto-hide controls
    LaunchedEffect(controlsVisible, isPlaying, controlsLocked, showQualityMenu, showSpeedMenu) {
        if (controlsVisible && isPlaying && !showQualityMenu && !showSpeedMenu) {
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ForkTubeColors.Background)
            .then(if (inPipMode || isFullscreen) Modifier else Modifier.statusBarsPadding())
    ) {
        // Video / Gesture area
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isFullscreen || inPipMode) Modifier.fillMaxSize() else Modifier.aspectRatio(16f / 9f))
                .background(Color.Black)
                .pointerInput(controlsLocked, isFullscreen, durationMs, inPipMode) {
                    if (inPipMode) return@pointerInput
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
                .pointerInput(controlsLocked, isFullscreen, durationMs, inPipMode, positionMs) {
                    if (inPipMode || controlsLocked) return@pointerInput
                    var dragTotalX = 0f
                    var dragTotalY = 0f
                    var determined = GestureHudMode.NONE
                    var startBrightness = 0.5f
                    var startVolume = 0.5f

                    detectDragGestures(
                        onDragStart = { start ->
                            dragTotalX = 0f
                            dragTotalY = 0f
                            determined = GestureHudMode.NONE
                            scrubStartMs = positionMs
                            scrubDeltaMs = 0L

                            val lp = activity?.window?.attributes
                            val curB = lp?.screenBrightness ?: -1f
                            startBrightness = if (curB < 0f) 0.5f else curB
                            val curV = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                            startVolume = curV.toFloat() / maxVolume.toFloat()
                        },
                        onDragEnd = {
                            if (determined == GestureHudMode.SEEK && scrubDeltaMs != 0L && durationMs > 0L) {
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
                                    val delta = -dragTotalY / (size.height.toFloat().coerceAtLeast(1f) * 1.15f)
                                    val next = (startBrightness + delta).coerceIn(0.05f, 1.0f)
                                    activity?.window?.let { win ->
                                        val attrs = win.attributes
                                        attrs.screenBrightness = next
                                        win.attributes = attrs
                                    }
                                    hudMode = GestureHudMode.BRIGHTNESS
                                    hudPercent = (next * 100f).roundToInt()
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
                                GestureHudMode.NONE -> { /* awaiting threshold */ }
                            }
                        }
                    )
                }
        ) {
            if (isAudioOnly && details != null && !inPipMode) {
                // Sleek YouTube-Premium-style Audio-Only cover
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
                ExoPlayerSurface(modifier = Modifier.fillMaxSize())
            }

            if ((isBuffering || isLoadingDetails) && !inPipMode) {
                CircularProgressIndicator(
                    color = accent,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.align(Alignment.Center).size(34.dp)
                )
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
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.Black.copy(alpha = 0.72f),
                            modifier = Modifier.align(align).padding(horizontal = 24.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Box(
                                    modifier = Modifier
                                        .width(4.dp)
                                        .height(64.dp)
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
                            }
                        }
                    }
                    GestureHudMode.SEEK -> {
                        val target = (scrubStartMs + scrubDeltaMs).coerceIn(0L, durationMs.coerceAtLeast(0L))
                        val deltaSec = scrubDeltaMs / 1000L
                        val sign = if (deltaSec >= 0) "+" else ""
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.Black.copy(alpha = 0.78f),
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

            // Player controls overlay
            if (controlsVisible && !inPipMode) {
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
                            .background(Color.Black.copy(alpha = 0.44f))
                    ) {
                        // Top bar
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 4.dp),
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
                                IconButton(onClick = onToggleAudioOnly) {
                                    Icon(
                                        Icons.Rounded.Headphones,
                                        "Фон / только звук",
                                        tint = if (isAudioOnly) accent else Color.White
                                    )
                                }
                                IconButton(onClick = onEnterPip) {
                                    Icon(Icons.Rounded.PictureInPictureAlt, "PiP", tint = Color.White)
                                }
                                IconButton(onClick = { controlsLocked = true }) {
                                    Icon(Icons.Rounded.Lock, "Блокировка экрана", tint = Color.White)
                                }
                                if (details != null && details.fallbackWebUrl.isNotBlank()) {
                                    IconButton(onClick = { onOpenFallbackWeb(details.item.title, details.fallbackWebUrl) }) {
                                        Icon(Icons.Rounded.OpenInBrowser, "Веб-плеер", tint = Color.White)
                                    }
                                }
                            }
                        }

                        // Center transport controls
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

                        // Bottom bar: scrubber + time + loop + speed + quality + fullscreen
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            if (durationMs > 0L) {
                                Slider(
                                    value = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                                    onValueChange = { frac -> PlayerHub.seekTo((frac * durationMs).toLong()) },
                                    colors = SliderDefaults.colors(
                                        thumbColor = accent,
                                        activeTrackColor = accent,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                                    ),
                                    modifier = Modifier.height(22.dp)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (durationMs > 0L) "${formatTimeMs(positionMs)} / ${formatTimeMs(durationMs)}" else "ЭФИР",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    IconButton(onClick = onToggleLoop, modifier = Modifier.size(32.dp)) {
                                        Icon(
                                            if (isLooping) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                            "Повтор",
                                            tint = if (isLooping) accent else Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Box {
                                        Text(
                                            text = if (playbackSpeed == 1.0f) "1×" else "${playbackSpeed}×",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color.Black.copy(alpha = 0.45f))
                                                .clickable { showSpeedMenu = true }
                                                .padding(horizontal = 7.dp, vertical = 4.dp)
                                        )
                                        DropdownMenu(
                                            expanded = showSpeedMenu,
                                            onDismissRequest = { showSpeedMenu = false }
                                        ) {
                                            listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f).forEach { spd ->
                                                DropdownMenuItem(
                                                    text = { Text("${spd}×") },
                                                    onClick = {
                                                        showSpeedMenu = false
                                                        onSetSpeed(spd)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                    if (details != null && details.qualities.isNotEmpty()) {
                                        Box {
                                            Text(
                                                text = selectedQuality?.label?.take(8) ?: "Авто",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(Color.Black.copy(alpha = 0.45f))
                                                    .clickable { showQualityMenu = true }
                                                    .padding(horizontal = 7.dp, vertical = 4.dp)
                                            )
                                            DropdownMenu(
                                                expanded = showQualityMenu,
                                                onDismissRequest = { showQualityMenu = false }
                                            ) {
                                                details.qualities.forEach { q ->
                                                    DropdownMenuItem(
                                                        text = { Text(q.label) },
                                                        onClick = {
                                                            showQualityMenu = false
                                                            onSelectQuality(q)
                                                        }
                                                    )
                                                }
                                            }
                                        }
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
        if (detailsError != null && details == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(detailsError, style = MaterialTheme.typography.bodyMedium, color = ForkTubeColors.TextPrimary)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onOpenSignIn,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White)
                    ) { Text("Войти в аккаунт") }
                    OutlinedButton(onClick = onRetry, shape = RoundedCornerShape(8.dp)) {
                        Text("Повторить", color = ForkTubeColors.TextPrimary)
                    }
                }
            }
            return@Column
        }

        val info = details ?: return@Column
        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (playerError != null || !info.hasPlayableStream) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ForkTubeColors.SurfaceElevated,
                            border = BorderStroke(1.dp, accent)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = playerError ?: "Поток требует вход в аккаунт или защищён.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ForkTubeColors.TextPrimary
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = onOpenSignIn) {
                                        Text("Войти", color = accent)
                                    }
                                    if (info.fallbackWebUrl.isNotBlank()) {
                                        TextButton(onClick = { onOpenFallbackWeb(info.item.title, info.fallbackWebUrl) }) {
                                            Text("Веб-плеер", color = ForkTubeColors.TextPrimary)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = info.item.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ForkTubeColors.TextPrimary
                    )

                    val meta = listOf(info.item.viewsText, info.item.publishedText, info.likesText)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = ForkTubeColors.TextSecondary)
                    }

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
                            Text(info.item.channelName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = ForkTubeColors.TextPrimary)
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

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PlayerChip(
                            icon = Icons.Rounded.Headphones,
                            label = if (isAudioOnly) "Видео" else "Фон",
                            selected = isAudioOnly,
                            accent = accent,
                            onClick = onToggleAudioOnly
                        )
                        PlayerChip(
                            icon = if (inWatchLater) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            label = if (inWatchLater) "В списке" else "Позже",
                            selected = inWatchLater,
                            accent = accent,
                            onClick = { onToggleWatchLater(info.item) }
                        )
                        PlayerChip(
                            icon = if (isLooping) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            label = "Повтор",
                            selected = isLooping,
                            accent = accent,
                            onClick = onToggleLoop
                        )
                        PlayerChip(
                            icon = Icons.Rounded.PictureInPictureAlt,
                            label = "В окне",
                            selected = false,
                            accent = accent,
                            onClick = onEnterPip
                        )
                    }

                    if (info.description.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ForkTubeColors.Surface,
                            border = BorderStroke(1.dp, ForkTubeColors.BorderSubtle),
                            modifier = Modifier.fillMaxWidth().clickable { descExpanded = !descExpanded }
                        ) {
                            Text(
                                text = info.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = ForkTubeColors.TextSecondary,
                                maxLines = if (descExpanded) Int.MAX_VALUE else 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(12.dp)
                            )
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
                        onClick = { onOpenRelated(rel) },
                        onToggleWatchLater = { onToggleWatchLater(rel) }
                    )
                    HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                }
            }
        }
    }
}

@Composable
private fun PlayerChip(
    icon: ImageVector,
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
            Icon(icon, null, tint = if (selected) accent else ForkTubeColors.TextSecondary, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = ForkTubeColors.TextPrimary)
        }
    }
}
