package ru.forktube.app

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import ru.forktube.core.AccountHelper
import ru.forktube.core.AdBlockEngine
import ru.forktube.core.ForkTubeColors
import ru.forktube.core.LocalPlatformAccent
import ru.forktube.core.PlatformRoutes
import ru.forktube.core.VideoPlatform

/**
 * Dedicated one-time Sign-In modal strictly for Google/YouTube or RuTube authentication.
 * Captures session cookies into Android CookieManager so native InnerTube/RuTube OkHttp
 * clients can fetch real subscriptions, history, and account profiles.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AuthDialog(
    platform: VideoPlatform,
    onAuthenticated: () -> Unit,
    onDismiss: () -> Unit
) {
    val accent = LocalPlatformAccent.current
    var detectedSignedIn by remember { mutableStateOf(AccountHelper.isSignedIn(platform)) }
    val loginUrl = remember(platform) {
        when (platform) {
            VideoPlatform.YOUTUBE -> PlatformRoutes.YT_PHONE_SIGN_IN
            VideoPlatform.RUTUBE -> "https://rutube.ru/"
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ForkTubeColors.Background)
            .systemBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = ForkTubeColors.Surface,
                border = BorderStroke(1.dp, ForkTubeColors.BorderSubtle)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, "Закрыть", tint = ForkTubeColors.TextSecondary)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Вход в ${platform.displayName}",
                            style = MaterialTheme.typography.titleMedium,
                            color = ForkTubeColors.TextPrimary
                        )
                        Text(
                            text = if (detectedSignedIn) "Сессия обнаружена — нажмите «Готово»" else "Войдите в аккаунт для подписок и истории",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (detectedSignedIn) accent else ForkTubeColors.TextSecondary
                        )
                    }
                    Button(
                        onClick = {
                            AccountHelper.flush()
                            onAuthenticated()
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (detectedSignedIn) accent else ForkTubeColors.SurfaceElevated,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Rounded.Check, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Готово")
                    }
                }
            }

            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.parseColor("#0D0E10"))
                        val cookies = CookieManager.getInstance()
                        cookies.setAcceptCookie(true)
                        cookies.setAcceptThirdPartyCookies(this, true)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            userAgentString = userAgentString.replace("; wv", "")
                        }
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                AccountHelper.flush()
                                detectedSignedIn = AccountHelper.isSignedIn(platform)
                            }
                        }
                        loadUrl(loginUrl)
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
        }
    }
}

/**
 * Fallback player used only when the user explicitly taps "Открыть в веб-плеере"
 * for a video whose direct stream is DRM/age-gated/cipher-restricted.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun FallbackWebPlayerDialog(
    title: String,
    url: String,
    onDismiss: () -> Unit
) {
    val adBlock = remember { AdBlockEngine() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .systemBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(color = ForkTubeColors.Surface) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, "Закрыть", tint = ForkTubeColors.TextPrimary)
                    }
                    Text(
                        text = title.ifBlank { "Резервный плеер" },
                        style = MaterialTheme.typography.titleMedium,
                        color = ForkTubeColors.TextPrimary,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.BLACK)
                        val cookies = CookieManager.getInstance()
                        cookies.setAcceptCookie(true)
                        cookies.setAcceptThirdPartyCookies(this, true)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            userAgentString = userAgentString.replace("; wv", "")
                        }
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, pageUrl: String?) {
                                super.onPageFinished(view, pageUrl)
                                view?.evaluateJavascript(
                                    AdBlockEngine.buildInjectedScript(
                                        adBlockEnabled = true,
                                        keepPlayingInBackground = true
                                    ),
                                    null
                                )
                            }
                        }
                        loadUrl(url)
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
        }
    }
}
