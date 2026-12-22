package ru.forktube.tv

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.KeyEvent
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
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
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

/**
 * Android TV 10-foot Leanback client.
 * Loads YouTube's native TV interface (supports D-pad navigation and TV-code / Google account sign-in),
 * layered with AdBlock request/CSS filtering and SponsorBlock segment auto-skip.
 * Press MENU / INFO / SETTINGS on the remote (or click the corner shield) to toggle AdBlock & account options.
 */
class TvMainActivity : ComponentActivity() {
    private lateinit var settingsStore: SettingsStore
    private val adBlock = AdBlockEngine()
    private val sponsorBlock = SponsorBlockClient()

    private var webView: WebView? = null
    private val showOverlay = MutableStateFlow(false)
    private val isSignedIn = MutableStateFlow(false)
    private val currentVideoId = MutableStateFlow("")

    @Volatile private var activeSegments: List<SponsorSegment> = emptyList()
    private val skippedSegmentIds = HashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        settingsStore = SettingsStore(this)
        isSignedIn.value = AccountHelper.isSignedIn()

        setContent {
            val settings by settingsStore.settings.collectAsStateWithLifecycle()
            val blockedCount by adBlock.blockedCount.collectAsStateWithLifecycle()
            val overlayVisible by showOverlay.collectAsStateWithLifecycle()
            val signedIn by isSignedIn.collectAsStateWithLifecycle()

            LaunchedEffect(settings.adBlockEnabled) {
                webView?.evaluateJavascript(
                    AdBlockEngine.buildInjectedScript(
                        adBlockEnabled = settings.adBlockEnabled,
                        keepPlayingInBackground = false
                    ),
                    null
                )
            }

            BackHandler(enabled = true) {
                if (showOverlay.value) {
                    showOverlay.value = false
                } else {
                    val wv = webView
                    if (wv != null && wv.canGoBack()) {
                        wv.goBack()
                    } else {
                        showOverlay.value = true
                    }
                }
            }

            ForkTubeTheme {
                Box(Modifier.fillMaxSize().background(ForkTubeColors.Background)) {
                    AndroidView(
                        factory = { ctx -> createTvWebView(ctx) },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Compact focusable corner shield pill to open TV settings with remote or mouse.
                    Surface(
                        onClick = {
                            isSignedIn.value = AccountHelper.isSignedIn()
                            showOverlay.value = !showOverlay.value
                        },
                        shape = CircleShape,
                        color = ForkTubeColors.Surface.copy(alpha = 0.78f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(20.dp)
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Shield,
                                contentDescription = "Меню ForkTube TV",
                                tint = if (settings.adBlockEnabled) ForkTubeColors.Accent else ForkTubeColors.TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                if (blockedCount > 0) "AdBlock · $blockedCount" else "ForkTube",
                                color = ForkTubeColors.TextPrimary,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    if (overlayVisible) {
                        TvSettingsOverlay(
                            settings = settings,
                            blockedCount = blockedCount,
                            signedIn = signedIn,
                            onToggle = { updater -> settingsStore.update(updater) },
                            onOpenAccount = {
                                showOverlay.value = false
                                webView?.loadUrl(URL_TV_HOME)
                            },
                            onSignOut = {
                                AccountHelper.signOut {
                                    runOnUiThread {
                                        isSignedIn.value = false
                                        webView?.loadUrl(URL_TV_HOME)
                                    }
                                }
                                showOverlay.value = false
                            },
                            onReload = {
                                showOverlay.value = false
                                webView?.reload()
                            },
                            onExit = { finish() },
                            onClose = { showOverlay.value = false }
                        )
                    }
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_SETTINGS,
                KeyEvent.KEYCODE_INFO -> {
                    isSignedIn.value = AccountHelper.isSignedIn()
                    showOverlay.value = !showOverlay.value
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createTvWebView(ctx: android.content.Context): WebView {
        return WebView(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(android.graphics.Color.parseColor("#0E0D0E"))
            isFocusable = true
            isFocusableInTouchMode = true
            requestFocus()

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
                userAgentString = TV_USER_AGENT
            }

            addJavascriptInterface(TvBridge(), "ForkTubeBridge")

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
                    view?.evaluateJavascript(
                        AdBlockEngine.buildInjectedScript(
                            adBlockEnabled = settingsStore.settings.value.adBlockEnabled,
                            keepPlayingInBackground = false
                        ),
                        null
                    )
                }
            }

            loadUrl(URL_TV_HOME)
            webView = this
        }
    }

    override fun onDestroy() {
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    private inner class TvBridge {
        @JavascriptInterface
        fun onPlaybackState(videoId: String, title: String, playing: Boolean) {
            if (videoId == currentVideoId.value) return
            currentVideoId.value = videoId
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
        private const val URL_TV_HOME = "https://www.youtube.com/tv"
        private const val TV_USER_AGENT =
            "Mozilla/5.0 (SMART-TV; Linux; Tizen 5.5) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/3.0 Chrome/69.0.3497.106 TV Safari/537.36"
    }
}

@Composable
private fun TvSettingsOverlay(
    settings: ru.forktube.core.ForkTubeSettings,
    blockedCount: Long,
    signedIn: Boolean,
    onToggle: ((ru.forktube.core.ForkTubeSettings) -> ru.forktube.core.ForkTubeSettings) -> Unit,
    onOpenAccount: () -> Unit,
    onSignOut: () -> Unit,
    onReload: () -> Unit,
    onExit: () -> Unit,
    onClose: () -> Unit
) {
    Box(
        Modifier.fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(onClick = onClose),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = ForkTubeColors.Surface,
            modifier = Modifier
                .widthIn(min = 380.dp, max = 520.dp)
                .padding(24.dp)
                .clickable(enabled = false) {}
        ) {
            Column(
                Modifier.padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("ForkTube TV", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Аккаунт: ${if (signedIn) "Подключён" else "Войдите в разделе «Аккаунт» YouTube TV"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ForkTubeColors.TextSecondary
                )
                TvToggleRow("AdBlock ($blockedCount)", settings.adBlockEnabled) {
                    onToggle { s -> s.copy(adBlockEnabled = it) }
                }
                TvToggleRow("SponsorBlock", settings.sponsorBlockEnabled) {
                    onToggle { s -> s.copy(sponsorBlockEnabled = it) }
                }
                TvToggleRow("Пропуск саморекламы", settings.skipSelfPromo) {
                    onToggle { s -> s.copy(skipSelfPromo = it) }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onClose,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = ForkTubeColors.Accent, contentColor = Color.White),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Назад к видео")
                    }
                    OutlinedButton(onClick = onReload, shape = CircleShape) {
                        Text("Обновить")
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = if (signedIn) onSignOut else onOpenAccount,
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (signedIn) "Выйти из аккаунта" else "Войти на ТВ")
                    }
                    OutlinedButton(
                        onClick = onExit,
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Выход")
                    }
                }
            }
        }
    }
}

@Composable
private fun TvToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Surface(
        onClick = { onChange(!checked) },
        shape = RoundedCornerShape(14.dp),
        color = ForkTubeColors.Glass,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Box(
                Modifier.clip(CircleShape)
                    .background(if (checked) ForkTubeColors.Accent else ForkTubeColors.SurfaceElevated)
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(if (checked) "ВКЛ" else "ВЫКЛ", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
