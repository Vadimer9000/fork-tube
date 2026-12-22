package ru.forktube.phone

import android.Manifest
import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.ViewGroup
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import ru.forktube.core.AccountHelper
import ru.forktube.core.AdBlockEngine
import ru.forktube.core.ForkTubeColors
import ru.forktube.core.ForkTubeTheme
import ru.forktube.core.SettingsStore
import ru.forktube.core.SponsorBlockClient
import ru.forktube.core.SponsorSegment
import java.io.ByteArrayInputStream

class MainActivity : ComponentActivity() {
    private lateinit var settingsStore: SettingsStore
    private val adBlock = AdBlockEngine()
    private val sponsorBlock = SponsorBlockClient()

    private var webView: BackgroundAwareWebView? = null
    private val currentVideoId = MutableStateFlow("")
    private val currentTitle = MutableStateFlow("ForkTube")
    private val isPlaying = MutableStateFlow(false)
    private val isSignedIn = MutableStateFlow(false)
    private val inPipMode = MutableStateFlow(false)

    @Volatile private var activeSegments: List<SponsorSegment> = emptyList()
    private val skippedSegmentIds = HashSet<String>()

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional permission */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settingsStore = SettingsStore(this)
        isSignedIn.value = AccountHelper.isSignedIn()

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

        BackgroundPlaybackService.controlCallback = { action ->
            runOnUiThread {
                when (action) {
                    BackgroundPlaybackService.ControlAction.PLAY -> {
                        webView?.evaluateJavascript("window.__forkTubePlay && window.__forkTubePlay();", null)
                    }
                    BackgroundPlaybackService.ControlAction.PAUSE -> {
                        webView?.evaluateJavascript("window.__forkTubePause && window.__forkTubePause();", null)
                    }
                    BackgroundPlaybackService.ControlAction.STOP -> {
                        webView?.evaluateJavascript("window.__forkTubePause && window.__forkTubePause();", null)
                        isPlaying.value = false
                    }
                }
            }
        }

        val initialUrl = extractInitialUrl(intent)

        setContent {
            val settings by settingsStore.settings.collectAsStateWithLifecycle()
            val blockedCount by adBlock.blockedCount.collectAsStateWithLifecycle()
            val signedIn by isSignedIn.collectAsStateWithLifecycle()
            val pip by inPipMode.collectAsStateWithLifecycle()
            val playing by isPlaying.collectAsStateWithLifecycle()
            val videoId by currentVideoId.collectAsStateWithLifecycle()
            var showSheet by remember { mutableStateOf(false) }

            LaunchedEffect(settings.adBlockEnabled, settings.backgroundPlayEnabled) {
                webView?.keepPlayingInBackground = settings.backgroundPlayEnabled
                webView?.evaluateJavascript(
                    AdBlockEngine.buildInjectedScript(
                        adBlockEnabled = settings.adBlockEnabled,
                        keepPlayingInBackground = settings.backgroundPlayEnabled
                    ),
                    null
                )
                if (!settings.backgroundPlayEnabled) {
                    BackgroundPlaybackService.stop(this@MainActivity)
                }
            }

            BackHandler(enabled = true) {
                val wv = webView
                if (wv != null && wv.canGoBack()) wv.goBack() else finish()
            }

            ForkTubeTheme {
                Box(
                    Modifier.fillMaxSize()
                        .background(ForkTubeColors.Background)
                        .then(if (pip) Modifier else Modifier.statusBarsPadding())
                ) {
                    Column(Modifier.fillMaxSize()) {
                        AndroidView(
                            factory = { ctx -> createWebView(ctx, initialUrl) },
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        )

                        if (!pip) {
                            PhoneBottomBar(
                                adBlockActive = settings.adBlockEnabled,
                                blockedCount = blockedCount,
                                onHome = { webView?.loadUrl(URL_HOME) },
                                onSubscriptions = { webView?.loadUrl(URL_SUBS) },
                                onSearch = { webView?.loadUrl(URL_SEARCH) },
                                onSettings = {
                                    isSignedIn.value = AccountHelper.isSignedIn()
                                    showSheet = true
                                }
                            )
                        }
                    }

                    if (showSheet) {
                        SettingsSheet(
                            settings = settings,
                            blockedCount = blockedCount,
                            signedIn = signedIn,
                            canPip = playing && videoId.isNotBlank(),
                            onToggle = { updater -> settingsStore.update(updater) },
                            onSignIn = {
                                showSheet = false
                                webView?.loadUrl(URL_SIGN_IN)
                            },
                            onSignOut = {
                                AccountHelper.signOut {
                                    runOnUiThread {
                                        isSignedIn.value = false
                                        webView?.loadUrl(URL_HOME)
                                    }
                                }
                                showSheet = false
                            },
                            onPip = {
                                showSheet = false
                                enterPip()
                            },
                            onDismiss = { showSheet = false }
                        )
                    }
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(ctx: android.content.Context, initialUrl: String): BackgroundAwareWebView {
        return BackgroundAwareWebView(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            keepPlayingInBackground = settingsStore.settings.value.backgroundPlayEnabled
            setBackgroundColor(android.graphics.Color.parseColor("#0E0D0E"))

            val cookies = CookieManager.getInstance()
            cookies.setAcceptCookie(true)
            cookies.setAcceptThirdPartyCookies(this, true)

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                loadWithOverviewMode = true
                useWideViewPort = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = userAgentString.replace("; wv", "")
            }

            addJavascriptInterface(PlaybackBridge(), "ForkTubeBridge")

            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val url = request?.url?.toString().orEmpty()
                    if (adBlock.shouldBlock(url, settingsStore.settings.value.adBlockEnabled)) {
                        return WebResourceResponse("text/plain", "utf-8", 200, "OK", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    AccountHelper.flush()
                    isSignedIn.value = AccountHelper.isSignedIn()
                    val s = settingsStore.settings.value
                    view?.evaluateJavascript(
                        AdBlockEngine.buildInjectedScript(
                            adBlockEnabled = s.adBlockEnabled,
                            keepPlayingInBackground = s.backgroundPlayEnabled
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

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (isPlaying.value && currentVideoId.value.isNotBlank() && settingsStore.settings.value.backgroundPlayEnabled) {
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
        val url = extractInitialUrl(intent)
        if (url != URL_HOME) webView?.loadUrl(url)
    }

    override fun onDestroy() {
        BackgroundPlaybackService.controlCallback = null
        if (!isPlaying.value) BackgroundPlaybackService.stop(this)
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    private fun extractInitialUrl(intent: Intent?): String {
        val data: Uri? = intent?.data
        return if (intent?.action == Intent.ACTION_VIEW && data != null) {
            data.toString().replace("www.youtube.com", "m.youtube.com")
        } else URL_HOME
    }

    private inner class PlaybackBridge {
        @JavascriptInterface
        fun onPlaybackState(videoId: String, title: String, playing: Boolean) {
            val cleanTitle = title.ifBlank { "ForkTube" }
            val changedVideo = videoId != currentVideoId.value
            currentVideoId.value = videoId
            currentTitle.value = cleanTitle
            isPlaying.value = playing

            if (changedVideo) {
                activeSegments = emptyList()
                skippedSegmentIds.clear()
                if (videoId.isNotBlank() && settingsStore.settings.value.sponsorBlockEnabled) {
                    lifecycleScope.launch {
                        activeSegments = sponsorBlock.fetchSegments(
                            videoId = videoId,
                            categories = settingsStore.sponsorCategories()
                        )
                    }
                }
            }

            if (settingsStore.settings.value.backgroundPlayEnabled && videoId.isNotBlank()) {
                BackgroundPlaybackService.update(this@MainActivity, cleanTitle, playing)
            } else if (!playing) {
                BackgroundPlaybackService.stop(this@MainActivity)
            }
        }

        @JavascriptInterface
        fun onProgress(videoId: String, currentSec: Double) {
            if (!settingsStore.settings.value.sponsorBlockEnabled || videoId != currentVideoId.value) return
            val match = activeSegments.firstOrNull { seg ->
                seg.uuid !in skippedSegmentIds && currentSec >= seg.startSec && currentSec < seg.endSec - 0.5
            } ?: return
            skippedSegmentIds += match.uuid
            runOnUiThread {
                webView?.evaluateJavascript(
                    "window.__forkTubeSeekTo && window.__forkTubeSeekTo(${match.endSec});",
                    null
                )
            }
        }
    }

    companion object {
        private const val URL_HOME = "https://m.youtube.com/"
        private const val URL_SUBS = "https://m.youtube.com/feed/subscriptions"
        private const val URL_SEARCH = "https://m.youtube.com/results?search_query="
        private const val URL_SIGN_IN =
            "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F"
    }
}

@Composable
private fun PhoneBottomBar(
    adBlockActive: Boolean,
    blockedCount: Long,
    onHome: () -> Unit,
    onSubscriptions: () -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ForkTubeColors.Surface)
            .navigationBarsPadding()
            .height(58.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        BarButton(Icons.Rounded.Home, "Главная", onClick = onHome)
        BarButton(Icons.Rounded.Subscriptions, "Подписки", onClick = onSubscriptions)
        BarButton(Icons.Rounded.Search, "Поиск", onClick = onSearch)
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(if (adBlockActive) ForkTubeColors.AccentSoft else ForkTubeColors.Glass)
                .clickable(onClick = onSettings)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(
                    Icons.Rounded.Shield,
                    contentDescription = "AdBlock и настройки",
                    tint = if (adBlockActive) ForkTubeColors.Accent else ForkTubeColors.TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
                if (blockedCount > 0) {
                    Text(
                        blockedCount.toString(),
                        color = ForkTubeColors.TextPrimary,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun BarButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, contentDescription = description, tint = ForkTubeColors.TextSecondary, modifier = Modifier.size(24.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(
    settings: ru.forktube.core.ForkTubeSettings,
    blockedCount: Long,
    signedIn: Boolean,
    canPip: Boolean,
    onToggle: ((ru.forktube.core.ForkTubeSettings) -> ru.forktube.core.ForkTubeSettings) -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onPip: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ForkTubeColors.Surface,
        contentColor = ForkTubeColors.TextPrimary
    ) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("ForkTube", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

            Surface(shape = RoundedCornerShape(18.dp), color = ForkTubeColors.Glass) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.AccountCircle, null, tint = if (signedIn) ForkTubeColors.Accent else ForkTubeColors.TextSecondary, modifier = Modifier.size(34.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(if (signedIn) "Аккаунт подключён" else "Гостевой режим", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (signedIn) "Сессия YouTube сохранена локально" else "Войдите для подписок и истории",
                            style = MaterialTheme.typography.bodySmall,
                            color = ForkTubeColors.TextSecondary
                        )
                    }
                    Button(
                        onClick = if (signedIn) onSignOut else onSignIn,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (signedIn) ForkTubeColors.SurfaceElevated else ForkTubeColors.Accent,
                            contentColor = Color.White
                        )
                    ) {
                        Text(if (signedIn) "Выйти" else "Войти")
                    }
                }
            }

            if (canPip) {
                Surface(
                    onClick = onPip,
                    shape = CircleShape,
                    color = ForkTubeColors.AccentSoft
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.PictureInPictureAlt, null, tint = ForkTubeColors.Accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Открыть в окне (PiP)", color = ForkTubeColors.TextPrimary, fontWeight = FontWeight.Medium)
                    }
                }
            }

            Surface(shape = RoundedCornerShape(18.dp), color = ForkTubeColors.Glass) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    ToggleRow("AdBlock", "Заблокировано запросов: $blockedCount", settings.adBlockEnabled) {
                        onToggle { s -> s.copy(adBlockEnabled = it) }
                    }
                    ToggleRow("Фоновое воспроизведение", "Продолжать аудио при выключенном экране", settings.backgroundPlayEnabled) {
                        onToggle { s -> s.copy(backgroundPlayEnabled = it) }
                    }
                    ToggleRow("SponsorBlock", "Автопропуск спонсорских вставок", settings.sponsorBlockEnabled) {
                        onToggle { s -> s.copy(sponsorBlockEnabled = it) }
                    }
                    if (settings.sponsorBlockEnabled) {
                        ToggleRow("Самореклама", null, settings.skipSelfPromo) {
                            onToggle { s -> s.copy(skipSelfPromo = it) }
                        }
                        ToggleRow("Интро", null, settings.skipIntro) {
                            onToggle { s -> s.copy(skipIntro = it) }
                        }
                        ToggleRow("Аутро", null, settings.skipOutro) {
                            onToggle { s -> s.copy(skipOutro = it) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ForkTubeColors.TextSecondary)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = ForkTubeColors.Accent
            )
        )
    }
}
