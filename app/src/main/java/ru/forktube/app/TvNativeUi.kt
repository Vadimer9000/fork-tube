package ru.forktube.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import ru.forktube.core.AccountProfile
import ru.forktube.core.ApiResult
import ru.forktube.core.ChannelRef
import ru.forktube.core.FeedCategory
import ru.forktube.core.ForkTubeColors
import ru.forktube.core.ForkTubeSettings
import ru.forktube.core.LocalPlatformAccent
import ru.forktube.core.SponsorSegment
import ru.forktube.core.StreamQuality
import ru.forktube.core.SubtitleTrack
import ru.forktube.core.UiMode
import ru.forktube.core.VideoDetails
import ru.forktube.core.VideoItem
import ru.forktube.core.VideoPlatform

enum class TvSection { HOME, SEARCH, SUBSCRIPTIONS, LIBRARY, SETTINGS }

@Composable
fun TvNavigationRail(
    activeSection: TvSection,
    platform: VideoPlatform,
    profile: AccountProfile,
    onSelect: (TvSection) -> Unit,
    onSwitchPlatform: (VideoPlatform) -> Unit
) {
    val accent = LocalPlatformAccent.current
    Column(
        modifier = Modifier
            .width(196.dp)
            .fillMaxHeight()
            .background(ForkTubeColors.Surface)
            .padding(vertical = 20.dp, horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(
                "ForkTube",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = ForkTubeColors.TextPrimary
            )
            Text(
                platform.displayName,
                style = MaterialTheme.typography.labelSmall,
                color = accent
            )
        }

        Spacer(Modifier.height(6.dp))

        TvRailItem(Icons.Rounded.Home, "Главная", activeSection == TvSection.HOME, accent) { onSelect(TvSection.HOME) }
        TvRailItem(Icons.Rounded.Search, "Поиск", activeSection == TvSection.SEARCH, accent) { onSelect(TvSection.SEARCH) }
        TvRailItem(Icons.Rounded.Subscriptions, "Подписки", activeSection == TvSection.SUBSCRIPTIONS, accent) { onSelect(TvSection.SUBSCRIPTIONS) }
        TvRailItem(Icons.Rounded.VideoLibrary, "Библиотека", activeSection == TvSection.LIBRARY, accent) { onSelect(TvSection.LIBRARY) }
        TvRailItem(Icons.Rounded.Settings, "Настройки", activeSection == TvSection.SETTINGS, accent) { onSelect(TvSection.SETTINGS) }

        Spacer(Modifier.weight(1f))

        val other = if (platform == VideoPlatform.YOUTUBE) VideoPlatform.RUTUBE else VideoPlatform.YOUTUBE
        TvRailButton(
            label = "Открыть ${other.displayName}",
            accent = ForkTubeColors.accentFor(other),
            onClick = { onSwitchPlatform(other) }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (profile.signedIn && profile.avatarUrl.isNotBlank()) {
                AsyncImage(
                    model = profile.avatarUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(22.dp).clip(CircleShape)
                )
            } else {
                Icon(
                    Icons.Rounded.AccountCircle,
                    null,
                    tint = if (profile.signedIn) accent else ForkTubeColors.TextMuted,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = if (profile.signedIn) profile.displayName.ifBlank { "Аккаунт" } else "Гость",
                style = MaterialTheme.typography.labelSmall,
                color = ForkTubeColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TvRailItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> ForkTubeColors.SurfaceFocused
        selected -> ForkTubeColors.SurfaceElevated
        else -> Color.Transparent
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = when {
            focused -> BorderStroke(2.5.dp, Color.White)
            selected -> BorderStroke(1.dp, accent.copy(alpha = 0.7f))
            else -> null
        },
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .focusable()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                icon,
                label,
                tint = if (selected || focused) accent else ForkTubeColors.TextSecondary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected || focused) ForkTubeColors.TextPrimary else ForkTubeColors.TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TvRailButton(label: String, accent: Color, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (focused) ForkTubeColors.SurfaceFocused else ForkTubeColors.SurfaceElevated,
        border = BorderStroke(if (focused) 2.5.dp else 1.dp, if (focused) Color.White else accent),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .focusable()
    ) {
        Box(
            modifier = Modifier.padding(vertical = 9.dp, horizontal = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = ForkTubeColors.TextPrimary, maxLines = 1)
        }
    }
}

@Composable
fun TvVideoGrid(
    title: String,
    state: ApiResult<List<VideoItem>>?,
    isLoading: Boolean,
    resumePositions: Map<String, Long> = emptyMap(),
    categories: List<FeedCategory> = emptyList(),
    selectedCategoryId: String = "",
    onSelectCategory: ((FeedCategory) -> Unit)? = null,
    emptyTitle: String,
    emptySubtitle: String,
    onRetry: () -> Unit,
    onVideoClick: (VideoItem) -> Unit
) {
    val gridState = rememberLazyGridState()
    val accent = LocalPlatformAccent.current
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 18.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = ForkTubeColors.TextPrimary
            )
            TvFocusableButton(label = "Обновить", icon = Icons.Rounded.Refresh, onClick = onRetry)
        }

        if (categories.isNotEmpty() && onSelectCategory != null) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(categories, key = { "tvcat:${it.id}" }) { cat ->
                    val sel = cat.id == selectedCategoryId
                    TvFocusableButton(
                        label = cat.label,
                        accent = if (sel) accent else null,
                        onClick = { onSelectCategory(cat) }
                    )
                }
            }
        }

        when {
            isLoading -> LoadingState()
            state is ApiResult.Error -> ErrorState(state.message, onRetry)
            state is ApiResult.Success && state.data.isEmpty() -> EmptyState(emptyTitle, emptySubtitle)
            state is ApiResult.Success -> {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 230.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(state.data, key = { "${it.platform.storageValue}:${it.id}" }) { item ->
                        TvVideoCard(
                            item = item,
                            resumePositionMs = resumePositions[item.id] ?: item.resumePositionMs,
                            onClick = { onVideoClick(item) }
                        )
                    }
                }
            }
            else -> LoadingState()
        }
    }
}

@Composable
fun TvSearchScreen(
    platform: VideoPlatform,
    query: String,
    history: List<String>,
    results: ApiResult<List<VideoItem>>?,
    isLoading: Boolean,
    resumePositions: Map<String, Long>,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onVideoClick: (VideoItem) -> Unit
) {
    val accent = LocalPlatformAccent.current
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 18.dp)) {
        Text(
            "Поиск · ${platform.displayName}",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = ForkTubeColors.TextPrimary,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text("Введите запрос", color = ForkTubeColors.TextMuted) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) onSubmit(query) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = ForkTubeColors.Border,
                    focusedTextColor = ForkTubeColors.TextPrimary,
                    unfocusedTextColor = ForkTubeColors.TextPrimary,
                    cursorColor = accent
                ),
                modifier = Modifier.weight(1f)
            )
            TvFocusableButton("Найти", Icons.Rounded.Search, accent = accent) {
                if (query.isNotBlank()) onSubmit(query)
            }
        }

        if (history.isNotEmpty() && results == null) {
            Text(
                "Недавние запросы",
                style = MaterialTheme.typography.labelMedium,
                color = ForkTubeColors.TextSecondary,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(history) { item ->
                    TvFocusableButton(item) {
                        onQueryChange(item)
                        onSubmit(item)
                    }
                }
            }
        }

        if (isLoading) {
            LoadingState()
        } else if (results is ApiResult.Error) {
            ErrorState(results.message) { onSubmit(query) }
        } else if (results is ApiResult.Success) {
            if (results.data.isEmpty()) {
                EmptyState("Ничего не найдено", "Попробуйте другой запрос")
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 230.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(results.data, key = { "tvs:${it.platform.storageValue}:${it.id}" }) { item ->
                        TvVideoCard(
                            item = item,
                            resumePositionMs = resumePositions[item.id] ?: 0L,
                            onClick = { onVideoClick(item) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TvLibraryScreen(
    history: List<VideoItem>,
    watchLater: List<VideoItem>,
    channels: List<ChannelRef>,
    resumePositions: Map<String, Long>,
    onVideoClick: (VideoItem) -> Unit,
    onChannelClick: (ChannelRef) -> Unit,
    onClearHistory: () -> Unit
) {
    var section by remember { mutableStateOf(LibrarySection.HISTORY) }
    val accent = LocalPlatformAccent.current

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 18.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TvFocusableButton("История", accent = if (section == LibrarySection.HISTORY) accent else null) { section = LibrarySection.HISTORY }
            TvFocusableButton("Смотреть позже", accent = if (section == LibrarySection.WATCH_LATER) accent else null) { section = LibrarySection.WATCH_LATER }
            TvFocusableButton("Каналы (${channels.size})", accent = if (section == LibrarySection.CHANNELS) accent else null) { section = LibrarySection.CHANNELS }
            Spacer(Modifier.weight(1f))
            if (section == LibrarySection.HISTORY && history.isNotEmpty()) {
                TvFocusableButton("Очистить историю", onClick = onClearHistory)
            }
        }

        when (section) {
            LibrarySection.HISTORY -> {
                if (history.isEmpty()) EmptyState("История пуста", "Здесь появятся просмотренные видео")
                else LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 230.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(history, key = { "tvh:${it.platform.storageValue}:${it.id}" }) { item ->
                        TvVideoCard(item = item, resumePositionMs = resumePositions[item.id] ?: item.resumePositionMs) { onVideoClick(item) }
                    }
                }
            }
            LibrarySection.WATCH_LATER -> {
                if (watchLater.isEmpty()) EmptyState("Список пуст", "Добавляйте видео кнопкой «Позже»")
                else LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 230.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(watchLater, key = { "tvw:${it.platform.storageValue}:${it.id}" }) { item ->
                        TvVideoCard(item = item, resumePositionMs = resumePositions[item.id] ?: 0L) { onVideoClick(item) }
                    }
                }
            }
            LibrarySection.CHANNELS -> {
                if (channels.isEmpty()) EmptyState("Нет подписок", "Подписывайтесь на каналы при просмотре видео")
                else LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 220.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(channels, key = { "tvc:${it.platform.storageValue}:${it.id}" }) { ch ->
                        TvChannelTile(ch) { onChannelClick(ch) }
                    }
                }
            }
            LibrarySection.PLAYLISTS -> EmptyState("Плейлисты", "Используйте «Смотреть позже» на ТВ")
        }
    }
}

@Composable
private fun TvChannelTile(ch: ChannelRef, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (focused) ForkTubeColors.SurfaceFocused else ForkTubeColors.Surface,
        border = BorderStroke(if (focused) 2.5.dp else 1.dp, if (focused) Color.White else ForkTubeColors.BorderSubtle),
        modifier = Modifier.onFocusChanged { focused = it.isFocused }.focusable()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AsyncImage(
                model = ch.avatarUrl,
                contentDescription = ch.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(40.dp).clip(CircleShape).background(ForkTubeColors.SurfaceElevated)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(ch.name, style = MaterialTheme.typography.bodyMedium, color = ForkTubeColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(ch.platform.displayName, style = MaterialTheme.typography.labelSmall, color = ForkTubeColors.TextSecondary)
            }
        }
    }
}

@Composable
fun TvSettingsScreen(
    settings: ForkTubeSettings,
    profile: AccountProfile,
    onToggle: ((ForkTubeSettings) -> ForkTubeSettings) -> Unit,
    onSwitchPlatform: (VideoPlatform) -> Unit,
    onSwitchUiMode: (UiMode) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onSignIn: () -> Unit,
    onOpenQrLogin: () -> Unit,
    onSignOut: () -> Unit,
    onExit: () -> Unit
) {
    val accent = LocalPlatformAccent.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 26.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Настройки", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = ForkTubeColors.TextPrimary)

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = ForkTubeColors.Surface,
            border = BorderStroke(1.dp, ForkTubeColors.BorderSubtle)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    Icons.Rounded.AccountCircle,
                    null,
                    tint = if (profile.signedIn) accent else ForkTubeColors.TextSecondary,
                    modifier = Modifier.size(40.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (profile.signedIn) profile.displayName.ifBlank { "Аккаунт подключён" } else "Гостевой режим",
                        style = MaterialTheme.typography.titleMedium,
                        color = ForkTubeColors.TextPrimary
                    )
                    Text(
                        if (profile.signedIn) profile.subtitle.ifBlank { settings.platform.displayName } else "Войдите в ${settings.platform.displayName} для подписок и истории",
                        style = MaterialTheme.typography.bodySmall,
                        color = ForkTubeColors.TextSecondary
                    )
                }
                TvFocusableButton(
                    label = if (profile.signedIn) "Выйти" else "Войти",
                    accent = accent,
                    onClick = if (profile.signedIn) onSignOut else onSignIn
                )
            }
        }

        if (!profile.signedIn) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvFocusableButton(
                    label = "Вход по QR-коду с телефона",
                    accent = accent,
                    onClick = onOpenQrLogin
                )
            }
        }

        Text("Платформа", style = MaterialTheme.typography.labelMedium, color = ForkTubeColors.TextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvFocusableButton("YouTube", accent = if (settings.platform == VideoPlatform.YOUTUBE) ForkTubeColors.YouTubeAccent else null) {
                onSwitchPlatform(VideoPlatform.YOUTUBE)
            }
            TvFocusableButton("RuTube", accent = if (settings.platform == VideoPlatform.RUTUBE) ForkTubeColors.RuTubeAccent else null) {
                onSwitchPlatform(VideoPlatform.RUTUBE)
            }
        }

        Text("Фильтры и плеер", style = MaterialTheme.typography.labelMedium, color = ForkTubeColors.TextSecondary)
        TvSwitchRow("Автовоспроизведение следующего", settings.autoplayNext, accent) {
            onToggle { s -> s.copy(autoplayNext = !s.autoplayNext) }
        }
        TvSwitchRow("Скрывать Shorts", settings.hideShorts, accent) {
            onToggle { s -> s.copy(hideShorts = !s.hideShorts) }
        }
        if (settings.platform == VideoPlatform.YOUTUBE) {
            TvSwitchRow("SponsorBlock", settings.sponsorBlockEnabled, accent) {
                onToggle { s -> s.copy(sponsorBlockEnabled = !s.sponsorBlockEnabled) }
            }
            if (settings.sponsorBlockEnabled) {
                TvSwitchRow("Пропуск саморекламы", settings.skipSelfPromo, accent) {
                    onToggle { s -> s.copy(skipSelfPromo = !s.skipSelfPromo) }
                }
            }
        }

        Text("Диагностика и интерфейс", style = MaterialTheme.typography.labelMedium, color = ForkTubeColors.TextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvFocusableButton("Диагностика воспроизведения", Icons.Rounded.BugReport, onClick = onOpenDiagnostics)
            TvFocusableButton("Переключить на Телефон", Icons.Rounded.Smartphone) { onSwitchUiMode(UiMode.PHONE) }
            TvFocusableButton("Выход", onClick = onExit)
        }
    }
}

@Composable
fun TvVideoPlayerScreen(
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
    playerError: String?,
    loginRequired: Boolean,
    selectedQuality: StreamQuality?,
    activeSubtitle: SubtitleTrack?,
    sponsorSegments: List<SponsorSegment>,
    skippedToastLabel: String?,
    isSubscribed: Boolean,
    inWatchLater: Boolean,
    overlayWakeToken: Int,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onSwitchSource: () -> Unit,
    onSelectQuality: (StreamQuality) -> Unit,
    onSelectSubtitle: (SubtitleTrack?) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onToggleSubscribe: (ChannelRef) -> Unit,
    onToggleWatchLater: (VideoItem) -> Unit,
    onOpenRelated: (VideoItem) -> Unit,
    onUndoSponsorSkip: () -> Unit,
    onOpenSignIn: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenFallbackWeb: (String, String) -> Unit
) {
    val accent = LocalPlatformAccent.current
    var controlsVisible by remember { mutableStateOf(true) }
    val playBtnFocus = remember { FocusRequester() }
    val retryBtnFocus = remember { FocusRequester() }

    val effectiveError = playerError ?: detailsError
    val showLoading = (isLoadingDetails || isBuffering || isRetryingSource) && effectiveError == null
    val hasActiveError = effectiveError != null && !showLoading

    LaunchedEffect(overlayWakeToken) {
        controlsVisible = true
    }

    LaunchedEffect(controlsVisible, isPlaying, overlayWakeToken, hasActiveError) {
        if (controlsVisible && isPlaying && !hasActiveError) {
            delay(5000L)
            controlsVisible = false
        }
    }

    LaunchedEffect(controlsVisible, hasActiveError) {
        if (hasActiveError) runCatching { retryBtnFocus.requestFocus() }
        else if (controlsVisible) runCatching { playBtnFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable { controlsVisible = !controlsVisible }
    ) {
        ExoPlayerSurface(
            modifier = Modifier.fillMaxSize(),
            subtitleSizeSp = (settings.subtitleSizeSp + 4f).coerceAtMost(28f),
            subtitleBgOpacity = settings.subtitleBgOpacity
        )

        if (showLoading) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = accent, strokeWidth = 3.dp, modifier = Modifier.size(42.dp))
                    if (isLoadingDetails || isRetryingSource) {
                        Text(loadingStatusText.ifBlank { "Загрузка видео…" }, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                    }
                }
            }
        }

        // SponsorBlock skipped toast
        if (!skippedToastLabel.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.Black.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, accent),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(skippedToastLabel, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    TvFocusableButton("Отменить", accent = accent, onClick = onUndoSponsorSkip)
                }
            }
        }

        // Error overlay inside video screen
        if (hasActiveError) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.90f)).padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Icon(Icons.Rounded.ErrorOutline, null, tint = accent, modifier = Modifier.size(42.dp))
                    Text(effectiveError.orEmpty(), style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvFocusableButton("Повторить", Icons.Rounded.Refresh, accent = accent, modifier = Modifier.focusRequester(retryBtnFocus), onClick = onRetry)
                        TvFocusableButton("Сменить источник", Icons.Rounded.SwapHoriz, onClick = onSwitchSource)
                        if (details != null && details.fallbackWebUrl.isNotBlank()) {
                            TvFocusableButton("Веб-плеер", Icons.Rounded.OpenInBrowser) {
                                onOpenFallbackWeb(details.item.title, details.fallbackWebUrl)
                            }
                        }
                        TvFocusableButton("Лог", Icons.Rounded.BugReport, onClick = onOpenDiagnostics)
                        if (loginRequired) {
                            TvFocusableButton("Войти", onClick = onOpenSignIn)
                        }
                        TvFocusableButton("Назад", Icons.Rounded.ArrowBack, onClick = onClose)
                    }
                }
            }
            return@Box
        }

        if (controlsVisible) {
            val info = details
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.72f),
                            0.4f to Color.Black.copy(alpha = 0.25f),
                            0.7f to Color.Black.copy(alpha = 0.35f),
                            1f to Color.Black.copy(alpha = 0.85f)
                        )
                    )
                    .padding(horizontal = 28.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    TvFocusableButton("Назад", Icons.Rounded.ArrowBack, onClick = onClose)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            info?.item?.title ?: "Загрузка...",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (info != null) {
                            Text(
                                listOf(info.item.channelName, info.item.viewsText, info.item.publishedText).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = ForkTubeColors.TextSecondary
                            )
                        }
                    }
                    TvFocusableButton("Лог", Icons.Rounded.BugReport, onClick = onOpenDiagnostics)
                    if (info != null && info.fallbackWebUrl.isNotBlank()) {
                        TvFocusableButton("Веб-плеер", Icons.Rounded.OpenInBrowser) {
                            onOpenFallbackWeb(info.item.title, info.fallbackWebUrl)
                        }
                    }
                }

                // Bottom controls + progress + related shelf
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (durationMs > 0L && !isLiveStream) {
                        Column {
                            YouTubeStyleScrubber(
                                positionMs = positionMs,
                                bufferedPositionMs = bufferedPositionMs,
                                durationMs = durationMs,
                                accent = accent,
                                sponsorSegments = sponsorSegments,
                                onSeek = { PlayerHub.seekTo(it) }
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(formatTimeMs(positionMs), style = MaterialTheme.typography.labelSmall, color = Color.White)
                                Text(formatTimeMs(durationMs), style = MaterialTheme.typography.labelSmall, color = Color.White)
                            }
                        }
                    } else if (isLiveStream) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(8.dp).background(accent, CircleShape))
                            Text("ЭФИР", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TvFocusableButton("-10с", Icons.Rounded.Replay10) { PlayerHub.seekBy(-10_000L) }
                        TvFocusableButton(
                            label = if (isPlaying) "Пауза" else "Играть",
                            icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            accent = accent,
                            modifier = Modifier.focusRequester(playBtnFocus)
                        ) { PlayerHub.togglePlayPause() }
                        TvFocusableButton("+10с", Icons.Rounded.Forward10) { PlayerHub.seekBy(10_000L) }

                        if (info != null) {
                            val chRef = ChannelRef(info.item.channelId, info.item.platform, info.item.channelName, info.item.channelAvatarUrl)
                            if (chRef.id.isNotBlank()) {
                                TvFocusableButton(
                                    label = if (isSubscribed) "Подписка" else "Подписаться",
                                    accent = if (isSubscribed) accent else null
                                ) { onToggleSubscribe(chRef) }
                            }
                            TvFocusableButton(
                                label = if (inWatchLater) "В списке" else "Позже",
                                icon = if (inWatchLater) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder
                            ) { onToggleWatchLater(info.item) }
                            if (info.subtitles.isNotEmpty()) {
                                val nextSub = if (activeSubtitle == null) info.subtitles.first() else null
                                TvFocusableButton(
                                    label = if (activeSubtitle != null) "CC: ${activeSubtitle.languageCode}" else "CC: Выкл",
                                    icon = Icons.Rounded.ClosedCaption,
                                    accent = if (activeSubtitle != null) accent else null
                                ) { onSelectSubtitle(nextSub) }
                            }
                        }

                        Spacer(Modifier.weight(1f))

                        if (info != null && info.qualities.size > 1) {
                            val curIdx = info.qualities.indexOfFirst { it.url == selectedQuality?.url }.coerceAtLeast(0)
                            val nextQ = info.qualities[(curIdx + 1) % info.qualities.size]
                            TvFocusableButton(selectedQuality?.shortLabel ?: "Авто") { onSelectQuality(nextQ) }
                        }
                        val speeds = listOf(1.0f, 1.25f, 1.5f, 2.0f)
                        val spdIdx = speeds.indexOfFirst { kotlin.math.abs(it - settings.playbackSpeed) < 0.05f }.coerceAtLeast(0)
                        val nextSpd = speeds[(spdIdx + 1) % speeds.size]
                        TvFocusableButton("${if (settings.playbackSpeed == 1.0f) "1" else settings.playbackSpeed}×") { onSetSpeed(nextSpd) }
                    }

                    if (info != null && info.related.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(info.related.take(10), key = { "tvrel:${it.id}" }) { rel ->
                                TvVideoCard(
                                    item = rel,
                                    modifier = Modifier.width(210.dp),
                                    onClick = { onOpenRelated(rel) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvFocusableButton(
    label: String,
    icon: ImageVector? = null,
    accent: Color? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused && accent != null -> accent
        focused -> ForkTubeColors.SurfaceFocused
        accent != null -> accent.copy(alpha = 0.85f)
        else -> ForkTubeColors.SurfaceElevated
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = bg,
        border = BorderStroke(
            if (focused) 2.5.dp else 1.dp,
            if (focused) Color.White else (accent ?: ForkTubeColors.Border)
        ),
        modifier = modifier
            .onFocusChanged { focused = it.isFocused }
            .focusable()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1)
        }
    }
}

@Composable
private fun TvSwitchRow(label: String, checked: Boolean, accent: Color, onToggle: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(10.dp),
        color = if (focused) ForkTubeColors.SurfaceFocused else ForkTubeColors.Surface,
        border = BorderStroke(if (focused) 2.5.dp else 1.dp, if (focused) Color.White else ForkTubeColors.BorderSubtle),
        modifier = Modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .focusable()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = ForkTubeColors.TextPrimary)
            Box(
                modifier = Modifier
                    .background(if (checked) accent else ForkTubeColors.SurfaceElevated, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Text(if (checked) "ВКЛ" else "ВЫКЛ", style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
        }
    }
}
