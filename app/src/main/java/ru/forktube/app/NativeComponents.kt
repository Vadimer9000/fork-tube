package ru.forktube.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import ru.forktube.core.CommentItem
import ru.forktube.core.ForkTubeColors
import ru.forktube.core.LocalPlatformAccent
import ru.forktube.core.PlaybackDiagnostics
import ru.forktube.core.SponsorSegment
import ru.forktube.core.VideoItem
import ru.forktube.core.buildShareUrl

fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun shareText(context: Context, text: String, chooserTitle: String = "Поделиться") {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }
}

fun copyToClipboard(context: Context, label: String, text: String, toastMessage: String = "Скопировано") {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
}

@OptIn(UnstableApi::class)
@Composable
fun ExoPlayerSurface(
    modifier: Modifier = Modifier,
    zoomed: Boolean = false,
    subtitleSizeSp: Float = 16f,
    subtitleBgOpacity: Float = 0.65f
) {
    val context = LocalContext.current
    val player = remember(context) { PlayerHub.getOrCreatePlayer(context) }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = false
                resizeMode = if (zoomed) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            }
        },
        update = { pv ->
            pv.player = player
            pv.resizeMode = if (zoomed) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
            pv.subtitleView?.let { sv ->
                val bgAlpha = (subtitleBgOpacity.coerceIn(0f, 1f) * 255).toInt()
                val bgColor = AndroidColor.argb(bgAlpha, 0, 0, 0)
                sv.setStyle(
                    CaptionStyleCompat(
                        AndroidColor.WHITE,
                        bgColor,
                        AndroidColor.TRANSPARENT,
                        CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                        AndroidColor.BLACK,
                        Typeface.DEFAULT_BOLD
                    )
                )
                sv.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, subtitleSizeSp.coerceIn(12f, 28f))
            }
        },
        modifier = modifier.background(Color.Black)
    )
}

/**
 * Video-only brightness overlay placed strictly INSIDE the video surface container.
 * - value < 1.0: draws a dark scrim over the video ONLY (never dims app UI/controls/comments).
 * - value > 1.0: draws a subtle bright lift scrim over the video ONLY.
 * Zero changes to WindowManager.LayoutParams.screenBrightness!
 */
@Composable
fun VideoOnlyBrightnessOverlay(
    brightness: Float,
    modifier: Modifier = Modifier
) {
    val clamped = brightness.coerceIn(0.15f, 1.4f)
    when {
        clamped < 0.99f -> {
            val alpha = ((1f - clamped) / 0.85f).coerceIn(0f, 0.78f)
            Box(modifier = modifier.background(Color.Black.copy(alpha = alpha)))
        }
        clamped > 1.01f -> {
            val alpha = ((clamped - 1f) / 0.4f).coerceIn(0f, 0.22f)
            Box(modifier = modifier.background(Color.White.copy(alpha = alpha)))
        }
    }
}

/**
 * Thin YouTube-style timeline scrubber with:
 * - background track
 * - buffered progress bar
 * - active accent progress (red for YT, teal for RT)
 * - SponsorBlock segment markers
 * - compact circle thumb that appears cleanly while dragging/touching
 */
@Composable
fun YouTubeStyleScrubber(
    positionMs: Long,
    bufferedPositionMs: Long,
    durationMs: Long,
    accent: Color,
    sponsorSegments: List<SponsorSegment> = emptyList(),
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (durationMs <= 0L) return
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var widthPx by remember { mutableFloatStateOf(1f) }

    val activeFraction = if (dragging) dragFraction else (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val bufferedFraction = (bufferedPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(26.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(durationMs) {
                detectTapGestures { offset ->
                    val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                    onSeek((frac * durationMs).toLong())
                }
            }
            .pointerInput(durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        dragFraction = (offset.x / widthPx).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        dragging = false
                        onSeek((dragFraction * durationMs).toLong())
                    },
                    onDragCancel = { dragging = false },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        dragFraction = (change.position.x / widthPx).coerceIn(0f, 1f)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(16.dp)) {
            val trackH = if (dragging) 5.dp.toPx() else 3.dp.toPx()
            val y = (size.height - trackH) / 2f
            val r = CornerRadius(trackH / 2f, trackH / 2f)

            // Base background track
            drawRoundRect(
                color = Color.White.copy(alpha = 0.28f),
                topLeft = Offset(0f, y),
                size = Size(size.width, trackH),
                cornerRadius = r
            )
            // Buffered bar
            if (bufferedFraction > 0f) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.52f),
                    topLeft = Offset(0f, y),
                    size = Size(size.width * bufferedFraction, trackH),
                    cornerRadius = r
                )
            }
            // Active progress bar
            if (activeFraction > 0f) {
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(0f, y),
                    size = Size(size.width * activeFraction, trackH),
                    cornerRadius = r
                )
            }
            // SponsorBlock segment markers
            val durSec = durationMs / 1000.0
            if (durSec > 0.0) {
                sponsorSegments.forEach { seg ->
                    val startFrac = (seg.startSec / durSec).toFloat().coerceIn(0f, 1f)
                    val endFrac = (seg.endSec / durSec).toFloat().coerceIn(startFrac, 1f)
                    val segColor = when (seg.category) {
                        "sponsor" -> Color(0xFF00D400)
                        "selfpromo" -> Color(0xFFFFFF00)
                        "intro" -> Color(0xFF00FFFF)
                        "outro" -> Color(0xFF0202ED)
                        else -> Color(0xFFFFA500)
                    }
                    val startX = size.width * startFrac
                    val segW = (size.width * (endFrac - startFrac)).coerceAtLeast(3.dp.toPx())
                    drawRect(
                        color = segColor.copy(alpha = 0.9f),
                        topLeft = Offset(startX, y),
                        size = Size(segW, trackH)
                    )
                }
            }
            // Compact thumb dot (prominent during drag, subtle otherwise)
            val thumbR = if (dragging) 7.dp.toPx() else 4.5.dp.toPx()
            drawCircle(
                color = accent,
                radius = thumbR,
                center = Offset(size.width * activeFraction, size.height / 2f)
            )
        }
    }
}

@Composable
fun PhoneVideoCard(
    item: VideoItem,
    inWatchLater: Boolean,
    resumePositionMs: Long = item.resumePositionMs,
    onClick: () -> Unit,
    onChannelClick: (() -> Unit)? = null,
    onToggleWatchLater: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onHideVideo: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val accent = LocalPlatformAccent.current
    var menuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(ForkTubeColors.SurfaceElevated)
        ) {
            AsyncImage(
                model = item.thumbnailUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // Duration badge OR LIVE badge (strictly only when item.isLive == true!)
            val badgeText = when {
                item.isLive -> "ЭФИР"
                item.durationText.isNotBlank() && item.durationText != "ЭФИР" -> item.durationText
                else -> ""
            }
            if (badgeText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .background(
                            if (item.isLive) accent else Color.Black.copy(alpha = 0.84f),
                            RoundedCornerShape(5.dp)
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            // Thin watch progress bar from LocalLibraryDb
            if (resumePositionMs > 3_000L && item.durationSec > 0L) {
                val frac = (resumePositionMs / (item.durationSec * 1000f)).coerceIn(0.02f, 1f)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.25f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(frac)
                            .background(accent)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (item.channelAvatarUrl.isNotBlank()) {
                AsyncImage(
                    model = item.channelAvatarUrl,
                    contentDescription = item.channelName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(ForkTubeColors.SurfaceElevated)
                        .clickable(enabled = onChannelClick != null) { onChannelClick?.invoke() }
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(ForkTubeColors.SurfaceElevated)
                        .clickable(enabled = onChannelClick != null) { onChannelClick?.invoke() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = item.channelName.take(1).uppercase().ifBlank { "F" },
                        style = MaterialTheme.typography.labelLarge,
                        color = ForkTubeColors.TextSecondary
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = ForkTubeColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = listOf(item.channelName, item.viewsText, item.publishedText)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = ForkTubeColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // "⋮" overflow menu
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Меню",
                        tint = ForkTubeColors.TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = ForkTubeColors.SurfaceElevated
                ) {
                    if (onToggleWatchLater != null) {
                        DropdownMenuItem(
                            text = { Text(if (inWatchLater) "Убрать из «Позже»" else "Смотреть позже") },
                            leadingIcon = {
                                Icon(
                                    if (inWatchLater) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                    null,
                                    tint = if (inWatchLater) accent else ForkTubeColors.TextSecondary
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onToggleWatchLater()
                            }
                        )
                    }
                    if (onAddToPlaylist != null) {
                        DropdownMenuItem(
                            text = { Text("В плейлист") },
                            leadingIcon = { Icon(Icons.Rounded.PlaylistAdd, null) },
                            onClick = {
                                menuExpanded = false
                                onAddToPlaylist()
                            }
                        )
                    }
                    if (onChannelClick != null) {
                        DropdownMenuItem(
                            text = { Text("Открыть канал") },
                            leadingIcon = { Icon(Icons.Rounded.Person, null) },
                            onClick = {
                                menuExpanded = false
                                onChannelClick()
                            }
                        )
                    }
                    val shareUrl = buildShareUrl(item.platform, item.id)
                    DropdownMenuItem(
                        text = { Text("Поделиться") },
                        leadingIcon = { Icon(Icons.Rounded.Share, null) },
                        onClick = {
                            menuExpanded = false
                            shareText(context, "${item.title}\n$shareUrl")
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Копировать ссылку") },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                        onClick = {
                            menuExpanded = false
                            copyToClipboard(context, "Ссылка", shareUrl, "Ссылка скопирована")
                        }
                    )
                    if (onHideVideo != null) {
                        DropdownMenuItem(
                            text = { Text("Скрыть / Не интересует") },
                            leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) },
                            onClick = {
                                menuExpanded = false
                                onHideVideo()
                            }
                        )
                    }
                }
            }
        }
    }
}

/** Shimmer skeleton list while loading feeds instead of a blank black screen. */
@Composable
fun FeedShimmerSkeleton(count: Int = 4) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val shift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shift"
    )
    val brush = Brush.linearGradient(
        colors = listOf(
            ForkTubeColors.Surface,
            ForkTubeColors.SurfaceFocused,
            ForkTubeColors.Surface
        ),
        start = Offset(shift - 300f, 0f),
        end = Offset(shift, 120f)
    )
    Column(modifier = Modifier.fillMaxSize()) {
        repeat(count) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                Box(modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(brush))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(36.dp).clip(CircleShape).background(brush))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(modifier = Modifier.fillMaxWidth(0.88f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(brush))
                        Box(modifier = Modifier.fillMaxWidth(0.55f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(brush))
                    }
                }
            }
        }
    }
}

@Composable
fun TvVideoCard(
    item: VideoItem,
    resumePositionMs: Long = item.resumePositionMs,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val accent = LocalPlatformAccent.current

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (focused) ForkTubeColors.SurfaceFocused else ForkTubeColors.Surface,
        border = BorderStroke(
            width = if (focused) 2.5.dp else 1.dp,
            color = if (focused) Color.White else ForkTubeColors.BorderSubtle
        ),
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .focusable()
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(ForkTubeColors.SurfaceElevated)
            ) {
                AsyncImage(
                    model = item.thumbnailUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                val badgeText = when {
                    item.isLive -> "ЭФИР"
                    item.durationText.isNotBlank() && item.durationText != "ЭФИР" -> item.durationText
                    else -> ""
                }
                if (badgeText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .background(
                                if (item.isLive) accent else Color.Black.copy(alpha = 0.84f),
                                RoundedCornerShape(4.dp)
                            )
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(badgeText, style = MaterialTheme.typography.labelSmall, color = Color.White)
                    }
                }
                if (resumePositionMs > 3_000L && item.durationSec > 0L) {
                    val frac = (resumePositionMs / (item.durationSec * 1000f)).coerceIn(0.02f, 1f)
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(Color.White.copy(alpha = 0.25f))
                    ) {
                        Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(frac).background(accent))
                    }
                }
            }
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = ForkTubeColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = listOf(item.channelName, item.viewsText, item.publishedText)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                Text(
                    text = meta.ifBlank { item.platform.displayName },
                    style = MaterialTheme.typography.bodySmall,
                    color = ForkTubeColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Modal dialog showing the last 15 sanitized extraction/playback attempts with Copy Log button. */
@Composable
fun PlaybackDiagnosticsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val accent = LocalPlatformAccent.current
    var entries by remember { mutableStateOf(PlaybackDiagnostics.snapshot()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ForkTubeColors.Surface,
        titleContentColor = ForkTubeColors.TextPrimary,
        textContentColor = ForkTubeColors.TextSecondary,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Диагностика (${entries.size}/${PlaybackDiagnostics.MAX_ENTRIES})", style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = {
                    PlaybackDiagnostics.clear()
                    entries = emptyList()
                }) {
                    Icon(Icons.Rounded.DeleteOutline, "Очистить", tint = ForkTubeColors.TextSecondary)
                }
            }
        },
        text = {
            if (entries.isEmpty()) {
                Text("Попыток воспроизведения пока не было.", style = MaterialTheme.typography.bodySmall)
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(entries) { e ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ForkTubeColors.SurfaceElevated,
                            border = BorderStroke(1.dp, if (e.ok) Color(0xFF1E6E46) else accent.copy(alpha = 0.7f))
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "${if (e.ok) "OK" else "ERR"} · ${e.sourceClient.ifBlank { e.platform.displayName }}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (e.ok) Color(0xFF4ADE80) else accent
                                    )
                                    Text(
                                        "${e.latencyMs} мс",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ForkTubeColors.TextMuted
                                    )
                                }
                                Text(
                                    "${e.platform.displayName} · ${e.videoId} · ${e.streamType} · ${e.quality}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ForkTubeColors.TextPrimary
                                )
                                Text(
                                    buildString {
                                        append("auth=${e.withAuth} sig=${e.hasSignature} n=${e.hasNParam}")
                                        if (e.httpCode != null) append(" HTTP=${e.httpCode}")
                                        if (e.playabilityStatus.isNotBlank()) append(" status=${e.playabilityStatus}")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ForkTubeColors.TextSecondary
                                )
                                if (e.streamHost.isNotBlank()) {
                                    Text("host: ${e.streamHost}", style = MaterialTheme.typography.labelSmall, color = ForkTubeColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (e.note.isNotBlank()) {
                                    Text(e.note, style = MaterialTheme.typography.labelSmall, color = ForkTubeColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    copyToClipboard(
                        context,
                        "ForkTube Diagnostics",
                        PlaybackDiagnostics.formatReport(entries),
                        "Лог диагностики скопирован"
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Скопировать лог")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть", color = ForkTubeColors.TextSecondary)
            }
        }
    )
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsBottomSheet(
    comments: List<CommentItem>,
    isLoading: Boolean,
    sortNewest: Boolean,
    supportsSort: Boolean,
    onToggleSort: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val accent = LocalPlatformAccent.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ForkTubeColors.Surface,
        contentColor = ForkTubeColors.TextPrimary,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().heightIn(min = 260.dp, max = 560.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Комментарии (${comments.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Закрыть", tint = ForkTubeColors.TextSecondary)
                }
            }
            if (supportsSort) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !sortNewest,
                        onClick = { onToggleSort(false) },
                        label = { Text("Популярные") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f))
                    )
                    FilterChip(
                        selected = sortNewest,
                        onClick = { onToggleSort(true) },
                        label = { Text("Новые") },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f))
                    )
                }
            }
            HorizontalDivider(color = ForkTubeColors.BorderSubtle)
            when {
                isLoading -> LoadingState("Загрузка комментариев…")
                comments.isEmpty() -> EmptyState("Комментариев нет", "Или платформа не отдаёт комментарии для этого ролика")
                else -> LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(comments, key = { it.id }) { c ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                            AsyncImage(
                                model = c.authorAvatarUrl,
                                contentDescription = c.authorName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(32.dp).clip(CircleShape).background(ForkTubeColors.SurfaceElevated)
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(c.authorName, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = ForkTubeColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (c.publishedText.isNotBlank()) {
                                        Text(c.publishedText, style = MaterialTheme.typography.labelSmall, color = ForkTubeColors.TextMuted)
                                    }
                                }
                                Text(c.text, style = MaterialTheme.typography.bodySmall, color = ForkTubeColors.TextPrimary)
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (c.likesText.isNotBlank()) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Icon(Icons.Rounded.ThumbUp, null, tint = ForkTubeColors.TextMuted, modifier = Modifier.size(13.dp))
                                            Text(c.likesText, style = MaterialTheme.typography.labelSmall, color = ForkTubeColors.TextMuted)
                                        }
                                    }
                                    if (c.replyCount > 0) {
                                        Text("${c.replyCount} ответов", style = MaterialTheme.typography.labelSmall, color = accent)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LoadingState(message: String = "Загрузка...") {
    val accent = LocalPlatformAccent.current
    Box(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(color = accent, strokeWidth = 2.5.dp, modifier = Modifier.size(30.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = ForkTubeColors.TextSecondary)
        }
    }
}

@Composable
fun EmptyState(title: String, subtitle: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val accent = LocalPlatformAccent.current
    Box(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = ForkTubeColors.TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ForkTubeColors.TextSecondary)
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White)
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit) {
    val accent = LocalPlatformAccent.current
    Box(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Rounded.ErrorOutline, null, tint = ForkTubeColors.TextSecondary, modifier = Modifier.size(32.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = ForkTubeColors.TextPrimary)
            OutlinedButton(
                onClick = onRetry,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, accent)
            ) {
                Icon(Icons.Rounded.Refresh, null, tint = accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Повторить", color = ForkTubeColors.TextPrimary)
            }
        }
    }
}
