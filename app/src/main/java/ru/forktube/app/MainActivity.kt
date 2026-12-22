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
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.forktube.core.AccountHelper
import ru.forktube.core.AccountProfile
import ru.forktube.core.ApiResult
import ru.forktube.core.ChannelDetails
import ru.forktube.core.ChannelRef
import ru.forktube.core.ForkTubeColors
import ru.forktube.core.ForkTubeTheme
import ru.forktube.core.LocalLibraryDb
import ru.forktube.core.RuTubeApiClient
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

class MainActivity : ComponentActivity() {
    private lateinit var settingsStore: SettingsStore
    private lateinit var libraryDb: LocalLibraryDb
    private val ytClient = YouTubeInnerTubeClient()
    private val rtClient = RuTubeApiClient()
    private val sponsorBlock = SponsorBlockClient()

    private val homeFeed = MutableStateFlow<ApiResult<List<VideoItem>>?>(null)
    private val homeLoading = MutableStateFlow(false)
    private val subsFeed = MutableStateFlow<ApiResult<List<VideoItem>>?>(null)
    private val subsLoading = MutableStateFlow(false)
    private val remoteHistory = MutableStateFlow<List<VideoItem>>(emptyList())
    private val searchResults = MutableStateFlow<ApiResult<List<VideoItem>>?>(null)
    private val searchLoading = MutableStateFlow(false)
    private val channelDetails = MutableStateFlow<ApiResult<ChannelDetails>?>(null)
    private val channelLoading = MutableStateFlow(false)
    private val activeChannelRef = MutableStateFlow<ChannelRef?>(null)

    private val profileState = MutableStateFlow(AccountProfile())

    private val videoDetails = MutableStateFlow<VideoDetails?>(null)
    private val videoLoading = MutableStateFlow(false)
    private val videoError = MutableStateFlow<String?>(null)
    private val playerExpanded = MutableStateFlow(false)

    private val authPlatform = MutableStateFlow<VideoPlatform?>(null)
    private val showTvQr = MutableStateFlow<VideoPlatform?>(null)
    private val pendingPairRequest = MutableStateFlow<QrPairRequest?>(null)
    private val pairStatusMessage = MutableStateFlow<String?>(null)
    private val fallbackWeb = MutableStateFlow<Pair<String, String>?>(null)
    private val inPipMode = MutableStateFlow(false)
    private val phoneFullscreen = MutableStateFlow(false)
    private val tvOverlayWake = MutableStateFlow(0)
    private var lastBackPressMs: Long = 0L

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PIP_TOGGLE_PLAY -> {
                    PlayerHub.togglePlayPause()
                    updatePipParams()
                }
                ACTION_PIP_AUDIO_ONLY -> {
                    // Switch to pure background audio and hide the floating PiP window
                    PlayerHub.setAudioOnly(true)
                    if (!PlayerHub.isPlaying.value) {
                        PlayerHub.getOrCreatePlayer(this@MainActivity).play()
                    }
                    moveTaskToBack(true)
                }
                ACTION_PIP_SEEK_FWD -> {
                    PlayerHub.seekBy(10_000L)
                }
            }
        }
    }

    @Volatile private var activeSegments: List<SponsorSegment> = emptyList()
    private val skippedSegmentIds = HashSet<String>()

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WebViewCookieJar.init(this)
        settingsStore = SettingsStore(this)
        libraryDb = LocalLibraryDb(this)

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

        // Progress sync + SponsorBlock auto-skip + local watch position save loop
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
                        val match = activeSegments.firstOrNull { seg ->
                            seg.uuid !in skippedSegmentIds && posSec >= seg.startSec && posSec < seg.endSec - 0.5
                        }
                        if (match != null) {
                            skippedSegmentIds += match.uuid
                            PlayerHub.seekTo((match.endSec * 1000.0).toLong())
                        }
                    }
                    tick++
                    if (tick % 10 == 0) {
                        libraryDb.updateHistoryPosition(video.platform, video.id, posMs)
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
            val subsState by subsFeed.collectAsStateWithLifecycle()
            val isSubsLoading by subsLoading.collectAsStateWithLifecycle()
            val cloudHistory by remoteHistory.collectAsStateWithLifecycle()
            val searchState by searchResults.collectAsStateWithLifecycle()
            val isSearchLoading by searchLoading.collectAsStateWithLifecycle()
            val chState by channelDetails.collectAsStateWithLifecycle()
            val isChLoading by channelLoading.collectAsStateWithLifecycle()
            val chRef by activeChannelRef.collectAsStateWithLifecycle()

            val activeDetails by videoDetails.collectAsStateWithLifecycle()
            val isVideoLoading by videoLoading.collectAsStateWithLifecycle()
            val detailsErr by videoError.collectAsStateWithLifecycle()
            val expanded by playerExpanded.collectAsStateWithLifecycle()
            val activeVideo by PlayerHub.activeVideo.collectAsStateWithLifecycle()
            val isPlaying by PlayerHub.isPlaying.collectAsStateWithLifecycle()
            val isBuffering by PlayerHub.isBuffering.collectAsStateWithLifecycle()
            val positionMs by PlayerHub.positionMs.collectAsStateWithLifecycle()
            val durationMs by PlayerHub.durationMs.collectAsStateWithLifecycle()
            val playerErr by PlayerHub.errorMessage.collectAsStateWithLifecycle()
            val selectedQuality by PlayerHub.currentQuality.collectAsStateWithLifecycle()
            val audioOnly by PlayerHub.isAudioOnly.collectAsStateWithLifecycle()
            val looping by PlayerHub.isLooping.collectAsStateWithLifecycle()
            val isFullscreen by phoneFullscreen.collectAsStateWithLifecycle()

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
            val subChannels = remember(libRev, settings.platform) { libraryDb.getSubscriptions(settings.platform) }
            val searchHistory = remember(libRev, settings.platform) { libraryDb.getSearchHistory(settings.platform) }
            val watchLaterIds = remember(watchLaterItems) {
                watchLaterItems.map { "${it.platform.storageValue}:${it.id}" }.toSet()
            }

            // Load feed + profile whenever platform or uiMode becomes active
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
                    searchResults.value = null
                    searchQuery = ""
                    activeChannelRef.value = null
                    loadProfile(settings.platform)
                    loadHome(settings.platform)
                    loadSubscriptions(settings.platform)
                    loadAccountHistory(settings.platform)
                }
            }

            // Keep Android 12+ auto-enter PiP params synced with current playback state
            LaunchedEffect(settings.uiMode, settings.backgroundPlayEnabled, isPlaying, expanded, audioOnly) {
                updatePipParams()
            }

            LaunchedEffect(isFullscreen, settings.uiMode) {
                if (settings.uiMode == UiMode.PHONE) {
                    if (isFullscreen) {
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        setSystemBarsHidden(true)
                    } else {
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        setSystemBarsHidden(false)
                    }
                }
            }

            BackHandler(enabled = true) {
                when {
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
                    chRef != null -> activeChannelRef.value = null
                    showPhoneSettings -> showPhoneSettings = false
                    settings.uiMode == UiMode.PHONE && phoneTab != AppTab.HOME -> phoneTab = AppTab.HOME
                    settings.uiMode == UiMode.TV && tvSection != TvSection.HOME -> tvSection = TvSection.HOME
                    else -> {
                        val now = System.currentTimeMillis()
                        if (now - lastBackPressMs < 2000L) {
                            finish()
                        } else {
                            lastBackPressMs = now
                            Toast.makeText(
                                this@MainActivity,
                                "Нажмите «Назад» ещё раз для выхода",
                                Toast.LENGTH_SHORT
                            ).show()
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
                                loadProfile(target)
                                loadHome(target)
                                loadSubscriptions(target)
                                loadAccountHistory(target)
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
                                loadProfile(target)
                                loadHome(target)
                                loadSubscriptions(target)
                                loadAccountHistory(target)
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
                                    details = activeDetails,
                                    isLoadingDetails = isVideoLoading,
                                    detailsError = detailsErr,
                                    isPlaying = isPlaying,
                                    isBuffering = isBuffering,
                                    positionMs = positionMs,
                                    durationMs = durationMs,
                                    playerError = playerErr,
                                    selectedQuality = selectedQuality,
                                    playbackSpeed = settings.playbackSpeed,
                                    isAudioOnly = audioOnly,
                                    isLooping = looping,
                                    isFullscreen = isFullscreen,
                                    isSubscribed = curItem != null && libraryDb.isSubscribed(curItem.platform, curItem.channelId),
                                    inWatchLater = curItem != null && libraryDb.isInWatchLater(curItem.platform, curItem.id),
                                    inPipMode = pip,
                                    watchLaterIds = watchLaterIds,
                                    onMinimize = {
                                        phoneFullscreen.value = false
                                        playerExpanded.value = false
                                    },
                                    onRetry = { curItem?.let { openVideo(it) } },
                                    onSelectQuality = { q -> selectQuality(q) },
                                    onSetSpeed = { spd ->
                                        settingsStore.update { it.copy(playbackSpeed = spd) }
                                        PlayerHub.setSpeed(spd)
                                    },
                                    onToggleAudioOnly = {
                                        PlayerHub.setAudioOnly(!audioOnly)
                                    },
                                    onToggleLoop = { PlayerHub.toggleLoop() },
                                    onToggleFullscreen = { phoneFullscreen.value = !phoneFullscreen.value },
                                    onToggleSubscribe = { ref ->
                                        libraryDb.toggleSubscription(ref)
                                    },
                                    onToggleWatchLater = { item -> libraryDb.toggleWatchLater(item) },
                                    onOpenChannel = { ref ->
                                        phoneFullscreen.value = false
                                        playerExpanded.value = false
                                        openChannel(ref)
                                    },
                                    onOpenRelated = { rel -> openVideo(rel) },
                                    onEnterPip = { enterPip() },
                                    onOpenSignIn = {
                                        phoneFullscreen.value = false
                                        authPlatform.value = curItem?.platform ?: settings.platform
                                    },
                                    onOpenFallbackWeb = { title, url ->
                                        phoneFullscreen.value = false
                                        PlayerHub.pause()
                                        fallbackWeb.value = title to url
                                    }
                                )
                            } else if (chRef != null) {
                                PhoneChannelScreen(
                                    details = chState,
                                    isLoading = isChLoading,
                                    isSubscribed = libraryDb.isSubscribed(chRef!!.platform, chRef!!.id),
                                    watchLaterIds = watchLaterIds,
                                    onBack = { activeChannelRef.value = null },
                                    onRetry = { openChannel(chRef!!) },
                                    onToggleSubscribe = { ref -> libraryDb.toggleSubscription(ref) },
                                    onVideoClick = { item -> openVideo(item) },
                                    onToggleWatchLater = { item -> libraryDb.toggleWatchLater(item) }
                                )
                            } else {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    PhoneTopHeader(
                                        platform = settings.platform,
                                        profile = profile,
                                        onSwitchPlatform = { switchPlatform(it) },
                                        onOpenSettings = { showPhoneSettings = true }
                                    )

                                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                        when (phoneTab) {
                                            AppTab.HOME -> PhoneFeedList(
                                                state = homeState,
                                                isLoading = isHomeLoading,
                                                watchLaterIds = watchLaterIds,
                                                emptyTitle = "Лента пуста",
                                                emptySubtitle = "Попробуйте обновить или войти в аккаунт",
                                                emptyActionLabel = "Обновить",
                                                onEmptyAction = { loadHome(settings.platform) },
                                                onRetry = { loadHome(settings.platform) },
                                                onVideoClick = { openVideo(it) },
                                                onChannelClick = { openChannel(it) },
                                                onToggleWatchLater = { libraryDb.toggleWatchLater(it) }
                                            )

                                            AppTab.SEARCH -> PhoneSearchTab(
                                                platform = settings.platform,
                                                query = searchQuery,
                                                history = searchHistory,
                                                results = searchState,
                                                isLoading = isSearchLoading,
                                                watchLaterIds = watchLaterIds,
                                                onQueryChange = { searchQuery = it },
                                                onSubmit = { q -> runSearch(settings.platform, q) },
                                                onClearHistory = { libraryDb.clearSearchHistory(settings.platform) },
                                                onVideoClick = { openVideo(it) },
                                                onChannelClick = { openChannel(it) },
                                                onToggleWatchLater = { libraryDb.toggleWatchLater(it) }
                                            )

                                            AppTab.SUBSCRIPTIONS -> PhoneFeedList(
                                                state = subsState,
                                                isLoading = isSubsLoading,
                                                watchLaterIds = watchLaterIds,
                                                emptyTitle = if (profile.signedIn) "Нет свежих видео" else "Войдите в ${settings.platform.displayName}",
                                                emptySubtitle = if (profile.signedIn) "Подпишитесь на каналы или обновите ленту" else "Авторизуйтесь, чтобы видеть ленту подписок, или подписывайтесь локально",
                                                emptyActionLabel = if (profile.signedIn) "Обновить" else "Войти",
                                                onEmptyAction = {
                                                    if (profile.signedIn) loadSubscriptions(settings.platform)
                                                    else authPlatform.value = settings.platform
                                                },
                                                onRetry = { loadSubscriptions(settings.platform) },
                                                onVideoClick = { openVideo(it) },
                                                onChannelClick = { openChannel(it) },
                                                onToggleWatchLater = { libraryDb.toggleWatchLater(it) }
                                            )

                                            AppTab.LIBRARY -> PhoneLibraryTab(
                                                history = historyItems,
                                                watchLater = watchLaterItems,
                                                channels = subChannels,
                                                watchLaterIds = watchLaterIds,
                                                onClearHistory = { libraryDb.clearHistory(settings.platform) },
                                                onVideoClick = { openVideo(it) },
                                                onChannelClick = { openChannel(it) },
                                                onToggleWatchLater = { libraryDb.toggleWatchLater(it) }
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
                                    details = activeDetails,
                                    isLoadingDetails = isVideoLoading,
                                    detailsError = detailsErr,
                                    isPlaying = isPlaying,
                                    isBuffering = isBuffering,
                                    positionMs = positionMs,
                                    durationMs = durationMs,
                                    playerError = playerErr,
                                    selectedQuality = selectedQuality,
                                    playbackSpeed = settings.playbackSpeed,
                                    isSubscribed = curItem != null && libraryDb.isSubscribed(curItem.platform, curItem.channelId),
                                    inWatchLater = curItem != null && libraryDb.isInWatchLater(curItem.platform, curItem.id),
                                    overlayWakeToken = wakeToken,
                                    onClose = {
                                        playerExpanded.value = false
                                        PlayerHub.pause()
                                    },
                                    onRetry = { curItem?.let { openVideo(it) } },
                                    onSelectQuality = { q -> selectQuality(q) },
                                    onSetSpeed = { spd ->
                                        settingsStore.update { it.copy(playbackSpeed = spd) }
                                        PlayerHub.setSpeed(spd)
                                    },
                                    onToggleSubscribe = { ref -> libraryDb.toggleSubscription(ref) },
                                    onToggleWatchLater = { item -> libraryDb.toggleWatchLater(item) },
                                    onOpenRelated = { rel -> openVideo(rel) },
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
                                                emptyTitle = "Нет видео",
                                                emptySubtitle = "Канал пока пуст",
                                                onRetry = { openChannel(chRef!!) },
                                                onVideoClick = { openVideo(it) }
                                            )
                                        } else {
                                            when (tvSection) {
                                                TvSection.HOME -> TvVideoGrid(
                                                    title = "Главная · ${settings.platform.displayName}",
                                                    state = homeState,
                                                    isLoading = isHomeLoading,
                                                    emptyTitle = "Лента пуста",
                                                    emptySubtitle = "Нажмите «Обновить» или войдите в аккаунт",
                                                    onRetry = { loadHome(settings.platform) },
                                                    onVideoClick = { openVideo(it) }
                                                )
                                                TvSection.SEARCH -> TvSearchScreen(
                                                    platform = settings.platform,
                                                    query = searchQuery,
                                                    history = searchHistory,
                                                    results = searchState,
                                                    isLoading = isSearchLoading,
                                                    onQueryChange = { searchQuery = it },
                                                    onSubmit = { q -> runSearch(settings.platform, q) },
                                                    onVideoClick = { openVideo(it) }
                                                )
                                                TvSection.SUBSCRIPTIONS -> TvVideoGrid(
                                                    title = "Подписки · ${settings.platform.displayName}",
                                                    state = subsState,
                                                    isLoading = isSubsLoading,
                                                    emptyTitle = if (profile.signedIn) "Нет новых видео" else "Войдите в настройках",
                                                    emptySubtitle = "Или подпишитесь на каналы внутри видео",
                                                    onRetry = { loadSubscriptions(settings.platform) },
                                                    onVideoClick = { openVideo(it) }
                                                )
                                                TvSection.LIBRARY -> TvLibraryScreen(
                                                    history = historyItems,
                                                    watchLater = watchLaterItems,
                                                    channels = subChannels,
                                                    onVideoClick = { openVideo(it) },
                                                    onChannelClick = { openChannel(it) },
                                                    onClearHistory = { libraryDb.clearHistory(settings.platform) }
                                                )
                                                TvSection.SETTINGS -> TvSettingsScreen(
                                                    settings = settings,
                                                    profile = profile,
                                                    onToggle = { settingsStore.update(it) },
                                                    onSwitchPlatform = { switchPlatform(it) },
                                                    onSwitchUiMode = { target ->
                                                        settingsStore.update { it.copy(uiMode = target) }
                                                    },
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

                if (pairReq != null) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { pendingPairRequest.value = null },
                        containerColor = ForkTubeColors.Surface,
                        titleContentColor = ForkTubeColors.TextPrimary,
                        textContentColor = ForkTubeColors.TextSecondary,
                        title = { androidx.compose.material3.Text("Вход на телевизор") },
                        text = {
                            androidx.compose.material3.Text(
                                "Передать вашу сессию ${pairReq!!.platform.displayName} на ТВ (${pairReq!!.host}) по локальной Wi-Fi сети?"
                            )
                        },
                        confirmButton = {
                            androidx.compose.material3.TextButton(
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
                            ) { androidx.compose.material3.Text("Передать") }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(onClick = { pendingPairRequest.value = null }) {
                                androidx.compose.material3.Text("Отмена")
                            }
                        }
                    )
                }

                if (pairMsg != null) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { pairStatusMessage.value = null },
                        containerColor = ForkTubeColors.Surface,
                        titleContentColor = ForkTubeColors.TextPrimary,
                        textContentColor = ForkTubeColors.TextSecondary,
                        title = { androidx.compose.material3.Text("QR-вход на ТВ") },
                        text = { androidx.compose.material3.Text(pairMsg!!) },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = { pairStatusMessage.value = null }) {
                                androidx.compose.material3.Text("ОК")
                            }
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
                    PlayerHub.getOrCreatePlayer(this).play()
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
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun switchPlatform(target: VideoPlatform) {
        if (settingsStore.settings.value.platform == target) return
        settingsStore.update { it.copy(platform = target) }
    }

    private fun loadProfile(platform: VideoPlatform) {
        lifecycleScope.launch {
            profileState.value = when (platform) {
                VideoPlatform.YOUTUBE -> ytClient.fetchAccountProfile()
                VideoPlatform.RUTUBE -> rtClient.fetchAccountProfile()
            }
        }
    }

    private fun loadHome(platform: VideoPlatform) {
        homeLoading.value = true
        lifecycleScope.launch {
            homeFeed.value = when (platform) {
                VideoPlatform.YOUTUBE -> ytClient.fetchHome()
                VideoPlatform.RUTUBE -> rtClient.fetchHome()
            }
            homeLoading.value = false
        }
    }

    private fun loadSubscriptions(platform: VideoPlatform) {
        subsLoading.value = true
        lifecycleScope.launch {
            val remote = when (platform) {
                VideoPlatform.YOUTUBE -> ytClient.fetchSubscriptions()
                VideoPlatform.RUTUBE -> rtClient.fetchSubscriptions()
            }
            val remoteList = (remote as? ApiResult.Success)?.data.orEmpty()
            if (remoteList.isNotEmpty()) {
                subsFeed.value = ApiResult.Success(remoteList)
            } else {
                // Merge latest uploads from locally subscribed channels (up to 6 channels for speed)
                val localChannels = libraryDb.getSubscriptions(platform).take(6)
                val merged = withContext(Dispatchers.IO) {
                    buildList {
                        for (ch in localChannels) {
                            val res = when (platform) {
                                VideoPlatform.YOUTUBE -> ytClient.fetchChannel(ch.id)
                                VideoPlatform.RUTUBE -> rtClient.fetchChannel(ch.id)
                            }
                            if (res is ApiResult.Success) {
                                addAll(res.data.videos.take(5))
                            }
                        }
                    }
                }
                subsFeed.value = if (merged.isNotEmpty()) ApiResult.Success(merged) else remote
            }
            subsLoading.value = false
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

    private fun runSearch(platform: VideoPlatform, query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        libraryDb.recordSearch(platform, clean)
        searchLoading.value = true
        lifecycleScope.launch {
            searchResults.value = when (platform) {
                VideoPlatform.YOUTUBE -> ytClient.search(clean)
                VideoPlatform.RUTUBE -> rtClient.search(clean)
            }
            searchLoading.value = false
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

    private fun openVideo(item: VideoItem) {
        val resumeMs = libraryDb.getHistoryPosition(item.platform, item.id)
        libraryDb.recordHistory(item, resumeMs)
        videoDetails.value = null
        videoError.value = null
        videoLoading.value = true
        playerExpanded.value = true
        activeSegments = emptyList()
        skippedSegmentIds.clear()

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
                    val preferred = details.qualities.firstOrNull { it.isHls }
                        ?: details.qualities.firstOrNull { it.height in 720..1080 }
                        ?: details.qualities.firstOrNull()
                    if (preferred != null) {
                        PlayerHub.playWithFallbacks(
                            context = this@MainActivity,
                            item = details.item,
                            qualities = details.qualities,
                            preferred = preferred,
                            startPositionMs = resumeMs,
                            speed = settingsStore.settings.value.playbackSpeed
                        )
                    }
                    if (item.platform == VideoPlatform.YOUTUBE && settingsStore.settings.value.sponsorBlockEnabled) {
                        activeSegments = sponsorBlock.fetchSegments(
                            videoId = item.id,
                            categories = settingsStore.sponsorCategories()
                        )
                    }
                }
                is ApiResult.Error -> {
                    videoError.value = res.message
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
                loadHome(platform)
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
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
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
        runCatching {
            setPictureInPictureParams(buildPipParams())
        }
    }

    private fun enterPip() {
        runCatching {
            enterPictureInPictureMode(buildPipParams())
        }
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
