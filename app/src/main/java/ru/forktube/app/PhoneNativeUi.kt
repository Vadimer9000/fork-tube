package ru.forktube.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import ru.forktube.core.AccountProfile
import ru.forktube.core.ApiResult
import ru.forktube.core.ChannelDetails
import ru.forktube.core.ChannelRef
import ru.forktube.core.FeedCategory
import ru.forktube.core.ForkTubeColors
import ru.forktube.core.ForkTubeSettings
import ru.forktube.core.LocalPlatformAccent
import ru.forktube.core.PlaylistItem
import ru.forktube.core.SearchDuration
import ru.forktube.core.SearchFilters
import ru.forktube.core.SearchSort
import ru.forktube.core.SearchType
import ru.forktube.core.UiMode
import ru.forktube.core.VideoItem
import ru.forktube.core.VideoPlatform

enum class AppTab { HOME, SEARCH, SUBSCRIPTIONS, LIBRARY }
enum class LibrarySection { HISTORY, WATCH_LATER, PLAYLISTS, CHANNELS }

@Composable
fun PhoneTopHeader(
    platform: VideoPlatform,
    profile: AccountProfile,
    onSwitchPlatform: (VideoPlatform) -> Unit,
    onOpenSettings: () -> Unit,
    onSignInClick: () -> Unit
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

                if (profile.signedIn) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(ForkTubeColors.SurfaceElevated)
                            .clickable(onClick = onOpenSettings),
                        contentAlignment = Alignment.Center
                    ) {
                        if (profile.avatarUrl.isNotBlank()) {
                            AsyncImage(
                                model = profile.avatarUrl,
                                contentDescription = "Профиль",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = "Профиль",
                                tint = accent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                } else {
                    Surface(
                        onClick = onSignInClick,
                        shape = RoundedCornerShape(16.dp),
                        color = ForkTubeColors.SurfaceElevated,
                        border = BorderStroke(1.dp, ForkTubeColors.Border)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.AccountCircle, null, tint = accent, modifier = Modifier.size(16.dp))
                            Text("Войти", style = MaterialTheme.typography.labelSmall, color = ForkTubeColors.TextPrimary)
                        }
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
fun CategoryChipsRow(
    categories: List<FeedCategory>,
    selectedId: String,
    onSelect: (FeedCategory) -> Unit
) {
    val accent = LocalPlatformAccent.current
    if (categories.isEmpty()) return
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .background(ForkTubeColors.Background)
            .padding(vertical = 8.dp),
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        items(categories, key = { "${it.platform.storageValue}:${it.id}" }) { cat ->
            val selected = cat.id == selectedId
            Surface(
                onClick = { onSelect(cat) },
                shape = RoundedCornerShape(8.dp),
                color = if (selected) accent else ForkTubeColors.SurfaceElevated,
                border = BorderStroke(1.dp, if (selected) accent else ForkTubeColors.BorderSubtle)
            ) {
                Text(
                    text = cat.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) Color.White else ForkTubeColors.TextPrimary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneFeedList(
    state: ApiResult<List<VideoItem>>?,
    isLoading: Boolean,
    isRefreshing: Boolean = false,
    isLoadingMore: Boolean = false,
    hasMore: Boolean = false,
    watchLaterIds: Set<String>,
    resumePositions: Map<String, Long>,
    emptyTitle: String,
    emptySubtitle: String,
    emptyActionLabel: String? = null,
    onEmptyAction: (() -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    onLoadMore: (() -> Unit)? = null,
    onRetry: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onChannelClick: (ChannelRef) -> Unit,
    onToggleWatchLater: (VideoItem) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onHideVideo: (VideoItem) -> Unit,
    headerContent: (@Composable () -> Unit)? = null
) {
    val listState = rememberLazyListState()
    val accent = LocalPlatformAccent.current

    // Infinite scroll trigger near bottom
    if (onLoadMore != null && hasMore && !isLoadingMore && !isLoading) {
        val shouldLoadMore by remember {
            derivedStateOf {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                val total = listState.layoutInfo.totalItemsCount
                total > 0 && lastVisible >= total - 4
            }
        }
        LaunchedEffect(shouldLoadMore) {
            if (shouldLoadMore) onLoadMore()
        }
    }

    val body: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxSize()) {
            if (headerContent != null) headerContent()
            when {
                isLoading && !isRefreshing -> FeedShimmerSkeleton(count = 4)
                state is ApiResult.Error -> ErrorState(state.message, onRetry)
                state is ApiResult.Success && state.data.isEmpty() -> {
                    EmptyState(emptyTitle, emptySubtitle, emptyActionLabel, onEmptyAction)
                }
                state is ApiResult.Success -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 18.dp)
                    ) {
                        items(state.data, key = { "${it.platform.storageValue}:${it.id}" }) { item ->
                            PhoneVideoCard(
                                item = item,
                                inWatchLater = "${item.platform.storageValue}:${item.id}" in watchLaterIds,
                                resumePositionMs = resumePositions[item.id] ?: item.resumePositionMs,
                                onClick = { onVideoClick(item) },
                                onChannelClick = if (item.channelId.isNotBlank()) {
                                    { onChannelClick(ChannelRef(item.channelId, item.platform, item.channelName, item.channelAvatarUrl)) }
                                } else null,
                                onToggleWatchLater = { onToggleWatchLater(item) },
                                onAddToPlaylist = { onAddToPlaylist(item) },
                                onHideVideo = { onHideVideo(item) }
                            )
                            HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                        }
                        if (isLoadingMore) {
                            item {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                                }
                            }
                        }
                    }
                }
                else -> FeedShimmerSkeleton(count = 4)
            }
        }
    }

    if (onRefresh != null) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize()
        ) {
            body()
        }
    } else {
        body()
    }
}

@Composable
fun PhoneSearchTab(
    platform: VideoPlatform,
    query: String,
    suggestions: List<String>,
    filters: SearchFilters,
    history: List<String>,
    results: ApiResult<List<VideoItem>>?,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    hasMore: Boolean,
    watchLaterIds: Set<String>,
    resumePositions: Map<String, Long>,
    onQueryChange: (String) -> Unit,
    onFiltersChange: (SearchFilters) -> Unit,
    onSubmit: (String) -> Unit,
    onLoadMore: () -> Unit,
    onRemoveHistoryItem: (String) -> Unit,
    onClearHistory: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onChannelClick: (ChannelRef) -> Unit,
    onToggleWatchLater: (VideoItem) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onHideVideo: (VideoItem) -> Unit
) {
    val accent = LocalPlatformAccent.current
    val quickQueries = remember(platform) {
        if (platform == VideoPlatform.YOUTUBE) {
            listOf("новости сегодня", "технологии обзоры", "музыка 2026", "игры прохождение", "наука", "авто")
        } else {
            listOf("блогеры", "обзор техники", "фильмы и шоу", "игры", "наука", "авто")
        }
    }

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

        // Filter chips (Type, Sort, Duration)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SearchType.entries.forEach { t ->
                CompactFilterPill(t.label, filters.type == t, accent) {
                    onFiltersChange(filters.copy(type = t))
                }
            }
            VerticalDivider(modifier = Modifier.height(22.dp), color = ForkTubeColors.Border)
            SearchSort.entries.forEach { s ->
                CompactFilterPill(s.label, filters.sort == s, accent) {
                    onFiltersChange(filters.copy(sort = s))
                }
            }
            VerticalDivider(modifier = Modifier.height(22.dp), color = ForkTubeColors.Border)
            SearchDuration.entries.filter { it != SearchDuration.ANY }.forEach { d ->
                CompactFilterPill(d.label, filters.duration == d, accent) {
                    val next = if (filters.duration == d) SearchDuration.ANY else d
                    onFiltersChange(filters.copy(duration = next))
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // Live autocomplete suggestions while typing
        if (suggestions.isNotEmpty() && results == null && !isLoading) {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(suggestions) { s ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onQueryChange(s)
                                onSubmit(s)
                            }
                            .padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.Search, null, tint = ForkTubeColors.TextMuted, modifier = Modifier.size(18.dp))
                        Text(s, style = MaterialTheme.typography.bodyMedium, color = ForkTubeColors.TextPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(
                            onClick = { onQueryChange(s) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Rounded.NorthWest, "Вставить", tint = ForkTubeColors.TextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            return@Column
        }

        if (results == null && !isLoading) {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                if (history.isNotEmpty()) {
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
                    items(history, key = { "sh:$it" }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onQueryChange(item)
                                    onSubmit(item)
                                }
                                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.History, null, tint = ForkTubeColors.TextMuted, modifier = Modifier.size(18.dp))
                            Text(item, style = MaterialTheme.typography.bodyMedium, color = ForkTubeColors.TextPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(
                                onClick = { onRemoveHistoryItem(item) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Rounded.Close, "Удалить", tint = ForkTubeColors.TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                item {
                    Text(
                        "Популярные запросы",
                        style = MaterialTheme.typography.labelMedium,
                        color = ForkTubeColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickQueries.forEach { q ->
                            CompactFilterPill(q, false, accent) {
                                onQueryChange(q)
                                onSubmit(q)
                            }
                        }
                    }
                }
            }
        } else {
            PhoneFeedList(
                state = results,
                isLoading = isLoading,
                isLoadingMore = isLoadingMore,
                hasMore = hasMore,
                watchLaterIds = watchLaterIds,
                resumePositions = resumePositions,
                emptyTitle = "Ничего не найдено",
                emptySubtitle = "Попробуйте другой запрос или измените фильтры",
                onLoadMore = onLoadMore,
                onRetry = { onSubmit(query) },
                onVideoClick = onVideoClick,
                onChannelClick = onChannelClick,
                onToggleWatchLater = onToggleWatchLater,
                onAddToPlaylist = onAddToPlaylist,
                onHideVideo = onHideVideo
            )
        }
    }
}

@Composable
private fun CompactFilterPill(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) accent.copy(alpha = 0.22f) else ForkTubeColors.SurfaceElevated,
        border = BorderStroke(1.dp, if (selected) accent else ForkTubeColors.BorderSubtle)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) Color.White else ForkTubeColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
fun PhoneLibraryTab(
    history: List<VideoItem>,
    watchLater: List<VideoItem>,
    playlists: List<PlaylistItem>,
    channels: List<ChannelRef>,
    watchLaterIds: Set<String>,
    resumePositions: Map<String, Long>,
    isSyncing: Boolean,
    syncStatusText: String,
    onClearHistory: () -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onOpenPlaylist: (PlaylistItem) -> Unit,
    onExportLibrary: () -> Unit,
    onImportLibrary: (String) -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onChannelClick: (ChannelRef) -> Unit,
    onToggleWatchLater: (VideoItem) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit,
    onHideVideo: (VideoItem) -> Unit
) {
    var section by remember { mutableStateOf(LibrarySection.HISTORY) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var showImportDialog by remember { mutableStateOf(false) }
    var importPayload by remember { mutableStateOf("") }
    val accent = LocalPlatformAccent.current

    Column(modifier = Modifier.fillMaxSize()) {
        // Sync status + export/import bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isSyncing) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                } else {
                    Icon(Icons.Rounded.Sync, null, tint = ForkTubeColors.TextMuted, modifier = Modifier.size(15.dp))
                }
                Text(
                    text = syncStatusText.ifBlank { "Локальная библиотека" },
                    style = MaterialTheme.typography.labelSmall,
                    color = ForkTubeColors.TextSecondary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = onExportLibrary, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.FileUpload, "Экспорт JSON", tint = ForkTubeColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { showImportDialog = true }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.FileDownload, "Импорт JSON / Takeout", tint = ForkTubeColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LibraryPill("История", section == LibrarySection.HISTORY, accent) { section = LibrarySection.HISTORY }
            LibraryPill("Позже (${watchLater.size})", section == LibrarySection.WATCH_LATER, accent) { section = LibrarySection.WATCH_LATER }
            LibraryPill("Плейлисты (${playlists.size})", section == LibrarySection.PLAYLISTS, accent) { section = LibrarySection.PLAYLISTS }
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
                                resumePositionMs = resumePositions[item.id] ?: item.resumePositionMs,
                                onClick = { onVideoClick(item) },
                                onChannelClick = if (item.channelId.isNotBlank()) {
                                    { onChannelClick(ChannelRef(item.channelId, item.platform, item.channelName, item.channelAvatarUrl)) }
                                } else null,
                                onToggleWatchLater = { onToggleWatchLater(item) },
                                onAddToPlaylist = { onAddToPlaylist(item) },
                                onHideVideo = { onHideVideo(item) }
                            )
                            HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                        }
                    }
                }
            }

            LibrarySection.WATCH_LATER -> {
                if (watchLater.isEmpty()) {
                    EmptyState("Список «Смотреть позже» пуст", "Откройте меню «⋮» на любом видео")
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(watchLater, key = { "wl:${it.platform.storageValue}:${it.id}" }) { item ->
                            PhoneVideoCard(
                                item = item,
                                inWatchLater = true,
                                resumePositionMs = resumePositions[item.id] ?: 0L,
                                onClick = { onVideoClick(item) },
                                onChannelClick = if (item.channelId.isNotBlank()) {
                                    { onChannelClick(ChannelRef(item.channelId, item.platform, item.channelName, item.channelAvatarUrl)) }
                                } else null,
                                onToggleWatchLater = { onToggleWatchLater(item) },
                                onAddToPlaylist = { onAddToPlaylist(item) }
                            )
                            HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                        }
                    }
                }
            }

            LibrarySection.PLAYLISTS -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Локальные плейлисты", style = MaterialTheme.typography.labelMedium, color = ForkTubeColors.TextSecondary)
                            TextButton(onClick = { showCreatePlaylist = true }) {
                                Icon(Icons.Rounded.Add, null, tint = accent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Создать", color = accent)
                            }
                        }
                    }
                    if (playlists.isEmpty()) {
                        item {
                            EmptyState("Нет плейлистов", "Создайте плейлист, чтобы группировать ролики")
                        }
                    } else {
                        items(playlists, key = { "pl:${it.id}" }) { pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenPlaylist(pl) }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Rounded.PlaylistPlay, null, tint = accent, modifier = Modifier.size(28.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pl.name, style = MaterialTheme.typography.bodyMedium, color = ForkTubeColors.TextPrimary)
                                    Text("${pl.videoCount} видео", style = MaterialTheme.typography.bodySmall, color = ForkTubeColors.TextSecondary)
                                }
                                IconButton(onClick = { onDeletePlaylist(pl.id) }) {
                                    Icon(Icons.Rounded.DeleteOutline, "Удалить", tint = ForkTubeColors.TextMuted)
                                }
                            }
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

    if (showCreatePlaylist) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylist = false },
            containerColor = ForkTubeColors.Surface,
            title = { Text("Новый плейлист") },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text("Название") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = newPlaylistName.trim()
                    if (clean.isNotEmpty()) {
                        onCreatePlaylist(clean)
                        newPlaylistName = ""
                    }
                    showCreatePlaylist = false
                }) { Text("Создать", color = accent) }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylist = false }) { Text("Отмена") }
            }
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = ForkTubeColors.Surface,
            title = { Text("Импорт библиотеки / Takeout") },
            text = {
                OutlinedTextField(
                    value = importPayload,
                    onValueChange = { importPayload = it },
                    placeholder = { Text("Вставьте JSON ForkTube или CSV/JSON Google Takeout") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onImportLibrary(importPayload)
                    importPayload = ""
                    showImportDialog = false
                }) { Text("Импортировать", color = accent) }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Отмена") }
            }
        )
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
            color = if (selected) ForkTubeColors.TextPrimary else ForkTubeColors.TextSecondary,
            maxLines = 1
        )
    }
}

@Composable
fun PhoneChannelScreen(
    details: ApiResult<ChannelDetails>?,
    isLoading: Boolean,
    isSubscribed: Boolean,
    watchLaterIds: Set<String>,
    resumePositions: Map<String, Long>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onToggleSubscribe: (ChannelRef) -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onToggleWatchLater: (VideoItem) -> Unit,
    onAddToPlaylist: (VideoItem) -> Unit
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
            isLoading -> FeedShimmerSkeleton(count = 3)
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
                            resumePositionMs = resumePositions[item.id] ?: 0L,
                            onClick = { onVideoClick(item) },
                            onToggleWatchLater = { onToggleWatchLater(item) },
                            onAddToPlaylist = { onAddToPlaylist(item) }
                        )
                        HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                    }
                }
            }
            else -> FeedShimmerSkeleton(count = 3)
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
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = "Плей/Пауза",
                    tint = ForkTubeColors.TextPrimary
                )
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
    onOpenDiagnostics: () -> Unit,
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

            // Playback & UI toggles
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ForkTubeColors.SurfaceElevated,
                border = BorderStroke(1.dp, ForkTubeColors.BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    SettingSwitch("Фоновое воспроизведение", "Аудио при выключенном экране", settings.backgroundPlayEnabled, accent) {
                        onToggle { s -> s.copy(backgroundPlayEnabled = it) }
                    }
                    HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                    SettingSwitch("Автояркость (только видео)", "Не меняет яркость остального приложения", settings.autoBrightnessEnabled, accent) {
                        onToggle { s -> s.copy(autoBrightnessEnabled = it) }
                    }
                    HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                    SettingSwitch("Автовоспроизведение следующего", "Запускать следующее видео автоматически", settings.autoplayNext, accent) {
                        onToggle { s -> s.copy(autoplayNext = it) }
                    }
                    HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                    SettingSwitch("Скрывать Shorts", "Убирать короткие ролики из ленты", settings.hideShorts, accent) {
                        onToggle { s -> s.copy(hideShorts = it) }
                    }
                    if (settings.platform == VideoPlatform.YOUTUBE) {
                        HorizontalDivider(color = ForkTubeColors.BorderSubtle)
                        SettingSwitch("SponsorBlock", "Автопропуск сегментов с тостом «Отменить»", settings.sponsorBlockEnabled, accent) {
                            onToggle { s -> s.copy(sponsorBlockEnabled = it) }
                        }
                        if (settings.sponsorBlockEnabled) {
                            SettingSwitch("Реклама", null, settings.skipSponsor, accent) {
                                onToggle { s -> s.copy(skipSponsor = it) }
                            }
                            SettingSwitch("Самореклама", null, settings.skipSelfPromo, accent) {
                                onToggle { s -> s.copy(skipSelfPromo = it) }
                            }
                            SettingSwitch("Интро", null, settings.skipIntro, accent) {
                                onToggle { s -> s.copy(skipIntro = it) }
                            }
                            SettingSwitch("Аутро", null, settings.skipOutro, accent) {
                                onToggle { s -> s.copy(skipOutro = it) }
                            }
                            SettingSwitch("Интерактив (лайки/подписки)", null, settings.skipInteraction, accent) {
                                onToggle { s -> s.copy(skipInteraction = it) }
                            }
                        }
                    }
                }
            }

            // Subtitle styling
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ForkTubeColors.SurfaceElevated,
                border = BorderStroke(1.dp, ForkTubeColors.BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Размер субтитров: ${settings.subtitleSizeSp.toInt()} sp", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = settings.subtitleSizeSp,
                        onValueChange = { v -> onToggle { s -> s.copy(subtitleSizeSp = v) } },
                        valueRange = 12f..26f,
                        colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                    )
                    Text("Фон субтитров: ${(settings.subtitleBgOpacity * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = settings.subtitleBgOpacity,
                        onValueChange = { v -> onToggle { s -> s.copy(subtitleBgOpacity = v) } },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                    )
                }
            }

            // Diagnostics button
            OutlinedButton(
                onClick = {
                    onDismiss()
                    onOpenDiagnostics()
                },
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, ForkTubeColors.Border),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Icon(Icons.Rounded.BugReport, null, tint = accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Диагностика воспроизведения", color = ForkTubeColors.TextPrimary)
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
