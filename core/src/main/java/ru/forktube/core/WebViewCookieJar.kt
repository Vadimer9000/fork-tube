package ru.forktube.core

import android.webkit.CookieManager
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.security.MessageDigest

/**
 * Bridges Android WebView's CookieManager with OkHttp without ever logging token values.
 * Used exclusively for authenticated YouTube InnerTube and RuTube API requests.
 */
object WebViewCookieJar : CookieJar {
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        runCatching {
            val cm = CookieManager.getInstance()
            val urlStr = url.toString()
            cookies.forEach { cookie ->
                cm.setCookie(urlStr, cookie.toString())
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> = runCatching {
        val raw = CookieManager.getInstance().getCookie(url.toString()).orEmpty()
        if (raw.isBlank()) return@runCatching emptyList()
        raw.split(';').mapNotNull { part ->
            val trimmed = part.trim()
            if (trimmed.isEmpty()) return@mapNotNull null
            Cookie.parse(url, trimmed)
        }
    }.getOrDefault(emptyList())

    fun cookieValue(url: String, vararg names: String): String? = runCatching {
        val raw = CookieManager.getInstance().getCookie(url).orEmpty()
        if (raw.isBlank()) return@runCatching null
        val targetSet = names.map { it.lowercase() }.toSet()
        raw.split(';')
            .map { it.trim() }
            .firstOrNull { pair ->
                pair.substringBefore('=').trim().lowercase() in targetSet &&
                    pair.substringAfter('=', "").trim().isNotEmpty()
            }
            ?.substringAfter('=', "")
            ?.trim()
    }.getOrNull()

    /** Computes YouTube SAPISIDHASH Authorization header locally from the user's WebView cookie. */
    fun computeSapiSidHash(origin: String = "https://www.youtube.com"): String? {
        val sapisid = cookieValue("https://www.youtube.com", "SAPISID", "__Secure-3PAPISID", "__Secure-1PAPISID")
            ?: cookieValue("https://m.youtube.com", "SAPISID", "__Secure-3PAPISID")
            ?: return null
        val ts = System.currentTimeMillis() / 1000L
        val payload = "$ts $sapisid $origin"
        val hash = sha1Hex(payload)
        return "SAPISIDHASH ${ts}_${hash}"
    }

    private fun sha1Hex(input: String): String {
        val md = MessageDigest.getInstance("SHA-1")
        val bytes = md.digest(input.toByteArray(Charsets.UTF_8))
        return buildString(bytes.size * 2) {
            for (b in bytes) {
                val i = b.toInt() and 0xFF
                append(HEX[i ushr 4])
                append(HEX[i and 0x0F])
            }
        }
    }

    private const val HEX = "0123456789abcdef"
}
