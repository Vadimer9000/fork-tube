package ru.forktube.core

import android.webkit.CookieManager
import android.webkit.WebStorage

/** Checks YouTube / RuTube session presence locally via cookies without ever logging values. */
object AccountHelper {
    private val ytAuthCookies = setOf("SAPISID", "__Secure-3PAPISID", "SID")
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
        "authorization"
    )
    private val rtDomains = listOf("https://rutube.ru", "https://www.rutube.ru")

    fun isSignedIn(platform: VideoPlatform = VideoPlatform.YOUTUBE): Boolean = runCatching {
        val manager = CookieManager.getInstance()
        when (platform) {
            VideoPlatform.YOUTUBE -> hasAnyCookie(manager, ytDomains, ytAuthCookies)
            VideoPlatform.RUTUBE -> hasAnyCookie(manager, rtDomains, rtAuthCookies)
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
        WebViewCookieJar.computeSapiSidHash(origin)

    fun flush() {
        runCatching { CookieManager.getInstance().flush() }
    }

    fun signOut(onDone: () -> Unit = {}) {
        runCatching {
            val manager = CookieManager.getInstance()
            manager.removeAllCookies {
                manager.flush()
                WebStorage.getInstance().deleteAllData()
                onDone()
            }
        }.onFailure { onDone() }
    }
}
