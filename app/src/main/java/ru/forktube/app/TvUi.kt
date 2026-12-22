package ru.forktube.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import ru.forktube.core.ForkTubeColors
import ru.forktube.core.ForkTubeSettings
import ru.forktube.core.LocalPlatformAccent
import ru.forktube.core.UiMode
import ru.forktube.core.VideoPlatform

@Composable
fun TvCornerBadge(
    platform: VideoPlatform,
    adBlockActive: Boolean,
    blockedCount: Long,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val accent = LocalPlatformAccent.current

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = ForkTubeColors.Surface.copy(alpha = if (focused) 0.96f else 0.72f),
        border = BorderStroke(
            width = if (focused) 2.dp else 1.dp,
            color = if (focused) Color.White else ForkTubeColors.Border
        ),
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .focusable()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (adBlockActive) Icons.Rounded.Shield else Icons.Rounded.Menu,
                contentDescription = "Меню",
                tint = if (adBlockActive) accent else ForkTubeColors.TextSecondary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = if (blockedCount > 0) "${platform.displayName} · $blockedCount" else "${platform.displayName} · Меню",
                style = MaterialTheme.typography.labelMedium,
                color = ForkTubeColors.TextPrimary
            )
        }
    }
}

@Composable
fun TvSettingsDrawer(
    settings: ForkTubeSettings,
    blockedCount: Long,
    signedIn: Boolean,
    isPlaying: Boolean,
    onNavigate: (TvNavTarget) -> Unit,
    onTogglePlay: () -> Unit,
    onSeekBy: (Int) -> Unit,
    onFullscreen: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSwitchPlatform: (VideoPlatform) -> Unit,
    onSwitchUiMode: (UiMode) -> Unit,
    onToggle: ((ForkTubeSettings) -> ForkTubeSettings) -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onReload: () -> Unit,
    onExit: () -> Unit,
    onClose: () -> Unit
) {
    val accent = LocalPlatformAccent.current
    val initialFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { initialFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.56f))
            .clickable(onClick = onClose)
    ) {
        Surface(
            color = ForkTubeColors.Surface,
            border = BorderStroke(1.dp, ForkTubeColors.Border),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .widthIn(min = 320.dp, max = 400.dp)
                .fillMaxWidth(0.42f)
                .clickable(enabled = false) {}
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            "ForkTube TV",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ForkTubeColors.TextPrimary
                        )
                        Text(
                            text = if (signedIn) "${settings.platform.displayName} · вход выполнен" else "${settings.platform.displayName} · гостевой режим",
                            style = MaterialTheme.typography.bodySmall,
                            color = ForkTubeColors.TextSecondary
                        )
                    }
                    TvSmallButton(
                        label = "Закрыть",
                        accent = accent,
                        highlighted = true,
                        modifier = Modifier.focusRequester(initialFocus),
                        onClick = onClose
                    )
                }

                HorizontalDivider(color = ForkTubeColors.BorderSubtle)

                // Navigation section
                TvSectionTitle("Навигация")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TvActionTile(Icons.Rounded.Home, "Главная", Modifier.weight(1f)) { onNavigate(TvNavTarget.HOME) }
                    TvActionTile(Icons.Rounded.Search, "Поиск", Modifier.weight(1f)) { onNavigate(TvNavTarget.SEARCH) }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TvActionTile(Icons.Rounded.PlayArrow, "Shorts", Modifier.weight(1f)) { onNavigate(TvNavTarget.SHORTS) }
                    TvActionTile(Icons.Rounded.Subscriptions, "Подписки", Modifier.weight(1f)) { onNavigate(TvNavTarget.SUBSCRIPTIONS) }
                    TvActionTile(Icons.Rounded.VideoLibrary, "Моё", Modifier.weight(1f)) { onNavigate(TvNavTarget.LIBRARY) }
                }

                // Playback controls
                TvSectionTitle("Плеер")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TvActionTile(
                        if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (isPlaying) "Пауза" else "Плей",
                        Modifier.weight(1f),
                        onClick = onTogglePlay
                    )
                    TvActionTile(Icons.Rounded.Replay10, "-10с", Modifier.weight(1f)) { onSeekBy(-10) }
                    TvActionTile(Icons.Rounded.Forward10, "+10с", Modifier.weight(1f)) { onSeekBy(10) }
                    TvActionTile(Icons.Rounded.Fullscreen, "Экран", Modifier.weight(1f), onClick = onFullscreen)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(1.0f to "1×", 1.25f to "1.25×", 1.5f to "1.5×", 2.0f to "2×").forEach { (spd, label) ->
                        val active = kotlin.math.abs(settings.playbackSpeed - spd) < 0.05f
                        TvSmallButton(
                            label = label,
                            accent = accent,
                            highlighted = active,
                            modifier = Modifier.weight(1f),
                            onClick = { onSetSpeed(spd) }
                        )
                    }
                }

                HorizontalDivider(color = ForkTubeColors.BorderSubtle)

                // Platform switcher
                TvSectionTitle("Платформа")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TvSmallButton(
                        label = "YouTube",
                        accent = ForkTubeColors.YouTubeAccent,
                        highlighted = settings.platform == VideoPlatform.YOUTUBE,
                        modifier = Modifier.weight(1f),
                        onClick = { onSwitchPlatform(VideoPlatform.YOUTUBE) }
                    )
                    TvSmallButton(
                        label = "RuTube",
                        accent = ForkTubeColors.RuTubeAccent,
                        highlighted = settings.platform == VideoPlatform.RUTUBE,
                        modifier = Modifier.weight(1f),
                        onClick = { onSwitchPlatform(VideoPlatform.RUTUBE) }
                    )
                }

                // Filters
                TvSectionTitle("Фильтры и пульт")
                TvToggleRow("AdBlock ($blockedCount)", settings.adBlockEnabled, accent) {
                    onToggle { s -> s.copy(adBlockEnabled = !s.adBlockEnabled) }
                }
                if (settings.platform == VideoPlatform.YOUTUBE) {
                    TvToggleRow("SponsorBlock", settings.sponsorBlockEnabled, accent) {
                        onToggle { s -> s.copy(sponsorBlockEnabled = !s.sponsorBlockEnabled) }
                    }
                    if (settings.sponsorBlockEnabled) {
                        TvToggleRow("Самореклама", settings.skipSelfPromo, accent) {
                            onToggle { s -> s.copy(skipSelfPromo = !s.skipSelfPromo) }
                        }
                    }
                } else {
                    TvToggleRow("D-pad фокус для RuTube", settings.tvSpatialNav, accent) {
                        onToggle { s -> s.copy(tvSpatialNav = !s.tvSpatialNav) }
                    }
                }

                HorizontalDivider(color = ForkTubeColors.BorderSubtle)

                // Switch UI mode + Account + Exit
                TvFocusRowButton(
                    icon = Icons.Rounded.Smartphone,
                    label = "Переключить на версию для телефона",
                    onClick = { onSwitchUiMode(UiMode.PHONE) }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TvSmallButton(
                        label = if (signedIn) "Выйти из акк." else "Войти",
                        accent = accent,
                        highlighted = false,
                        modifier = Modifier.weight(1f),
                        onClick = if (signedIn) onSignOut else onSignIn
                    )
                    TvActionTile(Icons.Rounded.Refresh, "Обновить", Modifier.weight(1f), onClick = onReload)
                    TvSmallButton(
                        label = "Выход",
                        accent = accent,
                        highlighted = false,
                        modifier = Modifier.weight(1f),
                        onClick = onExit
                    )
                }
            }
        }
    }
}

enum class TvNavTarget { HOME, SEARCH, SHORTS, SUBSCRIPTIONS, LIBRARY }

@Composable
fun TvSearchOverlay(
    platform: VideoPlatform,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val accent = LocalPlatformAccent.current

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = ForkTubeColors.Surface,
            border = BorderStroke(1.dp, ForkTubeColors.Border),
            modifier = Modifier
                .widthIn(min = 380.dp, max = 580.dp)
                .padding(24.dp)
                .clickable(enabled = false) {}
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    "Поиск в ${platform.displayName}",
                    style = MaterialTheme.typography.titleMedium,
                    color = ForkTubeColors.TextPrimary
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Введите запрос", color = ForkTubeColors.TextMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { if (query.isNotBlank()) onSubmit(query) }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accent,
                        unfocusedBorderColor = ForkTubeColors.Border,
                        focusedTextColor = ForkTubeColors.TextPrimary,
                        unfocusedTextColor = ForkTubeColors.TextPrimary,
                        cursorColor = accent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TvSmallButton(
                        label = "Искать",
                        accent = accent,
                        highlighted = true,
                        modifier = Modifier.weight(1f),
                        onClick = { if (query.isNotBlank()) onSubmit(query) }
                    )
                    TvSmallButton(
                        label = "Отмена",
                        accent = accent,
                        highlighted = false,
                        modifier = Modifier.weight(1f),
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}

@Composable
private fun TvSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = ForkTubeColors.TextSecondary
    )
}

@Composable
private fun TvActionTile(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (focused) ForkTubeColors.SurfaceFocused else ForkTubeColors.SurfaceElevated,
        border = BorderStroke(
            if (focused) 2.dp else 1.dp,
            if (focused) Color.White else ForkTubeColors.BorderSubtle
        ),
        modifier = modifier
            .height(50.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (focused) Color.White else ForkTubeColors.TextSecondary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = ForkTubeColors.TextPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TvSmallButton(
    label: String,
    accent: Color,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused && highlighted -> accent
        focused -> ForkTubeColors.SurfaceFocused
        highlighted -> accent.copy(alpha = 0.85f)
        else -> ForkTubeColors.SurfaceElevated
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = bg,
        border = BorderStroke(
            if (focused) 2.dp else 1.dp,
            if (focused) Color.White else if (highlighted) accent else ForkTubeColors.Border
        ),
        modifier = modifier
            .height(40.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.takeIf { highlighted || focused } ?: ForkTubeColors.TextPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TvToggleRow(
    label: String,
    checked: Boolean,
    accent: Color,
    onToggle: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(10.dp),
        color = if (focused) ForkTubeColors.SurfaceFocused else ForkTubeColors.SurfaceElevated,
        border = BorderStroke(
            if (focused) 2.dp else 1.dp,
            if (focused) Color.White else ForkTubeColors.BorderSubtle
        ),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .focusable()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = ForkTubeColors.TextPrimary
            )
            Box(
                modifier = Modifier
                    .background(
                        if (checked) accent else ForkTubeColors.Surface,
                        RoundedCornerShape(6.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Text(
                    if (checked) "ВКЛ" else "ВЫКЛ",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (checked) Color.White else ForkTubeColors.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun TvFocusRowButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (focused) ForkTubeColors.SurfaceFocused else ForkTubeColors.SurfaceElevated,
        border = BorderStroke(
            if (focused) 2.dp else 1.dp,
            if (focused) Color.White else ForkTubeColors.Border
        ),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .focusable()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(icon, null, tint = ForkTubeColors.TextSecondary, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium, color = ForkTubeColors.TextPrimary)
        }
    }
}
