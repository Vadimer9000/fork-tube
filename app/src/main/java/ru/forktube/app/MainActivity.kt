package ru.forktube.app

import android.Manifest
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.app.UiModeManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.forktube.core.AccountHelper
import ru.forktube.core.AccountProfile
import ru.forktube.core.ApiResult
import ru.forktube.core.ChannelDetails
import ru.forktube.core.ChannelRef
import ru.forktube.core.CommentItem
import ru.forktube.core.FeedCategory
import ru.forktube.core.ForkTubeColors
import ru.forktube.core.ForkTubeTheme
import ru.forktube.core.LocalLibraryDb
import ru.forktube.core.PlaybackDiagnosticEntry
import ru.forktube.core.PlaybackDiagnostics
import ru.forktube.core.PlaybackEventStage
import ru.forktube.core.PlaylistItem
import ru.forktube.core.RuTubeApiClient
import ru.forktube.core.SearchFilters
import ru.forktube.core.SettingsStore
import ru.forktube.core.SponsorBlockClient
import ru.forktube.core.SponsorSegment
import ru.forktube.core.StreamQuality
import ru.forktube.core.UiMode
import ru.forktube.core.VideoDetails
import ru.forktube.core.VideoItem
import ru.forktube.core.VideoPlatform
import ru.forktube.core.WebViewCookieJar
import ru.forktube.core.YouTubeInnerTubeClient
import ru.forktube.core.extractVideoIdFromUrl
import ru.forktube.core.pickPreferredQuality

class MainActivity : ComponentActivity() {
    private lateinit var settingsStore: SettingsStore
    private lateinit var libraryDb: LocalLibraryDb
    private val ytClient = YouTubeInnerTubeClient()
    private val rtClient = RuTubeApiClient()
    private val sponsorBlock = SponsorBlockClient()

    private val homeFeed = MutableStateFlow<ApiResult<List<VideoItem>>?>(null)
    private val homeLoading = MutableStateFlow(false)
    private val homeRefreshing = MutableStateFlow(false)
    private val homeLoadingMore = MutableStateFlow(false)
    private val homeContinuation = MutableStateFlow<String?>(null)
    private val homeCategories = MutableStateFlow<List<FeedCategory>>(emptyList())
    private val activeCategoryId = MutableStateFlow("all")

    private val subsFeed = MutableStateFlow<ApiResult<List<VideoItem>>?>(null)
    private val subsLoading = MutableStateFlow(false)
    private val subsRefreshing = MutableStateFlow(false)
    private val subsContinuation = MutableStateFlow<String?>(null)

    private val remoteHistory = MutableStateFlow<List<VideoItem>>(emptyList())
    private val isSyncing = MutableStateFlow(false)
    private val syncStatusText = MutableStateFlow("")

    private val searchResults = MutableStateFlow<ApiResult<List<VideoItem>>?>(null)
    private val searchLoading = MutableStateFlow(false)
    private val searchLoadingMore = MutableStateFlow(false)
    private val searchContinuation = MutableStateFlow<String?>(null)
    private val searchSuggestions = MutableStateFlow<List<String>>(emptyList())
    private val searchFilters = MutableStateFlow(SearchFilters())
    private var suggestJob: Job? = null

    private val channelDetails = MutableStateFlow<ApiResult<ChannelDetails>?>(null)
    private val channelLoading = MutableStateFlow(false)
    private val activeChannelRef = MutableStateFlow<ChannelRef?>(null)
    private val activePlaylist = MutableStateFlow<PlaylistItem?>(null)
    private val playlistTargetVideo = MutableStateFlow<VideoItem?>(null)

    private val profileState = MutableStateFlow(AccountProfile())

    private val videoDetails = MutableStateFlow<VideoDetails?>(null)
    private val videoLoading = MutableStateFlow(false)
    private val videoError = MutableStateFlow<String?>(null)
    private val playerExpanded = MutableStateFlow(false)

    private val showComments = MutableStateFlow(false)
    private val commentsList = MutableStateFlow<List<CommentItem>>(emptyList())
    private val commentsLoading = MutableStateFlow(false)
    private val commentsSortNewest = MutableStateFlow(false)

    private val showDiagnostics = MutableStateFlow(false)
    private val authPlatform = MutableStateFlow<VideoPlatform?>(null)
    private val showTvQr = MutableStateFlow<VideoPlatform?>(null)
    private val pendingPairRequest = MutableStateFlow<QrPairRequest?>(null)
    private val pairStatusMessage = MutableStateFlow<String?>(null)
    private val fallbackWeb = MutableStateFlow<Pair<String, String>?>(null)
    private val inPipMode = MutableStateFlow(false)
    private val phoneFullscreen = MutableStateFlow(false)
    private val tvOverlayWake = MutableStateFlow(0)
    private var lastBackPressMs: Long = 0L

    private val activeSegmentsFlow = MutableStateFlow<List<SponsorSegment>>(emptyList())
    private val skippedSegmentIds = HashSet<String>()
    private val skippedToastLabel = MutableStateFlow<String?>(null)
    private var lastSkippedSegment: SponsorSegment? = null
    private var lastHandledEndedId: String? = null

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PIP_TOGGLE_PLAY -> {
                    PlayerHub.togglePlayPause()
                    updatePipParams()
                }
                ACTION_PIP_AUDIO_ONLY -> {
                    PlayerHub.setAudioOnly(true)
                    if (!PlayerHub.isPlaying.value) PlayerHub.play()
                    moveTaskToBack(true)
                }
                ACTION_PIP_SEEK_FWD -> PlayerHub.seekBy(10_000L)
            }
        }
    }

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional */ }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WebViewCookieJar.init(this)
        settingsStore = SettingsStore(this)
        libraryDb = LocalLibraryDb(this)

        // Register automatic URL re-extraction callback for 403/410 or expired URLs
        PlayerHub.onReextractNeeded = { item, resumePosMs, failedClient ->
            reextractAndResume(item, resumePosMs, failedClient)
        }

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val pipFilter = IntentFilter().apply {
            addAction(ACTION_PIP_TOGGLE_PLAY)
            addAction(ACTION_PIP_AUDIO_ONLY)
            addAction(ACTION_PIP_SEEK_FWD)
        }
        ContextCompat.registerReceiver(this, pipReceiver, pipFilter, ContextCompat.RECEIVER_NOT_EXPORTED)

        val detectedTv = isTelevisionDevice()

        // Progress sync + SponsorBlock auto-skip (with toast & undo) + Autoplay next + resume save
        lifecycleScope.launch {
            var tick = 0
            while (true) {
                delay(500L)
                PlayerHub.syncProgress()
                val video = PlayerHub.activeVideo.value
                val playing = PlayerHub.isPlaying.value
                val posMs = PlayerHub.positionMs.value

                if (video != null && playing) {
                    if (video.platform == VideoPlatform.YOUTUBE &&
                        settingsStore.settings.value.sponsorBlockEnabled
                    ) {
                        val posSec = posMs / 1000.0
                        val match = activeSegmentsFlow.value.firstOrNull { seg ->
                            seg.uuid !in skippedSegmentIds && posSec >= seg.startSec && posSec < seg.endSec - 0.5
                        }
                        if (match != null) {
                            skippedSegmentIds += match.uuid
                            lastSkippedSegment = match
                            skippedToastLabel.value = sponsorSkipLabel(match.category)
                            PlayerHub.seekTo((match.endSec * 1000.0).toLong())
                            val curUuid = match.uuid
                            lifecycleScope.launch {
                                delay(4500L)
                                if (lastSkippedSegment?.uuid == curUuid) skippedToastLabel.value = null
                            }
                        }
                    }
                    tick++
                    if (tick % 10 == 0) {
                        libraryDb.updateHistoryPosition(video.platform, video.id, posMs)
                    }
                }

                // Autoplay next video when playback finishes
                if (PlayerHub.hasEnded.value &&
                    video != null &&
                    lastHandledEndedId != video.id &&
                    settingsStore.settings.value.autoplayNext &&
                    PlayerHub.sleepTimerOption.value != SleepTimerOption.END_OF_VIDEO
                ) {
                    lastHandledEndedId = video.id
                    val next = videoDetails.value?.related?.firstOrNull()
                    if (next != null) {
                        openVideo(next)
                    }
                }
            }
        }

        handleDeepLink(intent)

        setContent {
            val settings by settingsStore.settings.collectAsStateWithLifecycle()
            val libRev by libraryDb.revision.collectAsStateWithLifecycle()
            val profile by profileState.collectAsStateWithLifecycle()
            val homeState by homeFeed.collectAsStateWithLifecycle()
            val isHomeLoading by homeLoading.collectAsStateWithLifecycle()
            val isHomeRefreshing by homeRefreshing.collectAsStateWithLifecycle()
            val isHomeMore by homeLoadingMore.collectAsStateWithLifecycle()
            val homeCont by homeContinuation.collectAsStateWithLifecycle()
            val cats by homeCategories.collectAsStateWithLifecycle()
            val selCatId by activeCategoryId.collectAsStateWithLifecycle()

            val subsState by subsFeed.collectAsStateWithLifecycle()
            val isSubsLoading by subsLoading.collectAsStateWithLifecycle()
            val isSubsRefreshing by subsRefreshing.collectAsStateWithLifecycle()
            val cloudHistory by remoteHistory.collectAsStateWithLifecycle()
            val syncing by isSyncing.collectAsStateWithLifecycle()
            val syncText by syncStatusText.collectAsStateWithLifecycle()

            val searchState by searchResults.collectAsStateWithLifecycle()
            val isSearchLoading by searchLoading.collectAsStateWithLifecycle()
            val isSearchMore by searchLoadingMore.collectAsStateWithLifecycle()
            val searchCont by searchContinuation.collectAsStateWithLifecycle()
            val suggestions by searchSuggestions.collectAsStateWithLifecycle()
            val filters by searchFilters.collectAsStateWithLifecycle()

            val chState by channelDetails.collectAsStateWithLifecycle()
            val isChLoading by channelLoading.collectAsStateWithLifecycle()
            val chRef by activeChannelRef.collectAsStateWithLifecycle()
            val openPlaylist by activePlaylist.collectAsStateWithLifecycle()
            val playlistPickVideo by playlistTargetVideo.collectAsStateWithLifecycle()

            val activeDetails by videoDetails.collectAsStateWithLifecycle()
            val isVideoLoading by videoLoading.collectAsStateWithLifecycle()
            val detailsErr by videoError.collectAsStateWithLifecycle()
            val expanded by playerExpanded.collectAsStateWithLifecycle()
            val activeVideo by PlayerHub.activeVideo.collectAsStateWithLifecycle()
            val isPlaying by PlayerHub.isPlaying.collectAsStateWithLifecycle()
            val isBuffering by PlayerHub.isBuffering.collectAsStateWithLifecycle()
            val isRetrying by PlayerHub.isRetryingSource.collectAsStateWithLifecycle()
            val statusTxt by PlayerHub.loadingStatusText.collectAsStateWithLifecycle()
            val positionMs by PlayerHub.positionMs.collectAsStateWithLifecycle()
            val bufferedMs by PlayerHub.bufferedPositionMs.collectAsStateWithLifecycle()
            val durationMs by PlayerHub.durationMs.collectAsStateWithLifecycle()
            val isLive by PlayerHub.isLiveStream.collectAsStateWithLifecycle()
            val isVertical by PlayerHub.isVerticalVideo.collectAsStateWithLifecycle()
            val playerErr by PlayerHub.errorMessage.collectAsStateWithLifecycle()
            val loginReq by PlayerHub.loginRequired.collectAsStateWithLifecycle()
            val selectedQuality by PlayerHub.currentQuality.collectAsStateWithLifecycle()
            val activeSub by PlayerHub.activeSubtitle.collectAsStateWithLifecycle()
            val segments by activeSegmentsFlow.collectAsStateWithLifecycle()
            val skipToast by skippedToastLabel.collectAsStateWithLifecycle()
            val sleepOpt by PlayerHub.sleepTimerOption.collectAsStateWithLifecycle()
            val audioOnly by PlayerHub.isAudioOnly.collectAsStateWithLifecycle()
            val isFullscreen by phoneFullscreen.collectAsStateWithLifecycle()

            val commentsOpen by showComments.collectAsStateWithLifecycle()
            val comments by commentsList.collectAsStateWithLifecycle()
            val isCommentsLoading by commentsLoading.collectAsStateWithLifecycle()
            val sortNewest by commentsSortNewest.collectAsStateWithLifecycle()

            val diagOpen by showDiagnostics.collectAsStateWithLifecycle()
            val pip by inPipMode.collectAsStateWithLifecycle()
            val authTarget by authPlatform.collectAsStateWithLifecycle()
            val tvQrTarget by showTvQr.collectAsStateWithLifecycle()
            val pairReq by pendingPairRequest.collectAsStateWithLifecycle()
            val pairMsg by pairStatusMessage.collectAsStateWithLifecycle()
            val fallback by fallbackWeb.collectAsStateWithLifecycle()
            val wakeToken by tvOverlayWake.collectAsStateWithLifecycle()

            var phoneTab by remember { mutableStateOf(AppTab.HOME) }
            var tvSection by remember { mutableStateOf(TvSection.HOME) }
            var searchQuery by remember { mutableStateOf("") }
            var showPhoneSettings by remember { mutableStateOf(false) }

            val hiddenIds = remember(libRev, settings.platform) { libraryDb.getHiddenVideoIds(settings.platform) }
            val resumeMap = remember(libRev, settings.platform) { libraryDb.getResumePositionsMap(settings.platform) }
            val localHistoryItems = remember(libRev, settings.platform) { libraryDb.getHistory(settings.platform) }
            val historyItems = remember(localHistoryItems, cloudHistory) {
                val merged = LinkedHashMap<String, VideoItem>()
                localHistoryItems.forEach { merged["${it.platform.storageValue}:${it.id}"] = it }
                cloudHistory.forEach { remote ->
                    val k = "${remote.platform.storageValue}:${remote.id}"
                    if (k !in merged) merged[k] = remote
                }
                merged.values.toList()
            }
            val watchLaterItems = remember(libRev, settings.platform) { libraryDb.getWatchLater(settings.platform) }
            val playlists = remember(libRev, settings.platform) { libraryDb.getPlaylists(settings.platform) }
            val subChannels = remember(libRev, settings.platform) { libraryDb.getSubscriptions(settings.platform) }
            val searchHistory = remember(libRev, settings.platform) { libraryDb.getSearchHistory(settings.platform) }
            val watchLaterIds = remember(watchLaterItems) {
                watchLaterItems.map { "${it.platform.storageValue}:${it.id}" }.toSet()
            }

            fun filterFeed(res: ApiResult<List<VideoItem>>?): ApiResult<List<VideoItem>>? {
                if (res !is ApiResult.Success) return res
                val filtered = res.data.filter { item ->
                    item.id !in hiddenIds && (!settings.hideShorts || !item.isShort)
                }
                return ApiResult.Success(filtered)
            }

            val filteredHome = remember(homeState, hiddenIds, settings.hideShorts) { filterFeed(homeState) }
            val filteredSubs = remember(subsState, hiddenIds, settings.hideShorts) { filterFeed(subsState) }
            val filteredSearch = remember(searchState, hiddenIds, settings.hideShorts) { filterFeed(searchState) }

            LaunchedEffect(settings.uiMode, settings.platform) {
                when (settings.uiMode) {
                    UiMode.TV -> {
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        setSystemBarsHidden(true)
                    }
                    else -> {
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        setSystemBarsHidden(false)
                    }
                }
                if (settings.uiMode != UiMode.UNSET) {
                    val defaults = if (settings.platform == VideoPlatform.YOUTUBE) {
                        YouTubeInnerTubeClient.DEFAULT_CATEGORIES
                    } else {
                        RuTubeApiClient.DEFAULT_CATEGORIES
                    }
                    homeCategories.value = defaults
                    activeCategoryId.value = defaults.first().id
                    searchResults.value = null
                    searchSuggestions.value = emptyList()
                    searchQuery = ""
                    activeChannelRef.value = null
                    activePlaylist.value = null
                    syncAccountAndFeeds(settings.platform)
                }
            }

            LaunchedEffect(settings.uiMode, settings.backgroundPlayEnabled, isPlaying, expanded, audioOnly) {
                updatePipParams()
            }

            // Respect video aspect ratio in fullscreen (portrait for Shorts / vertical RuTube clips!)
            LaunchedEffect(isFullscreen, settings.uiMode, isVertical) {
                if (settings.uiMode == UiMode.PHONE) {
                    if (isFullscreen) {
                        requestedOrientation = if (isVertical) {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        } else {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        }
                        setSystemBarsHidden(true)
                    } else {
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        setSystemBarsHidden(false)
                    }
                }
            }

            BackHandler(enabled = true) {
                when {
                    diagOpen -> showDiagnostics.value = false
                    commentsOpen -> showComments.value = false
                    playlistPickVideo != null -> playlistTargetVideo.value = null
                    fallback != null -> fallbackWeb.value = null
                    tvQrTarget != null -> showTvQr.value = null
                    authTarget != null -> authPlatform.value = null
                    isFullscreen -> phoneFullscreen.value = false
                    expanded -> {
                        if (settings.uiMode == UiMode.TV) {
                            playerExpanded.value = false
                            PlayerHub.pause()
                        } else {
                            playerExpanded.value = false
                        }
                    }
                    openPlaylist != null -> activePlaylist.value = null
                    chRef != null -> activeChannelRef.value = null
                    showPhoneSettings -> showPhoneSettings = false
                    settings.uiMode == UiMode.PHONE && phoneTab != AppTab.HOME -> phoneTab = AppTab.HOME
                    settings.uiMode == UiMode.TV && tvSection != TvSection.HOME -> tvSection = TvSection.HOME
                    else -> {
                        val now = System.currentTimeMillis()
                        if (now - lastBackPressMs < 2000L) finish()
                        else {
                            lastBackPressMs = now
                            Toast.makeText(this@MainActivity, "Нажмите «Назад» ещё раз для выхода", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }

            ForkTubeTheme(platform = settings.platform) {
                when {
                    tvQrTarget != null -> {
                        TvQrLoginDialog(
                            platform = tvQrTarget!!,
                            onPaired = {
                                val target = tvQrTarget!!
                                showTvQr.value = null
                                syncAccountAndFeeds(target)
                            },
                            onOpenWebLogin = {
                                val target = tvQrTarget!!
                                showTvQr.value = null
                                authPlatform.value = target
                            },
                            onDismiss = { showTvQr.value = null }
                        )
                    }

                    authTarget != null -> {
                        AuthDialog(
                            platform = authTarget!!,
                            onAuthenticated = {
                                val target = authTarget!!
                                authPlatform.value = null
                                syncAccountAndFeeds(target)
                            },
                            onDismiss = { authPlatform.value = null }
                        )
                    }

                    fallback != null -> {
                        FallbackWebPlayerDialog(
                            title = fallback!!.first,
                            url = fallback!!.second,
                            onDismiss = { fallbackWeb.value = null }
                        )
                    }

                    settings.uiMode == UiMode.UNSET -> {
                        ModeSelectorScreen(
                            detectedTv = detectedTv,
                            initialPlatform = settings.platform,
                            onConfirm = { mode, platform ->
                                settingsStore.update { it.copy(uiMode = mode, platform = platform) }
                            }
                        )
                    }

                    settings.uiMode == UiMode.PHONE -> {
                        Box(modifier = Modifier.fillMaxSize().background(ForkTubeColors.Background)) {
                            if (expanded) {
                                val curItem = activeDetails?.item ?: activeVideo
                                PhoneGestureVideoPlayerScreen(
                                    settings = settings,
                                    details = activeDetails,
                                    isLoadingDetails = isVideoLoading,
                                    detailsError = detailsErr,
                                    isPlaying = isPlaying,
                                    isBuffering = isBuffering,
                                    isRetryingSource = isRetrying,
                                    loadingStatusText = statusTxt,
                                    positionMs = positionMs,
                                    bufferedPositionMs = bufferedMs,
                                    durationMs = durationMs,
                                    isLiveStream = isLive,
                                    isVerticalVideo = isVertical,
                                    playerError = playerErr,
                                    loginRequired = loginReq || activeDetails?.loginRequired == true,
                                    selectedQuality = selectedQuality,
                                    activeSubtitle = activeSub,
                                    sponsorSegments = segments,
                                    skippedToastLabel = skipToast,
                                    sleepTimerOption = sleepOpt,
                                    isAudioOnly = audioOnly,
                                    isFullscreen = isFullscreen,
                                    isSubscribed = curItem != null && libraryDb.isSubscribed(curItem.platform, curItem.channelId),
                                    inWatchLater = curItem != null && libraryDb.isInWatchLater(curItem.platform, curItem.id),
                                    inPipMode = pip,
                                    watchLaterIds = watchLaterIds,
                                    resumePositions = resumeMap,
                                    onMinimize = {
                                        phoneFullscreen.value = false
                                        playerExpanded.value = false
                                    },
                                    onRetry = { curItem?.let { openVideo(it) } },
                                    onSwitchSource = {
                                        if (!PlayerHub.switchToNextFallbackSource(this@MainActivity)) {
                                            curItem?.let {
                                                reextractAndResume(it, PlayerHub.positionMs.value, selectedQuality?.sourceClient.orEmpty())
                                            }
                                        }
                                    },
                                    onSelectQuality = { q -> selectQuality(q) },
                                    onSelectSubtitle = { st -> PlayerHub.selectSubtitle(this@MainActivity, st) },
                                    onSetSpeed = { spd ->
                                        settingsStore.update { it.copy(playbackSpeed = spd) }
                                        PlayerHub.setSpeed(spd)
                                    },
                                    onUpdateSettings = { settingsStore.update(it) },
                                    onToggleAudioOnly = { PlayerHub.setAudioOnly(!audioOnly) },
                                    onToggleFullscreen = { phoneFullscreen.value = !phoneFullscreen.value },
                                    onToggleSubscribe = { ref -> libraryDb.toggleSubscription(ref) },
                                    onToggleWatchLater = { item -> libraryDb.toggleWatchLater(item) },
                                    onAddToPlaylist = { item -> playlistTargetVideo.value = item },
                                    onOpenChannel = { ref ->
                                        phoneFullscreen.value = false
                                        playerExpanded.value = false
                                        openChannel(ref)
                                    },
                                    onOpenRelated = { rel -> openVideo(rel) },
                                    onOpenComments = { curItem?.let { loadComments(it, sortNewest) } },
                                    onUndoSponsorSkip = { undoSponsorSkip() },
                                    onEnterPip = { enterPip() },
                                    onOpenSignIn = {
                                        phoneFullscreen.value = false
                                        authPlatform.value = curItem?.platform ?: settings.platform
                                    },
                                    onOpenDiagnostics = { showDiagnostics.value = true },
                                    onOpenFallbackWeb = { title, url ->
                                        phoneFullscreen.value = false
                                        PlayerHub.pause()
                                        fallbackWeb.value = title to url
                                    }
                                )
                            } else if (openPlaylist != null) {
                                val plItems = remember(libRev, openPlaylist) {
                                    libraryDb.getPlaylistVideos(openPlaylist!!.id)
                                }
                                Column(modifier = Modifier.fillMaxSize().background(ForkTubeColors.Background).statusBarsPadding()) {
                                    TopAppBar(
                                        title = { Text(openPlaylist!!.name) },
                                        navigationIcon = {
                                            TextButton(onClick = { activePlaylist.value = null }) { Text("Назад") }
                                        },
                                        colors = TopAppBarDefaults.topAppBarColors(containerColor = ForkTubeColors.Surface)
                                    )
                                    PhoneFeedList(
                                        state = ApiResult.Success(plItems),
                                        isLoading = false,
                                        watchLaterIds = watchLaterIds,
                                        resumePositions = resumeMap,
                                        emptyTitle = "Плейлист пуст",
                                        emptySubtitle = "Добавьте видео через меню «⋮» → «В плейлист»",
                                        onRetry = {},
                                        onVideoClick = { openVideo(it) },
                                        onChannelClick = { openChannel(it) },
                                        onToggleWatchLater = { libraryDb.toggleWatchLater(it) },
                                        onAddToPlaylist = { playlistTargetVideo.value = it },
                                        onHideVideo = { libraryDb.removeVideoFromPlaylist(openPlaylist!!.id, it.platform, it.id) }
                                    )
                                }
                            } else if (chRef != null) {
                                PhoneChannelScreen(
                                    details = chState,
                                    isLoading = isChLoading,
                                    isSubscribed = libraryDb.isSubscribed(chRef!!.platform, chRef!!.id),
                                    watchLaterIds = watchLaterIds,
                                    resumePositions = resumeMap,
                                    onBack = { activeChannelRef.value = null },
                                    onRetry = { openChannel(chRef!!) },
                                    onToggleSubscribe = { ref -> libraryDb.toggleSubscription(ref) },
                                    onVideoClick = { item -> openVideo(item) },
                                    onToggleWatchLater = { item -> libraryDb.toggleWatchLater(item) },
                                    onAddToPlaylist = { item -> playlistTargetVideo.value = item }
                                )
                            } else {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    PhoneTopHeader(
                                        platform = settings.platform,
                                        profile = profile,
                                        onSwitchPlatform = { switchPlatform(it) },
                                        onOpenSettings = { showPhoneSettings = true },
                                        onSignInClick = { authPlatform.value = settings.platform }
                                    )

                                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                        when (phoneTab) {
                                            AppTab.HOME -> PhoneFeedList(
                                                state = filteredHome,
                                                isLoading = isHomeLoading,
                                                isRefreshing = isHomeRefreshing,
                                                isLoadingMore = isHomeMore,
                                                hasMore = !homeCont.isNullOrBlank(),
                                                watchLaterIds = watchLaterIds,
                                                resumePositions = resumeMap,
                                                emptyTitle = "Лента пуста",
                                                emptySubtitle = "Потяните вниз для обновления или выберите другую категорию",
                                                emptyActionLabel = "Обновить",
                                                onEmptyAction = { loadHome(settings.platform, cats.firstOrNull { it.id == selCatId }) },
                                                onRefresh = { loadHome(settings.platform, cats.firstOrNull { it.id == selCatId }, refresh = true) },
                                                onLoadMore = { loadMoreHome(settings.platform) },
                                                onRetry = { loadHome(settings.platform, cats.firstOrNull { it.id == selCatId }) },
                                                onVideoClick = { openVideo(it) },
                                                onChannelClick = { openChannel(it) },
                                                onToggleWatchLater = { libraryDb.toggleWatchLater(it) },
                                                onAddToPlaylist = { playlistTargetVideo.value = it },
                                                onHideVideo = { libraryDb.hideVideo(it.platform, it.id) },
                                                headerContent = {
                                                    CategoryChipsRow(cats, selCatId) { cat ->
                                                        activeCategoryId.value = cat.id
                                                        loadHome(settings.platform, cat)
                                                    }
                                                }
                                            )

                                            AppTab.SEARCH -> PhoneSearchTab(
                                                platform = settings.platform,
                                                query = searchQuery,
                                                suggestions = suggestions,
                                                filters = filters,
                                                history = searchHistory,
                                                results = filteredSearch,
                                                isLoading = isSearchLoading,
                                                isLoadingMore = isSearchMore,
                                                hasMore = !searchCont.isNullOrBlank(),
                                                watchLaterIds = watchLaterIds,
                                                resumePositions = resumeMap,
                                                onQueryChange = { q ->
                                                    searchQuery = q
                                                    if (q.isBlank()) {
                                                        searchResults.value = null
                                                        searchSuggestions.value = emptyList()
                                                    } else {
                                                        searchResults.value = null
                                                        fetchSuggestionsDebounced(settings.platform, q)
                                                    }
                                                },
                                                onFiltersChange = { next ->
                                                    searchFilters.value = next
                                                    if (searchQuery.isNotBlank() && searchResults.value != null) {
                                                        runSearch(settings.platform, searchQuery, next)
                                                    }
                                                },
                                                onSubmit = { q -> runSearch(settings.platform, q, filters) },
                                                onLoadMore = { loadMoreSearch(settings.platform, searchQuery, filters) },
                                                onRemoveHistoryItem = { libraryDb.removeSearchHistoryItem(settings.platform, it) },
                                                onClearHistory = { libraryDb.clearSearchHistory(settings.platform) },
                                                onVideoClick = { openVideo(it) },
                                                onChannelClick = { openChannel(it) },
                                                onToggleWatchLater = { libraryDb.toggleWatchLater(it) },
                                                onAddToPlaylist = { playlistTargetVideo.value = it },
                                                onHideVideo = { libraryDb.hideVideo(it.platform, it.id) }
                                            )

                                            AppTab.SUBSCRIPTIONS -> PhoneFeedList(
                                                state = filteredSubs,
                                                isLoading = isSubsLoading,
                                                isRefreshing = isSubsRefreshing,
                                                watchLaterIds = watchLaterIds,
                                                resumePositions = resumeMap,
                                                emptyTitle = if (profile.signedIn) "Нет свежих видео" else "Войдите в ${settings.platform.displayName}",
                                                emptySubtitle = if (profile.signedIn) "Подпишитесь на каналы или потяните для обновления" else "Авторизуйтесь для синхронизации подписок",
                                                emptyActionLabel = if (profile.signedIn) "Обновить" else "Войти",
                                                onEmptyAction = {
                                                    if (profile.signedIn) loadSubscriptions(settings.platform, refresh = true)
                                                    else authPlatform.value = settings.platform
                                                },
                                                onRefresh = { loadSubscriptions(settings.platform, refresh = true) },
                                                onRetry = { loadSubscriptions(settings.platform) },
                                                onVideoClick = { openVideo(it) },
                                                onChannelClick = { openChannel(it) },
                                                onToggleWatchLater = { libraryDb.toggleWatchLater(it) },
                                                onAddToPlaylist = { playlistTargetVideo.value = it },
                                                onHideVideo = { libraryDb.hideVideo(it.platform, it.id) }
                                            )

                                            AppTab.LIBRARY -> PhoneLibraryTab(
                                                history = historyItems,
                                                watchLater = watchLaterItems,
                                                playlists = playlists,
                                                channels = subChannels,
                                                watchLaterIds = watchLaterIds,
                                                resumePositions = resumeMap,
                                                isSyncing = syncing,
                                                syncStatusText = syncText,
                                                onClearHistory = { libraryDb.clearHistory(settings.platform) },
                                                onCreatePlaylist = { name -> libraryDb.createPlaylist(settings.platform, name) },
                                                onDeletePlaylist = { id -> libraryDb.deletePlaylist(id) },
                                                onOpenPlaylist = { pl -> activePlaylist.value = pl },
                                                onExportLibrary = {
                                                    val json = libraryDb.exportLibraryJson()
                                                    copyToClipboard(this@MainActivity, "ForkTube Backup", json, "Экспорт JSON скопирован в буфер")
                                                },
                                                onImportLibrary = { raw ->
                                                    val count = libraryDb.importLibraryJson(raw)
                                                    Toast.makeText(this@MainActivity, "Импортировано записей: $count", Toast.LENGTH_SHORT).show()
                                                },
                                                onVideoClick = { openVideo(it) },
                                                onChannelClick = { openChannel(it) },
                                                onToggleWatchLater = { libraryDb.toggleWatchLater(it) },
                                                onAddToPlaylist = { playlistTargetVideo.value = it },
                                                onHideVideo = { libraryDb.hideVideo(it.platform, it.id) }
                                            )
                                        }
                                    }

                                    if (activeVideo != null) {
                                        MiniPlayerBar(
                                            video = activeVideo!!,
                                            isPlaying = isPlaying,
                                            onExpand = { playerExpanded.value = true },
                                            onTogglePlay = { PlayerHub.togglePlayPause() },
                                            onClose = { PlayerHub.stopAndClear() }
                                        )
                                    }

                                    PhoneBottomNavBar(
                                        activeTab = phoneTab,
                                        onSelect = { tab ->
                                            phoneTab = tab
                                            if (tab == AppTab.SUBSCRIPTIONS) loadSubscriptions(settings.platform)
                                            if (tab == AppTab.LIBRARY) loadAccountHistory(settings.platform)
                                        },
                                        onOpenSettings = { showPhoneSettings = true }
                                    )
                                }
                            }

                            if (showPhoneSettings) {
                                PhoneNativeSettingsSheet(
                                    settings = settings,
                                    profile = profile,
                                    onToggle = { settingsStore.update(it) },
                                    onSwitchPlatform = {
                                        showPhoneSettings = false
                                        switchPlatform(it)
                                    },
                                    onSwitchUiMode = { target ->
                                        showPhoneSettings = false
                                        settingsStore.update { it.copy(uiMode = target) }
                                    },
                                    onOpenDiagnostics = { showDiagnostics.value = true },
                                    onSignIn = {
                                        showPhoneSettings = false
                                        authPlatform.value = settings.platform
                                    },
                                    onSignOut = {
                                        showPhoneSettings = false
                                        signOutCurrent(settings.platform)
                                    },
                                    onDismiss = { showPhoneSettings = false }
                                )
                            }
                        }
                    }

                    settings.uiMode == UiMode.TV -> {
                        Box(modifier = Modifier.fillMaxSize().background(ForkTubeColors.Background)) {
                            if (expanded) {
                                val curItem = activeDetails?.item ?: activeVideo
                                TvVideoPlayerScreen(
                                    settings = settings,
                                    details = activeDetails,
                                    isLoadingDetails = isVideoLoading,
                                    detailsError = detailsErr,
                                    isPlaying = isPlaying,
                                    isBuffering = isBuffering,
                                    isRetryingSource = isRetrying,
                                    loadingStatusText = statusTxt,
                                    positionMs = positionMs,
                                    bufferedPositionMs = bufferedMs,
                                    durationMs = durationMs,
                                    isLiveStream = isLive,
                                    playerError = playerErr,
                                    loginRequired = loginReq || activeDetails?.loginRequired == true,
                                    selectedQuality = selectedQuality,
                                    activeSubtitle = activeSub,
                                    sponsorSegments = segments,
                                    skippedToastLabel = skipToast,
                                    isSubscribed = curItem != null && libraryDb.isSubscribed(curItem.platform, curItem.channelId),
                                    inWatchLater = curItem != null && libraryDb.isInWatchLater(curItem.platform, curItem.id),
                                    overlayWakeToken = wakeToken,
                                    onClose = {
                                        playerExpanded.value = false
                                        PlayerHub.pause()
                                    },
                                    onRetry = { curItem?.let { openVideo(it) } },
                                    onSwitchSource = {
                                        if (!PlayerHub.switchToNextFallbackSource(this@MainActivity)) {
                                            curItem?.let {
                                                reextractAndResume(it, PlayerHub.positionMs.value, selectedQuality?.sourceClient.orEmpty())
                                            }
                                        }
                                    },
                                    onSelectQuality = { q -> selectQuality(q) },
                                    onSelectSubtitle = { st -> PlayerHub.selectSubtitle(this@MainActivity, st) },
                                    onSetSpeed = { spd ->
                                        settingsStore.update { it.copy(playbackSpeed = spd) }
                                        PlayerHub.setSpeed(spd)
                                    },
                                    onToggleSubscribe = { ref -> libraryDb.toggleSubscription(ref) },
                                    onToggleWatchLater = { item -> libraryDb.toggleWatchLater(item) },
                                    onOpenRelated = { rel -> openVideo(rel) },
                                    onUndoSponsorSkip = { undoSponsorSkip() },
                                    onOpenSignIn = {
                                        playerExpanded.value = false
                                        authPlatform.value = curItem?.platform ?: settings.platform
                                    },
                                    onOpenDiagnostics = { showDiagnostics.value = true },
                                    onOpenFallbackWeb = { title, url ->
                                        PlayerHub.pause()
                                        fallbackWeb.value = title to url
                                    }
                                )
                            } else {
                                Row(modifier = Modifier.fillMaxSize()) {
                                    TvNavigationRail(
                                        activeSection = tvSection,
                                        platform = settings.platform,
                                        profile = profile,
                                        onSelect = { sec ->
                                            tvSection = sec
                                            activeChannelRef.value = null
                                            if (sec == TvSection.SUBSCRIPTIONS) loadSubscriptions(settings.platform)
                                            if (sec == TvSection.LIBRARY) loadAccountHistory(settings.platform)
                                        },
                                        onSwitchPlatform = { switchPlatform(it) }
                                    )

                                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                        if (chRef != null) {
                                            val ch = (chState as? ApiResult.Success)?.data
                                            TvVideoGrid(
                                                title = ch?.name ?: chRef!!.name,
                                                state = ch?.let { ApiResult.Success(it.videos) },
                                                isLoading = isChLoading,
                                                resumePositions = resumeMap,
                                                emptyTitle = "Нет видео",
                                                emptySubtitle = "Канал пока пуст",
                                                onRetry = { openChannel(chRef!!) },
                                                onVideoClick = { openVideo(it) }
                                            )
                                        } else {
                                            when (tvSection) {
                                                TvSection.HOME -> TvVideoGrid(
                                                    title = "Главная · ${settings.platform.displayName}",
                                                    state = filteredHome,
                                                    isLoading = isHomeLoading,
                                                    resumePositions = resumeMap,
                                                    categories = cats,
                                                    selectedCategoryId = selCatId,
                                                    onSelectCategory = { cat ->
                                                        activeCategoryId.value = cat.id
                                                        loadHome(settings.platform, cat)
                                                    },
                                                    emptyTitle = "Лента пуста",
                                                    emptySubtitle = "Нажмите «Обновить» или войдите в аккаунт",
                                                    onRetry = { loadHome(settings.platform, cats.firstOrNull { it.id == selCatId }) },
                                                    onVideoClick = { openVideo(it) }
                                                )
                                                TvSection.SEARCH -> TvSearchScreen(
                                                    platform = settings.platform,
                                                    query = searchQuery,
                                                    history = searchHistory,
                                                    results = filteredSearch,
                                                    isLoading = isSearchLoading,
                                                    resumePositions = resumeMap,
                                                    onQueryChange = { searchQuery = it },
                                                    onSubmit = { q -> runSearch(settings.platform, q, filters) },
                                                    onVideoClick = { openVideo(it) }
                                                )
                                                TvSection.SUBSCRIPTIONS -> TvVideoGrid(
                                                    title = "Подписки · ${settings.platform.displayName}",
                                                    state = filteredSubs,
                                                    isLoading = isSubsLoading,
                                                    resumePositions = resumeMap,
                                                    emptyTitle = if (profile.signedIn) "Нет новых видео" else "Войдите в настройках",
                                                    emptySubtitle = "Или подпишитесь на каналы внутри видео",
                                                    onRetry = { loadSubscriptions(settings.platform) },
                                                    onVideoClick = { openVideo(it) }
                                                )
                                                TvSection.LIBRARY -> TvLibraryScreen(
                                                    history = historyItems,
                                                    watchLater = watchLaterItems,
                                                    channels = subChannels,
                                                    resumePositions = resumeMap,
                                                    onVideoClick = { openVideo(it) },
                                                    onChannelClick = { openChannel(it) },
                                                    onClearHistory = { libraryDb.clearHistory(settings.platform) }
                                                )
                                                TvSection.SETTINGS -> TvSettingsScreen(
                                                    settings = settings,
                                                    profile = profile,
                                                    onToggle = { settingsStore.update(it) },
                                                    onSwitchPlatform = { switchPlatform(it) },
                                                    onSwitchUiMode = { target -> settingsStore.update { it.copy(uiMode = target) } },
                                                    onOpenDiagnostics = { showDiagnostics.value = true },
                                                    onSignIn = { authPlatform.value = settings.platform },
                                                    onOpenQrLogin = { showTvQr.value = settings.platform },
                                                    onSignOut = { signOutCurrent(settings.platform) },
                                                    onExit = { finish() }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Shared modals
                if (commentsOpen) {
                    val curItem = activeDetails?.item ?: activeVideo
                    CommentsBottomSheet(
                        comments = comments,
                        isLoading = isCommentsLoading,
                        sortNewest = sortNewest,
                        supportsSort = curItem?.platform == VideoPlatform.YOUTUBE,
                        onToggleSort = { newest ->
                            commentsSortNewest.value = newest
                            curItem?.let { loadComments(it, newest) }
                        },
                        onDismiss = { showComments.value = false }
                    )
                }

                if (diagOpen) {
                    PlaybackDiagnosticsDialog(onDismiss = { showDiagnostics.value = false })
                }

                if (playlistPickVideo != null) {
                    AlertDialog(
                        onDismissRequest = { playlistTargetVideo.value = null },
                        containerColor = ForkTubeColors.Surface,
                        title = { Text("Добавить в плейлист") },
                        text = {
                            Column {
                                if (playlists.isEmpty()) {
                                    Text("Сначала создайте плейлист в разделе «Библиотека».")
                                } else {
                                    playlists.forEach { pl ->
                                        Text(
                                            text = "${pl.name} (${pl.videoCount})",
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    libraryDb.addVideoToPlaylist(pl.id, playlistPickVideo!!)
                                                    playlistTargetVideo.value = null
                                                    Toast.makeText(this@MainActivity, "Добавлено в «${pl.name}»", Toast.LENGTH_SHORT).show()
                                                }
                                                .padding(vertical = 12.dp)
                                        )
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { playlistTargetVideo.value = null }) { Text("Закрыть") }
                        }
                    )
                }

                if (pairReq != null) {
                    AlertDialog(
                        onDismissRequest = { pendingPairRequest.value = null },
                        containerColor = ForkTubeColors.Surface,
                        titleContentColor = ForkTubeColors.TextPrimary,
                        textContentColor = ForkTubeColors.TextSecondary,
                        title = { Text("Вход на телевизор") },
                        text = {
                            Text("Передать вашу сессию ${pairReq!!.platform.displayName} на ТВ (${pairReq!!.host}) по локальной Wi-Fi сети?")
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    val req = pairReq!!
                                    pendingPairRequest.value = null
                                    lifecycleScope.launch {
                                        val res = TvQrPairing.pushSessionToTv(req)
                                        pairStatusMessage.value = if (res.isSuccess) {
                                            "Вход успешно передан на ТВ"
                                        } else {
                                            res.exceptionOrNull()?.localizedMessage ?: "Не удалось подключиться к ТВ"
                                        }
                                    }
                                }
                            ) { Text("Передать") }
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingPairRequest.value = null }) { Text("Отмена") }
                        }
                    )
                }

                if (pairMsg != null) {
                    AlertDialog(
                        onDismissRequest = { pairStatusMessage.value = null },
                        containerColor = ForkTubeColors.Surface,
                        titleContentColor = ForkTubeColors.TextPrimary,
                        textContentColor = ForkTubeColors.TextSecondary,
                        title = { Text("QR-вход на ТВ") },
                        text = { Text(pairMsg!!) },
                        confirmButton = {
                            TextButton(onClick = { pairStatusMessage.value = null }) { Text("ОК") }
                        }
                    )
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (playerExpanded.value && settingsStore.settings.value.uiMode == UiMode.TV) {
                tvOverlayWake.value = tvOverlayWake.value + 1
            }
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    PlayerHub.togglePlayPause()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    PlayerHub.play()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    PlayerHub.pause()
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    PlayerHub.seekBy(-10_000L)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    PlayerHub.seekBy(10_000L)
                    return true
                }
                KeyEvent.KEYCODE_MENU -> {
                    if (settingsStore.settings.value.uiMode == UiMode.TV) {
                        tvOverlayWake.value = tvOverlayWake.value + 1
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun switchPlatform(target: VideoPlatform) {
        if (settingsStore.settings.value.platform == target) return
        settingsStore.update { it.copy(platform = target) }
    }

    private fun syncAccountAndFeeds(platform: VideoPlatform) {
        isSyncing.value = true
        syncStatusText.value = "Синхронизация…"
        loadProfile(platform)
        loadHome(platform, null)
        loadSubscriptions(platform)
        loadAccountHistory(platform)
    }

    private fun loadProfile(platform: VideoPlatform) {
        lifecycleScope.launch {
            val prof = when (platform) {
                VideoPlatform.YOUTUBE -> ytClient.fetchAccountProfile()
                VideoPlatform.RUTUBE -> rtClient.fetchAccountProfile()
            }
            profileState.value = prof
            syncStatusText.value = if (prof.signedIn) "Синхронизировано: ${prof.displayName.ifBlank { platform.displayName }}" else "Гостевой режим"
            isSyncing.value = false
        }
    }

    private fun loadHome(platform: VideoPlatform, category: FeedCategory?, refresh: Boolean = false) {
        if (refresh) homeRefreshing.value = true else homeLoading.value = true
        lifecycleScope.launch {
            val res = when (platform) {
                VideoPlatform.YOUTUBE -> ytClient.fetchHome(category = category)
                VideoPlatform.RUTUBE -> rtClient.fetchHome(page = 1, category = category)
            }
            when (res) {
                is ApiResult.Success -> {
                    homeFeed.value = ApiResult.Success(res.data.items)
                    homeContinuation.value = res.data.continuationToken
                    if (platform == VideoPlatform.YOUTUBE && res.data.dynamicCategories.isNotEmpty() && category == null) {
                        val merged = (YouTubeInnerTubeClient.DEFAULT_CATEGORIES + res.data.dynamicCategories)
                            .distinctBy { it.label.lowercase() }
                        homeCategories.value = merged
                    }
                }
                is ApiResult.Error -> homeFeed.value = res
            }
            homeLoading.value = false
            homeRefreshing.value = false
        }
    }

    private fun loadMoreHome(platform: VideoPlatform) {
        val token = homeContinuation.value ?: return
        if (homeLoadingMore.value) return
        homeLoadingMore.value = true
        lifecycleScope.launch {
            val selCat = homeCategories.value.firstOrNull { it.id == activeCategoryId.value }
            val res = when (platform) {
                VideoPlatform.YOUTUBE -> ytClient.fetchHome(category = selCat, continuation = token)
                VideoPlatform.RUTUBE -> rtClient.fetchHome(page = token.toIntOrNull() ?: 2, category = selCat)
            }
            if (res is ApiResult.Success) {
                val existing = (homeFeed.value as? ApiResult.Success)?.data.orEmpty()
                homeFeed.value = ApiResult.Success((existing + res.data.items).distinctBy { it.id })
                homeContinuation.value = res.data.continuationToken
            } else {
                homeContinuation.value = null
            }
            homeLoadingMore.value = false
        }
    }

    private fun loadSubscriptions(platform: VideoPlatform, refresh: Boolean = false) {
        if (refresh) subsRefreshing.value = true else subsLoading.value = true
        lifecycleScope.launch {
            val remote = when (platform) {
                VideoPlatform.YOUTUBE -> ytClient.fetchSubscriptions()
                VideoPlatform.RUTUBE -> rtClient.fetchSubscriptions()
            }
            val remoteList = (remote as? ApiResult.Success)?.data?.items.orEmpty()
            if (remoteList.isNotEmpty()) {
                subsFeed.value = ApiResult.Success(remoteList)
                subsContinuation.value = (remote as? ApiResult.Success)?.data?.continuationToken
            } else {
                val localChannels = libraryDb.getSubscriptions(platform).take(6)
                val merged = withContext(Dispatchers.IO) {
                    buildList {
                        for (ch in localChannels) {
                            val res = when (platform) {
                                VideoPlatform.YOUTUBE -> ytClient.fetchChannel(ch.id)
                                VideoPlatform.RUTUBE -> rtClient.fetchChannel(ch.id)
                            }
                            if (res is ApiResult.Success) addAll(res.data.videos.take(5))
                        }
                    }
                }
                subsFeed.value = if (merged.isNotEmpty()) ApiResult.Success(merged) else ApiResult.Success(emptyList())
            }
            subsLoading.value = false
            subsRefreshing.value = false
        }
    }

    private fun loadAccountHistory(platform: VideoPlatform) {
        lifecycleScope.launch {
            val res = when (platform) {
                VideoPlatform.YOUTUBE -> ytClient.fetchAccountHistory()
                VideoPlatform.RUTUBE -> rtClient.fetchAccountHistory()
            }
            remoteHistory.value = (res as? ApiResult.Success)?.data.orEmpty()
        }
    }

    private fun fetchSuggestionsDebounced(platform: VideoPlatform, query: String) {
        suggestJob?.cancel()
        suggestJob = lifecycleScope.launch {
            delay(250L)
            searchSuggestions.value = if (platform == VideoPlatform.YOUTUBE) {
                ytClient.fetchSearchSuggestions(query)
            } else {
                emptyList()
            }
        }
    }

    private fun runSearch(platform: VideoPlatform, query: String, filters: SearchFilters) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        suggestJob?.cancel()
        searchSuggestions.value = emptyList()
        libraryDb.recordSearch(platform, clean)
        searchLoading.value = true
        searchContinuation.value = null
        lifecycleScope.launch {
            val res = when (platform) {
                VideoPlatform.YOUTUBE -> ytClient.searchPaged(clean, filters)
                VideoPlatform.RUTUBE -> rtClient.searchPaged(clean, 1, filters)
            }
            when (res) {
                is ApiResult.Success -> {
                    searchResults.value = ApiResult.Success(res.data.items)
                    searchContinuation.value = res.data.continuationToken
                }
                is ApiResult.Error -> searchResults.value = res
            }
            searchLoading.value = false
        }
    }

    private fun loadMoreSearch(platform: VideoPlatform, query: String, filters: SearchFilters) {
        val token = searchContinuation.value ?: return
        if (searchLoadingMore.value) return
        searchLoadingMore.value = true
        lifecycleScope.launch {
            val res = when (platform) {
                VideoPlatform.YOUTUBE -> ytClient.searchPaged(query, filters, token)
                VideoPlatform.RUTUBE -> rtClient.searchPaged(query, token.toIntOrNull() ?: 2, filters)
            }
            if (res is ApiResult.Success) {
                val existing = (searchResults.value as? ApiResult.Success)?.data.orEmpty()
                searchResults.value = ApiResult.Success((existing + res.data.items).distinctBy { it.id })
                searchContinuation.value = res.data.continuationToken
            } else {
                searchContinuation.value = null
            }
            searchLoadingMore.value = false
        }
    }

    private fun openChannel(ref: ChannelRef) {
        activeChannelRef.value = ref
        channelLoading.value = true
        channelDetails.value = null
        lifecycleScope.launch {
            channelDetails.value = when (ref.platform) {
                VideoPlatform.YOUTUBE -> ytClient.fetchChannel(ref.id)
                VideoPlatform.RUTUBE -> rtClient.fetchChannel(ref.id)
            }
            channelLoading.value = false
        }
    }

    private fun loadComments(item: VideoItem, sortNewest: Boolean) {
        showComments.value = true
        commentsLoading.value = true
        commentsList.value = emptyList()
        lifecycleScope.launch {
            val res = when (item.platform) {
                VideoPlatform.YOUTUBE -> ytClient.fetchComments(
                    videoId = item.id,
                    continuationToken = if (!sortNewest) videoDetails.value?.commentsContinuation else null,
                    sortNewest = sortNewest
                )
                VideoPlatform.RUTUBE -> rtClient.fetchComments(item.id)
            }
            commentsList.value = (res as? ApiResult.Success)?.data?.items.orEmpty()
            commentsLoading.value = false
        }
    }

    private fun undoSponsorSkip() {
        val seg = lastSkippedSegment ?: return
        skippedToastLabel.value = null
        PlayerHub.seekTo((seg.startSec * 1000.0).toLong().coerceAtLeast(0L))
    }

    private fun sponsorSkipLabel(category: String): String = when (category) {
        "sponsor" -> "Пропущено: реклама"
        "selfpromo" -> "Пропущено: самореклама"
        "intro" -> "Пропущено: интро"
        "outro" -> "Пропущено: аутро"
        "interaction" -> "Пропущено: интерактив"
        else -> "Пропущено: сегмент"
    }

    private fun openVideo(item: VideoItem) {
        val resumeMs = libraryDb.getHistoryPosition(item.platform, item.id)
        libraryDb.recordHistory(item, resumeMs)
        videoDetails.value = null
        videoError.value = null
        videoLoading.value = true
        playerExpanded.value = true
        lastHandledEndedId = null
        activeSegmentsFlow.value = emptyList()
        skippedSegmentIds.clear()
        skippedToastLabel.value = null
        PlayerHub.setLoadingState(item, "Получение потока…")

        lifecycleScope.launch {
            val res = when (item.platform) {
                VideoPlatform.YOUTUBE -> ytClient.fetchVideoDetails(item.id)
                VideoPlatform.RUTUBE -> rtClient.fetchVideoDetails(item.id)
            }
            videoLoading.value = false
            when (res) {
                is ApiResult.Success -> {
                    val details = res.data
                    videoDetails.value = details
                    val maxAuto = if (settingsStore.settings.value.uiMode == UiMode.TV) 2160 else 1080
                    val preferred = pickPreferredQuality(
                        qualities = details.qualities,
                        preferredHeight = settingsStore.settings.value.preferredQualityHeight,
                        maxAutoHeight = maxAuto
                    )
                    if (preferred != null) {
                        PlayerHub.playWithFallbacks(
                            context = this@MainActivity,
                            item = details.item,
                            qualities = details.qualities,
                            preferred = preferred,
                            startPositionMs = resumeMs,
                            speed = settingsStore.settings.value.playbackSpeed
                        )
                    } else {
                        val msg = if (details.loginRequired) {
                            "YouTube требует вход в аккаунт для этого видео."
                        } else {
                            "Не удалось получить поток для воспроизведения."
                        }
                        PlayerHub.setUnavailableError(details.item, msg, details.loginRequired)
                    }
                    if (item.platform == VideoPlatform.YOUTUBE && settingsStore.settings.value.sponsorBlockEnabled) {
                        activeSegmentsFlow.value = sponsorBlock.fetchSegments(
                            videoId = item.id,
                            categories = settingsStore.sponsorCategories()
                        )
                    }
                }
                is ApiResult.Error -> {
                    videoError.value = res.message
                    val loginReq = res.message.contains("LOGIN_REQUIRED", true)
                    PlayerHub.setUnavailableError(item, res.message, loginReq)
                }
            }
        }
    }

    private fun reextractAndResume(item: VideoItem, resumePositionMs: Long, failedClient: String) {
        val started = System.currentTimeMillis()
        lifecycleScope.launch {
            val res = when (item.platform) {
                VideoPlatform.YOUTUBE -> ytClient.fetchVideoDetails(
                    videoId = item.id,
                    forceInnerTubeOnly = failedClient.equals("NewPipeExtractor", ignoreCase = true)
                )
                VideoPlatform.RUTUBE -> rtClient.fetchVideoDetails(item.id)
            }
            when (res) {
                is ApiResult.Success -> {
                    val details = res.data
                    videoDetails.value = details
                    val maxAuto = if (settingsStore.settings.value.uiMode == UiMode.TV) 2160 else 1080
                    val preferred = pickPreferredQuality(
                        qualities = details.qualities,
                        preferredHeight = settingsStore.settings.value.preferredQualityHeight,
                        maxAutoHeight = maxAuto
                    )
                    PlaybackDiagnostics.record(
                        PlaybackDiagnosticEntry(
                            timestampMs = System.currentTimeMillis(),
                            platform = item.platform,
                            videoId = item.id,
                            stage = PlaybackEventStage.REEXTRACT,
                            sourceClient = preferred?.sourceClient.orEmpty(),
                            streamType = preferred?.kind?.label ?: "none",
                            quality = preferred?.shortLabel ?: "-",
                            httpCode = if (preferred != null) 200 else null,
                            playabilityStatus = details.playabilityStatus,
                            withAuth = preferred?.withAuth == true,
                            streamHost = preferred?.url.orEmpty(),
                            latencyMs = System.currentTimeMillis() - started,
                            ok = preferred != null,
                            note = "after=$failedClient resume=${resumePositionMs / 1000}s"
                        )
                    )
                    if (preferred != null) {
                        PlayerHub.playWithFallbacks(
                            context = this@MainActivity,
                            item = details.item,
                            qualities = details.qualities,
                            preferred = preferred,
                            startPositionMs = resumePositionMs,
                            speed = settingsStore.settings.value.playbackSpeed,
                            isReextract = true
                        )
                    } else {
                        PlayerHub.setUnavailableError(
                            details.item,
                            "Поток недоступен после повторного запроса",
                            details.loginRequired
                        )
                    }
                }
                is ApiResult.Error -> {
                    PlaybackDiagnostics.record(
                        PlaybackDiagnosticEntry(
                            timestampMs = System.currentTimeMillis(),
                            platform = item.platform,
                            videoId = item.id,
                            stage = PlaybackEventStage.REEXTRACT,
                            sourceClient = "fallback",
                            streamType = "-",
                            quality = "-",
                            playabilityStatus = "FAILED",
                            latencyMs = System.currentTimeMillis() - started,
                            ok = false,
                            note = PlaybackDiagnostics.sanitizeText(res.message)
                        )
                    )
                    PlayerHub.setUnavailableError(item, res.message, res.message.contains("LOGIN_REQUIRED", true))
                }
            }
        }
    }

    private fun selectQuality(quality: StreamQuality) {
        val details = videoDetails.value ?: return
        val curPos = PlayerHub.positionMs.value
        PlayerHub.playWithFallbacks(
            context = this,
            item = details.item,
            qualities = details.qualities,
            preferred = quality,
            startPositionMs = curPos,
            speed = settingsStore.settings.value.playbackSpeed
        )
    }

    private fun signOutCurrent(platform: VideoPlatform) {
        AccountHelper.signOut(this) {
            runOnUiThread {
                profileState.value = AccountProfile(signedIn = false)
                remoteHistory.value = emptyList()
                syncStatusText.value = "Гостевой режим"
                loadHome(platform, null)
                loadSubscriptions(platform)
            }
        }
    }

    private fun handleDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (intent.action != Intent.ACTION_VIEW) return
        val raw = data.toString()
        val pair = TvQrPairing.parsePairUri(raw)
        if (pair != null) {
            pendingPairRequest.value = pair
            return
        }
        val parsed = extractVideoIdFromUrl(raw) ?: return
        val (platform, videoId) = parsed
        if (settingsStore.settings.value.platform != platform) {
            settingsStore.update { it.copy(platform = platform) }
        }
        openVideo(VideoItem(id = videoId, platform = platform, title = platform.displayName))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val s = settingsStore.settings.value
        if (s.uiMode == UiMode.PHONE &&
            s.backgroundPlayEnabled &&
            PlayerHub.isPlaying.value &&
            !PlayerHub.isAudioOnly.value &&
            PlayerHub.activeVideo.value != null
        ) {
            playerExpanded.value = true
            enterPip()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPipMode.value = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            phoneFullscreen.value = false
            updatePipParams()
        }
    }

    private fun buildPipParams(): PictureInPictureParams {
        val playing = PlayerHub.isPlaying.value
        val togglePlayIntent = PendingIntent.getBroadcast(
            this,
            101,
            Intent(ACTION_PIP_TOGGLE_PLAY).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val audioOnlyIntent = PendingIntent.getBroadcast(
            this,
            102,
            Intent(ACTION_PIP_AUDIO_ONLY).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val seekFwdIntent = PendingIntent.getBroadcast(
            this,
            103,
            Intent(ACTION_PIP_SEEK_FWD).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val actions = listOf(
            RemoteAction(
                Icon.createWithResource(this, if (playing) R.drawable.ic_pip_pause else R.drawable.ic_pip_play),
                if (playing) "Пауза" else "Играть",
                if (playing) "Пауза" else "Воспроизвести",
                togglePlayIntent
            ),
            RemoteAction(
                Icon.createWithResource(this, R.drawable.ic_pip_headphones),
                "Фон",
                "Только звук (фон)",
                audioOnlyIntent
            ),
            RemoteAction(
                Icon.createWithResource(this, R.drawable.ic_pip_forward),
                "+10с",
                "Вперёд на 10 секунд",
                seekFwdIntent
            )
        )
        val ratio = if (PlayerHub.isVerticalVideo.value) Rational(9, 16) else Rational(16, 9)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(ratio)
            .setActions(actions)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val s = settingsStore.settings.value
            val autoEnter = s.uiMode == UiMode.PHONE &&
                s.backgroundPlayEnabled &&
                playing &&
                !PlayerHub.isAudioOnly.value &&
                PlayerHub.activeVideo.value != null
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun updatePipParams() {
        runCatching { setPictureInPictureParams(buildPipParams()) }
    }

    private fun enterPip() {
        runCatching { enterPictureInPictureMode(buildPipParams()) }
    }

    private fun setSystemBarsHidden(hidden: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hidden) controller.hide(WindowInsetsCompat.Type.systemBars())
        else controller.show(WindowInsetsCompat.Type.systemBars())
    }

    private fun isTelevisionDevice(): Boolean {
        val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        return uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }

    override fun onDestroy() {
        PlayerHub.onReextractNeeded = null
        runCatching { unregisterReceiver(pipReceiver) }
        if (!PlayerHub.isPlaying.value || !settingsStore.settings.value.backgroundPlayEnabled) {
            PlayerHub.release()
        }
        super.onDestroy()
    }

    private companion object {
        const val ACTION_PIP_TOGGLE_PLAY = "ru.forktube.app.PIP_TOGGLE_PLAY"
        const val ACTION_PIP_AUDIO_ONLY = "ru.forktube.app.PIP_AUDIO_ONLY"
        const val ACTION_PIP_SEEK_FWD = "ru.forktube.app.PIP_SEEK_FWD"
    }
}
