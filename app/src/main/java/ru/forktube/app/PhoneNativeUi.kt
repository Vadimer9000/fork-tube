package ru.forktube.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import ru.forktube.core.AccountProfile
import ru.forktube.core.ApiResult
import ru.forktube.core.ChannelDetails
import ru.forktube.core.ChannelRef
import ru.forktube.core.ForkTubeColors
import ru.forktube.core.ForkTubeSettings
import ru.forktube.core.LocalPlatformAccent
import ru.forktube.core.StreamQuality
import ru.forktube.core.UiMode
import ru.forktube.core.VideoDetails
import ru.forktube.core.VideoItem
import ru.forktube.core.VideoPlatform

enum class AppTab { HOME, SEARCH, SUBSCRIPTIONS, LIBRARY }
enum class LibrarySection { HISTORY, WATCH_LATER, CHANNELS }

@Composable
fun PhoneTopHeader(
    platform: VideoPlatform,
    profile: AccountProfile,
    onSwitchPlatform: (VideoPlatform) -> Unit,
    onOpenSettings: () -> Unit
) {
    val accent = LocalPlatformAccent.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ForkTubeColors.Surface)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "ForkTube",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = ForkTubeColors.TextPrimary
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .background(ForkTubeColors.SurfaceElevated, RoundedCornerShape(8.dp))
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    PlatformChip("YT", platform == VideoPlatform.YOUTUBE, ForkTubeColors.YouTubeAccent) {
                        onSwitchPlatform(VideoPlatform.YOUTUBE)
                    }
                    PlatformChip("RT", platform == VideoPlatform.RUTUBE, ForkTubeColors.RuTubeAccent) {
                        onSwitchPlatform(VideoPlatform.RUTUBE)
                    }
                }

                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(ForkTubeColors.SurfaceElevated)
                        .clickable(onClick = onOpenSettings),
                    contentAlignment = Alignment.Center
                ) {
                    if (profile.signedIn && profile.avatarUrl.isNotBlank()) {
                        AsyncImage(
                            model = profile.avatarUrl,
                            contentDescription = "Профиль",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = if (profile.signedIn) Icons.Rounded.AccountCircle else Icons.Rounded.Settings,
                            contentDescription = "Настройки",
                            tint = if (profile.signedIn) accent else ForkTubeColors.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = ForkTubeColors.BorderSubtle)
    }
}

@Composable
private fun PlatformChip(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) Color.White else ForkTubeColors.TextSecondary
        )
    }
}

@Composable
fun PhoneBottomNavBar(
    activeTab: AppTab,
    onSelect: (AppTab) -> Unit,
    onOpenSettings: () -> Unit
) {
    val accent = LocalPlatformAccent.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ForkTubeColors.Surface)
    ) {
        HorizontalDivider(color = ForkTubeColors.BorderSubtle)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(58.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PhoneNavBtn(Icons.Rounded.Home, "Главная", activeTab == AppTab.HOME, accent, Modifier.weight(1f)) {
                onSelect(AppTab.HOME)
            }
            PhoneNavBtn(Icons.Rounded.Search, "Поиск", activeTab == AppTab.SEARCH, accent, Modifier.weight(1f)) {
                onSelect(AppTab.SEARCH)
            }
            PhoneNavBtn(Icons.Rounded.Subscriptions, "Подписки", activeTab == AppTab.SUBSCRIPTIONS, accent, Modifier.weight(1f)) {
                onSelect(AppTab.SUBSCRIPTIONS)
            }
            PhoneNavBtn(Icons.Rounded.VideoLibrary, "Библиотека", activeTab == AppTab.LIBRARY, accent, Modifier.weight(1f)) {
                onSelect(AppTab.LIBRARY)
            }
            PhoneNavBtn(Icons.Rounded.Settings, "Меню", false, accent, Modifier.weight(1f), onOpenSettings)
        }
    }
}

@Composable
private fun PhoneNavBtn(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val tint = if (selected) accent else ForkTubeColors.TextSecondary
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) ForkTubeColors.TextPrimary else ForkTubeColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun PhoneFeedList(
    state: ApiResult<List<VideoItem>>?,
    isLoading: Boolean,
    watchLaterIds: Set<String>,
    emptyTitle: String,
    emptySubtitle: String,
    emptyActionLabel: String? = null,
    onEmptyAction: (() -> Unit)? = null,
    onRetry: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onChannelClick: (ChannelRef) -> Unit,
    onToggleWatchLater: (VideoItem) -> Unit
) {
    when {
        isLoading -> LoadingState()
        state is ApiResult.Error -> ErrorState(state.message, onRetry)
        state is ApiResult.Success && state.data.isEmpty() -> {
            EmptyState(emptyTitle, emptySubtitle, emptyActionLabel, onEmptyAction)
        }
        state is ApiResult.Success -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(state.data, key = { "${it.platform.storageValue}:${it.id}" }) { item ->
                    PhoneVideoCard(
                        item = item,
                        inWatchLater = "${item.platform.storageValue}:${item.id}" in watchLaterIds,
                        onClick = { onVideoClick(item) },
                        onChannelClick = if (item.channelId.isNotBlank()) {
                            { onChannelClick(ChannelRef(item.channelId, item.platform, item.channelName, item.channelAvatarUrl)) }
                        } else null,
                        onToggleWatchLater = { onToggleWatchLater(item) }
                    )
                    HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                }
            }
        }
        else -> LoadingState()
    }
}

@Composable
fun PhoneSearchTab(
    platform: VideoPlatform,
    query: String,
    history: List<String>,
    results: ApiResult<List<VideoItem>>?,
    isLoading: Boolean,
    watchLaterIds: Set<String>,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onClearHistory: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onChannelClick: (ChannelRef) -> Unit,
    onToggleWatchLater: (VideoItem) -> Unit
) {
    val accent = LocalPlatformAccent.current
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text("Поиск в ${platform.displayName}", color = ForkTubeColors.TextMuted) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) onSubmit(query) }),
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Rounded.Close, "Очистить", tint = ForkTubeColors.TextSecondary)
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = ForkTubeColors.Border,
                    focusedTextColor = ForkTubeColors.TextPrimary,
                    unfocusedTextColor = ForkTubeColors.TextPrimary,
                    cursorColor = accent
                ),
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = { if (query.isNotBlank()) onSubmit(query) },
                modifier = Modifier
                    .size(48.dp)
                    .background(accent, RoundedCornerShape(10.dp))
            ) {
                Icon(Icons.Rounded.Search, "Найти", tint = Color.White)
            }
        }

        if (results == null && !isLoading) {
            if (history.isEmpty()) {
                EmptyState("Поиск видео", "Введите запрос для поиска на ${platform.displayName}")
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("История поиска", style = MaterialTheme.typography.labelMedium, color = ForkTubeColors.TextSecondary)
                            Text(
                                "Очистить",
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                                modifier = Modifier.clickable(onClick = onClearHistory)
                            )
                        }
                    }
                    items(history) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onQueryChange(item)
                                    onSubmit(item)
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.History, null, tint = ForkTubeColors.TextMuted, modifier = Modifier.size(18.dp))
                            Text(item, style = MaterialTheme.typography.bodyMedium, color = ForkTubeColors.TextPrimary)
                        }
                    }
                }
            }
        } else {
            PhoneFeedList(
                state = results,
                isLoading = isLoading,
                watchLaterIds = watchLaterIds,
                emptyTitle = "Ничего не найдено",
                emptySubtitle = "Попробуйте другой запрос",
                onRetry = { onSubmit(query) },
                onVideoClick = onVideoClick,
                onChannelClick = onChannelClick,
                onToggleWatchLater = onToggleWatchLater
            )
        }
    }
}

@Composable
fun PhoneLibraryTab(
    history: List<VideoItem>,
    watchLater: List<VideoItem>,
    channels: List<ChannelRef>,
    watchLaterIds: Set<String>,
    onClearHistory: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onChannelClick: (ChannelRef) -> Unit,
    onToggleWatchLater: (VideoItem) -> Unit
) {
    var section by remember { mutableStateOf(LibrarySection.HISTORY) }
    val accent = LocalPlatformAccent.current

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LibraryPill("История", section == LibrarySection.HISTORY, accent) { section = LibrarySection.HISTORY }
            LibraryPill("Позже", section == LibrarySection.WATCH_LATER, accent) { section = LibrarySection.WATCH_LATER }
            LibraryPill("Каналы (${channels.size})", section == LibrarySection.CHANNELS, accent) { section = LibrarySection.CHANNELS }
        }

        when (section) {
            LibrarySection.HISTORY -> {
                if (history.isEmpty()) {
                    EmptyState("История пуста", "Просмотренные видео появятся здесь с позицией паузы")
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Text(
                                    "Очистить историю",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accent,
                                    modifier = Modifier.clickable(onClick = onClearHistory)
                                )
                            }
                        }
                        items(history, key = { "hist:${it.platform.storageValue}:${it.id}" }) { item ->
                            PhoneVideoCard(
                                item = item,
                                inWatchLater = "${item.platform.storageValue}:${item.id}" in watchLaterIds,
                                onClick = { onVideoClick(item) },
                                onChannelClick = if (item.channelId.isNotBlank()) {
                                    { onChannelClick(ChannelRef(item.channelId, item.platform, item.channelName, item.channelAvatarUrl)) }
                                } else null,
                                onToggleWatchLater = { onToggleWatchLater(item) }
                            )
                            HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                        }
                    }
                }
            }

            LibrarySection.WATCH_LATER -> {
                if (watchLater.isEmpty()) {
                    EmptyState("Список «Смотреть позже» пуст", "Нажмите значок закладки на любом видео")
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(watchLater, key = { "wl:${it.platform.storageValue}:${it.id}" }) { item ->
                            PhoneVideoCard(
                                item = item,
                                inWatchLater = true,
                                onClick = { onVideoClick(item) },
                                onChannelClick = if (item.channelId.isNotBlank()) {
                                    { onChannelClick(ChannelRef(item.channelId, item.platform, item.channelName, item.channelAvatarUrl)) }
                                } else null,
                                onToggleWatchLater = { onToggleWatchLater(item) }
                            )
                            HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                        }
                    }
                }
            }

            LibrarySection.CHANNELS -> {
                if (channels.isEmpty()) {
                    EmptyState("Нет подписок", "Подписывайтесь на каналы внутри экрана видео")
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(channels, key = { "${it.platform.storageValue}:${it.id}" }) { ch ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onChannelClick(ch) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                AsyncImage(
                                    model = ch.avatarUrl,
                                    contentDescription = ch.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(ForkTubeColors.SurfaceElevated)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ch.name, style = MaterialTheme.typography.bodyMedium, color = ForkTubeColors.TextPrimary)
                                    Text(ch.platform.displayName, style = MaterialTheme.typography.bodySmall, color = ForkTubeColors.TextSecondary)
                                }
                            }
                            HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryPill(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) ForkTubeColors.SurfaceFocused else ForkTubeColors.SurfaceElevated,
        border = BorderStroke(1.dp, if (selected) accent else ForkTubeColors.Border)
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) ForkTubeColors.TextPrimary else ForkTubeColors.TextSecondary
        )
    }
}

@Composable
fun PhoneChannelScreen(
    details: ApiResult<ChannelDetails>?,
    isLoading: Boolean,
    isSubscribed: Boolean,
    watchLaterIds: Set<String>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onToggleSubscribe: (ChannelRef) -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onToggleWatchLater: (VideoItem) -> Unit
) {
    val accent = LocalPlatformAccent.current
    Column(modifier = Modifier.fillMaxSize().background(ForkTubeColors.Background).statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(52.dp).background(ForkTubeColors.Surface).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, "Назад", tint = ForkTubeColors.TextPrimary)
            }
            Text(
                text = (details as? ApiResult.Success)?.data?.name ?: "Канал",
                style = MaterialTheme.typography.titleMedium,
                color = ForkTubeColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        when {
            isLoading -> LoadingState()
            details is ApiResult.Error -> ErrorState(details.message, onRetry)
            details is ApiResult.Success -> {
                val ch = details.data
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            AsyncImage(
                                model = ch.avatarUrl,
                                contentDescription = ch.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(56.dp).clip(CircleShape).background(ForkTubeColors.SurfaceElevated)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ch.name, style = MaterialTheme.typography.titleMedium, color = ForkTubeColors.TextPrimary)
                                if (ch.subscribersText.isNotBlank()) {
                                    Text(ch.subscribersText, style = MaterialTheme.typography.bodySmall, color = ForkTubeColors.TextSecondary)
                                }
                            }
                            Button(
                                onClick = { onToggleSubscribe(ChannelRef(ch.id, ch.platform, ch.name, ch.avatarUrl)) },
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isSubscribed) ForkTubeColors.SurfaceElevated else accent,
                                    contentColor = Color.White
                                )
                            ) {
                                Text(if (isSubscribed) "Вы подписаны" else "Подписаться")
                            }
                        }
                        HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                    }
                    items(ch.videos, key = { "ch:${it.platform.storageValue}:${it.id}" }) { item ->
                        PhoneVideoCard(
                            item = item,
                            inWatchLater = "${item.platform.storageValue}:${item.id}" in watchLaterIds,
                            onClick = { onVideoClick(item) },
                            onToggleWatchLater = { onToggleWatchLater(item) }
                        )
                        HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                    }
                }
            }
            else -> LoadingState()
        }
    }
}

@Composable
fun PhoneVideoPlayerScreen(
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
    isSubscribed: Boolean,
    inWatchLater: Boolean,
    inPipMode: Boolean,
    watchLaterIds: Set<String>,
    onMinimize: () -> Unit,
    onRetry: () -> Unit,
    onSelectQuality: (StreamQuality) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onToggleSubscribe: (ChannelRef) -> Unit,
    onToggleWatchLater: (VideoItem) -> Unit,
    onOpenChannel: (ChannelRef) -> Unit,
    onOpenRelated: (VideoItem) -> Unit,
    onEnterPip: () -> Unit,
    onOpenFallbackWeb: (String, String) -> Unit
) {
    val accent = LocalPlatformAccent.current
    var controlsVisible by remember { mutableStateOf(true) }
    var descExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(controlsVisible, isPlaying) {
        if (controlsVisible && isPlaying) {
            delay(3500L)
            controlsVisible = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ForkTubeColors.Background)
            .then(if (inPipMode) Modifier else Modifier.statusBarsPadding())
    ) {
        // Native ExoPlayer surface
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { controlsVisible = !controlsVisible })
                }
        ) {
            ExoPlayerSurface(modifier = Modifier.fillMaxSize())

            if ((isBuffering || isLoadingDetails) && !inPipMode) {
                CircularProgressIndicator(
                    color = accent,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.align(Alignment.Center).size(34.dp)
                )
            }

            if (controlsVisible && !inPipMode) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.42f))
                ) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onMinimize) {
                            Icon(Icons.Rounded.KeyboardArrowDown, "Свернуть", tint = Color.White)
                        }
                        Row {
                            IconButton(onClick = onEnterPip) {
                                Icon(Icons.Rounded.PictureInPictureAlt, "PiP", tint = Color.White)
                            }
                            if (details != null && details.fallbackWebUrl.isNotBlank()) {
                                IconButton(onClick = { onOpenFallbackWeb(details.item.title, details.fallbackWebUrl) }) {
                                    Icon(Icons.Rounded.OpenInBrowser, "Веб-плеер", tint = Color.White)
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        IconButton(onClick = { PlayerHub.seekBy(-10_000L) }) {
                            Icon(Icons.Rounded.Replay10, "-10с", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        IconButton(
                            onClick = { PlayerHub.togglePlayPause() },
                            modifier = Modifier
                                .size(52.dp)
                                .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                        ) {
                            Icon(
                                if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                if (isPlaying) "Пауза" else "Играть",
                                tint = Color.White,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        IconButton(onClick = { PlayerHub.seekBy(10_000L) }) {
                            Icon(Icons.Rounded.Forward10, "+10с", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                    }

                    if (durationMs > 0L) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Slider(
                                value = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                                onValueChange = { frac -> PlayerHub.seekTo((frac * durationMs).toLong()) },
                                colors = SliderDefaults.colors(
                                    thumbColor = accent,
                                    activeTrackColor = accent,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                                ),
                                modifier = Modifier.height(24.dp)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(formatTimeMs(positionMs), style = MaterialTheme.typography.labelSmall, color = Color.White)
                                Text(formatTimeMs(durationMs), style = MaterialTheme.typography.labelSmall, color = Color.White)
                            }
                        }
                    }
                }
            }
        }

        if (inPipMode) return@Column

        // Below player content
        if (detailsError != null && details == null) {
            ErrorState(detailsError, onRetry)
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
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = playerError ?: "Поток этого видео защищён или недоступен напрямую.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ForkTubeColors.TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                if (info.fallbackWebUrl.isNotBlank()) {
                                    TextButton(onClick = { onOpenFallbackWeb(info.item.title, info.fallbackWebUrl) }) {
                                        Text("Веб-плеер", color = accent)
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

                    // Channel row + subscribe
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

                    // Action chips (Watch later, Quality, Speed)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ActionChip(
                            icon = if (inWatchLater) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            label = if (inWatchLater) "В списке" else "Позже",
                            selected = inWatchLater,
                            accent = accent,
                            onClick = { onToggleWatchLater(info.item) }
                        )
                        listOf(1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                            val label = if (spd == 1.0f) "1×" else "${spd}×"
                            val active = kotlin.math.abs(playbackSpeed - spd) < 0.05f
                            ActionChip(null, label, active, accent) { onSetSpeed(spd) }
                        }
                    }

                    if (info.qualities.size > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            info.qualities.forEach { q ->
                                val active = selectedQuality?.url == q.url
                                ActionChip(null, q.label, active, accent) { onSelectQuality(q) }
                            }
                        }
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
private fun ActionChip(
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
            Text(label, style = MaterialTheme.typography.labelSmall, color = ForkTubeColors.TextPrimary)
        }
    }
}

@Composable
fun MiniPlayerBar(
    video: VideoItem,
    isPlaying: Boolean,
    onExpand: () -> Unit,
    onTogglePlay: () -> Unit,
    onClose: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().background(ForkTubeColors.SurfaceElevated)) {
        HorizontalDivider(color = ForkTubeColors.Border)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .clickable(onClick = onExpand)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(72.dp)
                    .height(42.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(video.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = ForkTubeColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(video.channelName.ifBlank { video.platform.displayName }, style = MaterialTheme.typography.labelSmall, color = ForkTubeColors.TextSecondary, maxLines = 1)
            }
            IconButton(onClick = onTogglePlay) {
                Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Плей/Пауза", tint = ForkTubeColors.TextPrimary)
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, "Закрыть", tint = ForkTubeColors.TextSecondary)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneNativeSettingsSheet(
    settings: ForkTubeSettings,
    profile: AccountProfile,
    onToggle: ((ForkTubeSettings) -> ForkTubeSettings) -> Unit,
    onSwitchPlatform: (VideoPlatform) -> Unit,
    onSwitchUiMode: (UiMode) -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    val accent = LocalPlatformAccent.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ForkTubeColors.Surface,
        contentColor = ForkTubeColors.TextPrimary,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Настройки", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)

            // Account card
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ForkTubeColors.SurfaceElevated,
                border = BorderStroke(1.dp, ForkTubeColors.BorderSubtle)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (profile.signedIn && profile.avatarUrl.isNotBlank()) {
                        AsyncImage(
                            model = profile.avatarUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(38.dp).clip(CircleShape)
                        )
                    } else {
                        Icon(
                            Icons.Rounded.AccountCircle,
                            null,
                            tint = if (profile.signedIn) accent else ForkTubeColors.TextSecondary,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (profile.signedIn) profile.displayName.ifBlank { "Аккаунт подключён" } else "Гостевой режим",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            if (profile.signedIn) profile.subtitle.ifBlank { settings.platform.displayName } else "Войдите для подписок и истории",
                            style = MaterialTheme.typography.bodySmall,
                            color = ForkTubeColors.TextSecondary
                        )
                    }
                    TextButton(
                        onClick = if (profile.signedIn) onSignOut else onSignIn,
                        colors = ButtonDefaults.textButtonColors(contentColor = accent)
                    ) {
                        Text(if (profile.signedIn) "Выйти" else "Войти")
                    }
                }
            }

            // Platform switcher
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SegmentBtn("YouTube", settings.platform == VideoPlatform.YOUTUBE, ForkTubeColors.YouTubeAccent, null, Modifier.weight(1f)) {
                    onSwitchPlatform(VideoPlatform.YOUTUBE)
                }
                SegmentBtn("RuTube", settings.platform == VideoPlatform.RUTUBE, ForkTubeColors.RuTubeAccent, null, Modifier.weight(1f)) {
                    onSwitchPlatform(VideoPlatform.RUTUBE)
                }
            }

            // Interface mode switcher
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SegmentBtn("Телефон", settings.uiMode == UiMode.PHONE, accent, Icons.Rounded.Smartphone, Modifier.weight(1f)) {
                    onSwitchUiMode(UiMode.PHONE)
                }
                SegmentBtn("Android TV", settings.uiMode == UiMode.TV, accent, Icons.Rounded.Tv, Modifier.weight(1f)) {
                    onSwitchUiMode(UiMode.TV)
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ForkTubeColors.SurfaceElevated,
                border = BorderStroke(1.dp, ForkTubeColors.BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    SettingSwitch("Фоновое воспроизведение", "Аудио при выключенном экране", settings.backgroundPlayEnabled, accent) {
                        onToggle { s -> s.copy(backgroundPlayEnabled = it) }
                    }
                    if (settings.platform == VideoPlatform.YOUTUBE) {
                        HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                        SettingSwitch("SponsorBlock", "Автопропуск спонсорских вставок", settings.sponsorBlockEnabled, accent) {
                            onToggle { s -> s.copy(sponsorBlockEnabled = it) }
                        }
                        if (settings.sponsorBlockEnabled) {
                            SettingSwitch("Самореклама", null, settings.skipSelfPromo, accent) {
                                onToggle { s -> s.copy(skipSelfPromo = it) }
                            }
                            SettingSwitch("Интро", null, settings.skipIntro, accent) {
                                onToggle { s -> s.copy(skipIntro = it) }
                            }
                            SettingSwitch("Аутро", null, settings.skipOutro, accent) {
                                onToggle { s -> s.copy(skipOutro = it) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentBtn(
    label: String,
    selected: Boolean,
    accent: Color,
    icon: ImageVector?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) ForkTubeColors.SurfaceFocused else ForkTubeColors.SurfaceElevated,
        border = BorderStroke(1.dp, if (selected) accent else ForkTubeColors.Border),
        modifier = modifier.height(42.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(icon, null, tint = if (selected) accent else ForkTubeColors.TextSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(label, style = MaterialTheme.typography.labelMedium, color = if (selected) ForkTubeColors.TextPrimary else ForkTubeColors.TextSecondary)
        }
    }
}

@Composable
private fun SettingSwitch(title: String, subtitle: String?, checked: Boolean, accent: Color, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = ForkTubeColors.TextPrimary)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ForkTubeColors.TextSecondary)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = accent)
        )
    }
}
