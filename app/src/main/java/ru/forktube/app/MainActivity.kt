package ru.forktube.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import ru.forktube.core.AccountHelper
import ru.forktube.core.AdBlockEngine
import ru.forktube.core.ForkTubeColors
import ru.forktube.core.ForkTubeTheme
import ru.forktube.core.PlatformRoutes
import ru.forktube.core.SettingsStore
import ru.forktube.core.SponsorBlockClient
import ru.forktube.core.SponsorSegment
import ru.forktube.core.UiMode
import ru.forktube.core.VideoPlatform
import java.io.ByteArrayInputStream

class MainActivity : ComponentActivity() {
    private lateinit var settingsStore: SettingsStore
    private val adBlock = AdBlockEngine()
    private val sponsorBlock = SponsorBlockClient()

    private var webView: BackgroundAwareWebView? = null
    private var defaultUserAgent: String = ""

    private val currentVideoId = MutableStateFlow("")
    private val currentTitle = MutableStateFlow("ForkTube")
    private val isPlaying = MutableStateFlow(false)
    private val isSignedIn = MutableStateFlow(false)
    private val inPipMode = MutableStateFlow(false)
    private val showTvMenu = MutableStateFlow(false)
    private val showSearch = MutableStateFlow(false)
    private val pendingUrl = MutableStateFlow<String?>(null)

    private val fullscreenView = MutableStateFlow<View?>(null)
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    @Volatile private var activeSegments: List<SponsorSegment> = emptyList()
    private val skippedSegmentIds = HashSet<String>()

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settingsStore = SettingsStore(this)
        isSignedIn.value = AccountHelper.isSignedIn(settingsStore.settings.value.platform)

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

        handleDeepLink(intent)

        BackgroundPlaybackService.controlCallback = { action ->
            runOnUiThread {
                when (action) {
                    BackgroundPlaybackService.ControlAction.PLAY -> evalJs("window.__forkTubePlay && window.__forkTubePlay();")
                    BackgroundPlaybackService.ControlAction.PAUSE -> evalJs("window.__forkTubePause && window.__forkTubePause();")
                    BackgroundPlaybackService.ControlAction.STOP -> {
                        evalJs("window.__forkTubePause && window.__forkTubePause();")
                        isPlaying.value = false
                    }
                }
            }
        }

        val detectedTv = isTelevisionDevice()

        setContent {
            val settings by settingsStore.settings.collectAsStateWithLifecycle()
            val blockedCount by adBlock.blockedCount.collectAsStateWithLifecycle()
            val signedIn by isSignedIn.collectAsStateWithLifecycle()
            val pip by inPipMode.collectAsStateWithLifecycle()
            val playing by isPlaying.collectAsStateWithLifecycle()
            val videoId by currentVideoId.collectAsStateWithLifecycle()
            val tvMenuVisible by showTvMenu.collectAsStateWithLifecycle()
            val searchVisible by showSearch.collectAsStateWithLifecycle()
            val customFsView by fullscreenView.collectAsStateWithLifecycle()
            var showPhoneSheet by remember { mutableStateOf(false) }

            // Sync orientation, keep-screen-on, and background service with active UI mode
            LaunchedEffect(settings.uiMode) {
                when (settings.uiMode) {
                    UiMode.TV -> {
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        BackgroundPlaybackService.stop(this@MainActivity)
                        setSystemBarsHidden(true)
                    }
                    UiMode.PHONE -> {
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        setSystemBarsHidden(false)
                    }
                    UiMode.UNSET -> {
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        setSystemBarsHidden(false)
                    }
                }
                showTvMenu.value = false
                showSearch.value = false
                showPhoneSheet = false
            }

            // Live-update injected script flags when settings change
            LaunchedEffect(
                settings.adBlockEnabled,
                settings.backgroundPlayEnabled,
                settings.playbackSpeed,
                settings.tvSpatialNav,
                settings.uiMode,
                settings.platform
            ) {
                val bgAllowed = settings.uiMode == UiMode.PHONE && settings.backgroundPlayEnabled
                val spatial = settings.uiMode == UiMode.TV &&
                    settings.platform == VideoPlatform.RUTUBE &&
                    settings.tvSpatialNav
                webView?.keepPlayingInBackground = bgAllowed
                evalJs(
                    AdBlockEngine.buildInjectedScript(
                        adBlockEnabled = settings.adBlockEnabled,
                        keepPlayingInBackground = bgAllowed,
                        playbackSpeed = settings.playbackSpeed,
                        enableSpatialNav = spatial
                    )
                )
                if (!bgAllowed) {
                    BackgroundPlaybackService.stop(this@MainActivity)
                }
            }

            BackHandler(enabled = true) {
                when {
                    customFsView != null -> exitFullscreen()
                    searchVisible -> showSearch.value = false
                    tvMenuVisible -> showTvMenu.value = false
                    showPhoneSheet -> showPhoneSheet = false
                    webView?.canGoBack() == true -> webView?.goBack()
                    settings.uiMode == UiMode.TV -> showTvMenu.value = true
                    else -> finish()
                }
            }

            ForkTubeTheme(platform = settings.platform) {
                when (settings.uiMode) {
                    UiMode.UNSET -> {
                        ModeSelectorScreen(
                            detectedTv = detectedTv,
                            initialPlatform = settings.platform,
                            onConfirm = { mode, platform ->
                                settingsStore.update { it.copy(uiMode = mode, platform = platform) }
                                isSignedIn.value = AccountHelper.isSignedIn(platform)
                            }
                        )
                    }

                    UiMode.PHONE -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(ForkTubeColors.Background)
                                .then(if (pip || customFsView != null) Modifier else Modifier.statusBarsPadding())
                        ) {
                            Column(Modifier.fillMaxSize()) {
                                key(settings.uiMode, settings.platform) {
                                    val initialUrl = remember(settings.uiMode, settings.platform) {
                                        consumeInitialUrl(settings.platform, settings.uiMode)
                                    }
                                    AndroidView(
                                        factory = { ctx -> createWebView(ctx, initialUrl, settings.uiMode, settings.platform) },
                                        modifier = Modifier.weight(1f).fillMaxWidth()
                                    )
                                }

                                if (!pip && customFsView == null) {
                                    PhoneBottomBar(
                                        adBlockActive = settings.adBlockEnabled,
                                        blockedCount = blockedCount,
                                        onHome = { webView?.loadUrl(PlatformRoutes.home(settings.platform, UiMode.PHONE)) },
                                        onShorts = { webView?.loadUrl(PlatformRoutes.shorts(settings.platform, UiMode.PHONE)) },
                                        onSearch = { showSearch.value = true },
                                        onSubscriptions = { webView?.loadUrl(PlatformRoutes.subscriptions(settings.platform, UiMode.PHONE)) },
                                        onMenu = {
                                            isSignedIn.value = AccountHelper.isSignedIn(settings.platform)
                                            showPhoneSheet = true
                                        }
                                    )
                                }
                            }

                            if (searchVisible) {
                                PhoneSearchOverlay(
                                    platform = settings.platform,
                                    onSubmit = { q ->
                                        showSearch.value = false
                                        webView?.loadUrl(PlatformRoutes.search(settings.platform, UiMode.PHONE, q))
                                    },
                                    onDismiss = { showSearch.value = false }
                                )
                            }

                            if (showPhoneSheet) {
                                PhoneSettingsSheet(
                                    settings = settings,
                                    blockedCount = blockedCount,
                                    signedIn = signedIn,
                                    canPip = playing && videoId.isNotBlank(),
                                    onToggle = { updater -> settingsStore.update(updater) },
                                    onSwitchPlatform = { target ->
                                        showPhoneSheet = false
                                        switchPlatform(target)
                                    },
                                    onSwitchUiMode = { target ->
                                        showPhoneSheet = false
                                        switchUiMode(target)
                                    },
                                    onOpenLibrary = {
                                        showPhoneSheet = false
                                        webView?.loadUrl(PlatformRoutes.library(settings.platform, UiMode.PHONE))
                                    },
                                    onReload = {
                                        showPhoneSheet = false
                                        webView?.reload()
                                    },
                                    onSignIn = {
                                        showPhoneSheet = false
                                        webView?.loadUrl(PlatformRoutes.signIn(settings.platform, UiMode.PHONE))
                                    },
                                    onSignOut = {
                                        showPhoneSheet = false
                                        AccountHelper.signOut {
                                            runOnUiThread {
                                                isSignedIn.value = false
                                                webView?.loadUrl(PlatformRoutes.home(settings.platform, UiMode.PHONE))
                                            }
                                        }
                                    },
                                    onResetAdCounter = { adBlock.resetCounter() },
                                    onPip = {
                                        showPhoneSheet = false
                                        enterPip()
                                    },
                                    onSetSpeed = { spd ->
                                        settingsStore.update { it.copy(playbackSpeed = spd) }
                                        evalJs("window.__forkTubeSetSpeed && window.__forkTubeSetSpeed($spd);")
                                    },
                                    onDismiss = { showPhoneSheet = false }
                                )
                            }

                            if (customFsView != null) {
                                FullscreenHost(customFsView!!)
                            }
                        }
                    }

                    UiMode.TV -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(ForkTubeColors.Background)
                        ) {
                            key(settings.uiMode, settings.platform) {
                                val initialUrl = remember(settings.uiMode, settings.platform) {
                                    consumeInitialUrl(settings.platform, settings.uiMode)
                                }
                                AndroidView(
                                    factory = { ctx -> createWebView(ctx, initialUrl, settings.uiMode, settings.platform) },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            if (!tvMenuVisible && !searchVisible && customFsView == null) {
                                TvCornerBadge(
                                    platform = settings.platform,
                                    adBlockActive = settings.adBlockEnabled,
                                    blockedCount = blockedCount,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(18.dp),
                                    onClick = {
                                        isSignedIn.value = AccountHelper.isSignedIn(settings.platform)
                                        showTvMenu.value = true
                                    }
                                )
                            }

                            if (tvMenuVisible) {
                                TvSettingsDrawer(
                                    settings = settings,
                                    blockedCount = blockedCount,
                                    signedIn = signedIn,
                                    isPlaying = playing,
                                    onNavigate = { target ->
                                        showTvMenu.value = false
                                        when (target) {
                                            TvNavTarget.HOME -> webView?.loadUrl(PlatformRoutes.home(settings.platform, UiMode.TV))
                                            TvNavTarget.SEARCH -> showSearch.value = true
                                            TvNavTarget.SHORTS -> webView?.loadUrl(PlatformRoutes.shorts(settings.platform, UiMode.TV))
                                            TvNavTarget.SUBSCRIPTIONS -> webView?.loadUrl(PlatformRoutes.subscriptions(settings.platform, UiMode.TV))
                                            TvNavTarget.LIBRARY -> webView?.loadUrl(PlatformRoutes.library(settings.platform, UiMode.TV))
                                        }
                                    },
                                    onTogglePlay = { evalJs("window.__forkTubeTogglePlay && window.__forkTubeTogglePlay();") },
                                    onSeekBy = { sec -> evalJs("window.__forkTubeSeekBy && window.__forkTubeSeekBy($sec);") },
                                    onFullscreen = {
                                        showTvMenu.value = false
                                        evalJs("window.__forkTubeToggleFullscreen && window.__forkTubeToggleFullscreen();")
                                    },
                                    onSetSpeed = { spd ->
                                        settingsStore.update { it.copy(playbackSpeed = spd) }
                                        evalJs("window.__forkTubeSetSpeed && window.__forkTubeSetSpeed($spd);")
                                    },
                                    onSwitchPlatform = { target ->
                                        showTvMenu.value = false
                                        switchPlatform(target)
                                    },
                                    onSwitchUiMode = { target ->
                                        showTvMenu.value = false
                                        switchUiMode(target)
                                    },
                                    onToggle = { updater -> settingsStore.update(updater) },
                                    onSignIn = {
                                        showTvMenu.value = false
                                        webView?.loadUrl(PlatformRoutes.signIn(settings.platform, UiMode.TV))
                                    },
                                    onSignOut = {
                                        showTvMenu.value = false
                                        AccountHelper.signOut {
                                            runOnUiThread {
                                                isSignedIn.value = false
                                                webView?.loadUrl(PlatformRoutes.home(settings.platform, UiMode.TV))
                                            }
                                        }
                                    },
                                    onReload = {
                                        showTvMenu.value = false
                                        webView?.reload()
                                    },
                                    onExit = { finish() },
                                    onClose = { showTvMenu.value = false }
                                )
                            }

                            if (searchVisible) {
                                TvSearchOverlay(
                                    platform = settings.platform,
                                    onSubmit = { q ->
                                        showSearch.value = false
                                        webView?.loadUrl(PlatformRoutes.search(settings.platform, UiMode.TV, q))
                                    },
                                    onDismiss = { showSearch.value = false }
                                )
                            }

                            if (customFsView != null) {
                                FullscreenHost(customFsView!!)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun FullscreenHost(view: View) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            AndroidView(
                factory = { view },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val s = settingsStore.settings.value
            when (event.keyCode) {
                KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_SETTINGS,
                KeyEvent.KEYCODE_INFO -> {
                    if (s.uiMode == UiMode.TV) {
                        isSignedIn.value = AccountHelper.isSignedIn(s.platform)
                        showTvMenu.value = !showTvMenu.value
                        return true
                    }
                }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    evalJs("window.__forkTubeTogglePlay && window.__forkTubeTogglePlay();")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    evalJs("window.__forkTubePlay && window.__forkTubePlay();")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    evalJs("window.__forkTubePause && window.__forkTubePause();")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    evalJs("window.__forkTubeSeekBy && window.__forkTubeSeekBy(-10);")
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    evalJs("window.__forkTubeSeekBy && window.__forkTubeSeekBy(10);")
                    return true
                }
            }

            // Spatial D-pad navigation for RuTube on Android TV (YouTube TV handles D-pad natively)
            val useSpatial = s.uiMode == UiMode.TV &&
                s.platform == VideoPlatform.RUTUBE &&
                s.tvSpatialNav &&
                !showTvMenu.value &&
                !showSearch.value &&
                fullscreenView.value == null
            if (useSpatial) {
                val handled = when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        evalJs("window.__forkTubeSpatialMove && window.__forkTubeSpatialMove('left');")
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        evalJs("window.__forkTubeSpatialMove && window.__forkTubeSpatialMove('right');")
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        evalJs("window.__forkTubeSpatialMove && window.__forkTubeSpatialMove('up');")
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        evalJs("window.__forkTubeSpatialMove && window.__forkTubeSpatialMove('down');")
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER -> {
                        evalJs("window.__forkTubeSpatialActivate && window.__forkTubeSpatialActivate();")
                        true
                    }
                    else -> false
                }
                if (handled) return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(
        ctx: Context,
        initialUrl: String,
        uiMode: UiMode,
        platform: VideoPlatform
    ): BackgroundAwareWebView {
        // Release previous WebView if recreating on mode/platform switch
        webView?.let { prev ->
            runCatching {
                prev.stopLoading()
                prev.removeJavascriptInterface("ForkTubeBridge")
                prev.destroy()
            }
        }
        activeSegments = emptyList()
        skippedSegmentIds.clear()
        currentVideoId.value = ""
        isPlaying.value = false

        val bgAllowed = uiMode == UiMode.PHONE && settingsStore.settings.value.backgroundPlayEnabled
        val spatial = uiMode == UiMode.TV && platform == VideoPlatform.RUTUBE && settingsStore.settings.value.tvSpatialNav

        return BackgroundAwareWebView(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            keepPlayingInBackground = bgAllowed
            setBackgroundColor(android.graphics.Color.parseColor("#0D0E10"))
            isFocusable = true
            isFocusableInTouchMode = true
            if (uiMode == UiMode.TV) requestFocus()

            val cookies = CookieManager.getInstance()
            cookies.setAcceptCookie(true)
            cookies.setAcceptThirdPartyCookies(this, true)

            settings.apply {
                if (defaultUserAgent.isEmpty()) defaultUserAgent = userAgentString
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                loadWithOverviewMode = true
                useWideViewPort = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = resolveUserAgent(platform, uiMode)
            }

            addJavascriptInterface(PlaybackBridge(), "ForkTubeBridge")

            webChromeClient = object : WebChromeClient() {
                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    if (view == null) return
                    if (fullscreenView.value != null) {
                        callback?.onCustomViewHidden()
                        return
                    }
                    fullscreenView.value = view
                    fullscreenCallback = callback
                    setSystemBarsHidden(true)
                }

                override fun onHideCustomView() {
                    exitFullscreen()
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val url = request?.url?.toString().orEmpty()
                    if (adBlock.shouldBlock(url, settingsStore.settings.value.adBlockEnabled)) {
                        return WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            200,
                            "OK",
                            emptyMap(),
                            ByteArrayInputStream(ByteArray(0))
                        )
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    AccountHelper.flush()
                    val s = settingsStore.settings.value
                    isSignedIn.value = AccountHelper.isSignedIn(s.platform)
                    view?.evaluateJavascript(
                        AdBlockEngine.buildInjectedScript(
                            adBlockEnabled = s.adBlockEnabled,
                            keepPlayingInBackground = s.uiMode == UiMode.PHONE && s.backgroundPlayEnabled,
                            playbackSpeed = s.playbackSpeed,
                            enableSpatialNav = s.uiMode == UiMode.TV && s.platform == VideoPlatform.RUTUBE && s.tvSpatialNav
                        ),
                        null
                    )
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return false
                    if (uri.scheme == "http" || uri.scheme == "https") return false
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    return true
                }
            }

            loadUrl(initialUrl)
            webView = this
        }
    }

    private fun resolveUserAgent(platform: VideoPlatform, uiMode: UiMode): String = when {
        platform == VideoPlatform.YOUTUBE && uiMode == UiMode.TV -> YT_TV_USER_AGENT
        platform == VideoPlatform.RUTUBE && uiMode == UiMode.TV -> DESKTOP_USER_AGENT
        else -> defaultUserAgent.replace("; wv", "")
    }

    private fun switchPlatform(target: VideoPlatform) {
        if (settingsStore.settings.value.platform == target) return
        settingsStore.update { it.copy(platform = target) }
        isSignedIn.value = AccountHelper.isSignedIn(target)
    }

    private fun switchUiMode(target: UiMode) {
        if (settingsStore.settings.value.uiMode == target) return
        settingsStore.update { it.copy(uiMode = target) }
    }

    private fun consumeInitialUrl(platform: VideoPlatform, uiMode: UiMode): String {
        val pending = pendingUrl.value
        if (!pending.isNullOrBlank()) {
            pendingUrl.value = null
            return PlatformRoutes.normalizeDeepLink(pending, uiMode)
        }
        return PlatformRoutes.home(platform, uiMode)
    }

    private fun handleDeepLink(intent: Intent?) {
        val data: Uri? = intent?.data
        if (intent?.action != Intent.ACTION_VIEW || data == null) return
        val raw = data.toString()
        val detected = PlatformRoutes.detectPlatform(raw) ?: return
        pendingUrl.value = raw
        if (settingsStore.settings.value.platform != detected) {
            settingsStore.update { it.copy(platform = detected) }
        }
    }

    private fun exitFullscreen() {
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
        fullscreenView.value = null
        if (settingsStore.settings.value.uiMode != UiMode.TV) {
            setSystemBarsHidden(false)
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

    private fun evalJs(script: String) {
        webView?.evaluateJavascript(script, null)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val s = settingsStore.settings.value
        if (s.uiMode == UiMode.PHONE && s.backgroundPlayEnabled && isPlaying.value && currentVideoId.value.isNotBlank()) {
            enterPip()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPipMode.value = isInPictureInPictureMode
    }

    private fun enterPip() {
        runCatching {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent)
        val pending = pendingUrl.value
        if (!pending.isNullOrBlank()) {
            val s = settingsStore.settings.value
            val normalized = PlatformRoutes.normalizeDeepLink(pending, s.uiMode)
            pendingUrl.value = null
            webView?.loadUrl(normalized)
        }
    }

    override fun onDestroy() {
        BackgroundPlaybackService.controlCallback = null
        if (!isPlaying.value || settingsStore.settings.value.uiMode == UiMode.TV) {
            BackgroundPlaybackService.stop(this)
        }
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    private inner class PlaybackBridge {
        @JavascriptInterface
        fun onPlaybackState(platformKey: String, videoId: String, title: String, playing: Boolean) {
            val cleanTitle = title.ifBlank { "ForkTube" }
            val changedVideo = videoId != currentVideoId.value
            val platform = if (platformKey == "rutube") VideoPlatform.RUTUBE else VideoPlatform.YOUTUBE

            currentVideoId.value = videoId
            currentTitle.value = cleanTitle
            isPlaying.value = playing

            if (changedVideo) {
                activeSegments = emptyList()
                skippedSegmentIds.clear()
                if (platform == VideoPlatform.YOUTUBE &&
                    videoId.isNotBlank() &&
                    settingsStore.settings.value.sponsorBlockEnabled
                ) {
                    lifecycleScope.launch {
                        activeSegments = sponsorBlock.fetchSegments(
                            videoId = videoId,
                            categories = settingsStore.sponsorCategories()
                        )
                    }
                }
            }

            val s = settingsStore.settings.value
            if (s.uiMode == UiMode.PHONE && s.backgroundPlayEnabled && videoId.isNotBlank()) {
                BackgroundPlaybackService.update(
                    context = this@MainActivity,
                    title = cleanTitle,
                    subtitle = "${platform.displayName} · Фоновое воспроизведение",
                    playing = playing
                )
            } else if (!playing || s.uiMode == UiMode.TV) {
                BackgroundPlaybackService.stop(this@MainActivity)
            }
        }

        @JavascriptInterface
        fun onProgress(platformKey: String, videoId: String, currentSec: Double) {
            if (platformKey != "youtube") return
            if (!settingsStore.settings.value.sponsorBlockEnabled || videoId != currentVideoId.value) return
            val match = activeSegments.firstOrNull { seg ->
                seg.uuid !in skippedSegmentIds && currentSec >= seg.startSec && currentSec < seg.endSec - 0.5
            } ?: return
            skippedSegmentIds += match.uuid
            runOnUiThread {
                evalJs("window.__forkTubeSeekTo && window.__forkTubeSeekTo(${match.endSec});")
            }
        }
    }

    companion object {
        private const val YT_TV_USER_AGENT =
            "Mozilla/5.0 (SMART-TV; Linux; Tizen 5.5) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/3.0 Chrome/69.0.3497.106 TV Safari/537.36"
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}
