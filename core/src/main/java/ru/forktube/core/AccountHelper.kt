package ru.forktube.core

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage

/** Checks YouTube / RuTube session presence locally via cookies/token without logging values. */
object AccountHelper {
    private val ytAuthCookies = setOf("SAPISID", "__Secure-3PAPISID", "__Secure-1PAPISID", "SID")
    private val ytDomains = listOf(
        "https://www.youtube.com",
        "https://m.youtube.com",
        "https://youtube.com"
    )

    private val rtAuthCookies = setOf(
        "sessionid",
        "rt_session",
        "access_token",
        "jwt",
        "user_id",
        "uid",
        "authorization",
        "sso_auth_status"
    )
    private val rtDomains = listOf("https://rutube.ru", "https://www.rutube.ru")

    fun isSignedIn(platform: VideoPlatform = VideoPlatform.YOUTUBE): Boolean = runCatching {
        val manager = CookieManager.getInstance()
        when (platform) {
            VideoPlatform.YOUTUBE -> hasAnyCookie(manager, ytDomains, ytAuthCookies)
            VideoPlatform.RUTUBE -> {
                if (WebViewCookieJar.getRuTubeBearerToken().isNotBlank()) return@runCatching true
                val sso = WebViewCookieJar.cookieValue("https://rutube.ru", "sso_auth_status")
                if (sso == "1" || sso.equals("true", ignoreCase = true)) return@runCatching true
                hasAnyCookie(manager, rtDomains, rtAuthCookies - "sso_auth_status")
            }
        }
    }.getOrDefault(false)

    private fun hasAnyCookie(
        manager: CookieManager,
        domains: List<String>,
        names: Set<String>
    ): Boolean = domains.any { domain ->
        val raw = manager.getCookie(domain).orEmpty()
        raw.split(';').any { pair ->
            val name = pair.substringBefore('=').trim().lowercase()
            val value = pair.substringAfter('=', "").trim()
            names.any { it.equals(name, ignoreCase = true) } && value.isNotEmpty()
        }
    }

    fun buildYouTubeAuthHeader(origin: String = "https://www.youtube.com"): String? =
        WebViewCookieJar.computeYouTubeAuthHeader(origin)

    fun flush() {
        runCatching { CookieManager.getInstance().flush() }
    }

    fun signOut(context: Context? = null, onDone: () -> Unit = {}) {
        runCatching {
            if (context != null) WebViewCookieJar.clearRuTubeBearerToken(context)
            val manager = CookieManager.getInstance()
            manager.removeAllCookies {
                manager.flush()
                WebStorage.getInstance().deleteAllData()
                onDone()
            }
        }.onFailure { onDone() }
    }
}
