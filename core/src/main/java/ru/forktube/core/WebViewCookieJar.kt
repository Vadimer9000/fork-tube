package ru.forktube.core

import android.content.Context
import android.webkit.CookieManager
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.security.MessageDigest

/**
 * Bridges Android WebView's CookieManager with OkHttp without ever logging token values.
 * Also supports storing optional SPA auth tokens (e.g. RuTube localStorage Bearer token)
 * and computing YouTube multi-scheme SAPISIDHASH authorization headers.
 */
object WebViewCookieJar : CookieJar {
    private const val PREFS_NAME = "fork_tube_session_meta"
    private const val KEY_RT_TOKEN = "rt_bearer_token"

    @Volatile
    private var ruTubeBearerToken: String = ""

    fun init(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        ruTubeBearerToken = prefs.getString(KEY_RT_TOKEN, "").orEmpty()
    }

    fun setRuTubeBearerToken(context: Context, token: String) {
        val clean = token.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
        ruTubeBearerToken = clean
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RT_TOKEN, clean)
            .apply()
    }

    fun getRuTubeBearerToken(): String = ruTubeBearerToken

    fun clearRuTubeBearerToken(context: Context) {
        ruTubeBearerToken = ""
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_RT_TOKEN)
            .apply()
    }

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

    /**
     * Merges raw CookieManager strings from multiple subdomains so no `__Secure-*` or quoted
     * cookie is dropped by OkHttp's Cookie.parse(). Never logged.
     */
    fun getMergedCookieHeader(vararg urls: String): String = runCatching {
        val cm = CookieManager.getInstance()
        val map = LinkedHashMap<String, String>()
        for (url in urls) {
            val raw = cm.getCookie(url).orEmpty()
            if (raw.isBlank()) continue
            for (pair in raw.split(';')) {
                val trimmed = pair.trim()
                val eq = trimmed.indexOf('=')
                if (eq <= 0) continue
                val name = trimmed.substring(0, eq).trim()
                val value = trimmed.substring(eq + 1).trim()
                if (name.isNotEmpty() && value.isNotEmpty()) {
                    map[name] = value
                }
            }
        }
        map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }.getOrDefault("")

    /** Exports cookies for a platform to send over LAN QR pairing to the user's own TV. */
    fun exportPlatformCookies(platform: VideoPlatform): List<String> = runCatching {
        val cm = CookieManager.getInstance()
        val domains = when (platform) {
            VideoPlatform.YOUTUBE -> listOf("https://www.youtube.com", "https://m.youtube.com", "https://youtube.com")
            VideoPlatform.RUTUBE -> listOf("https://rutube.ru", "https://www.rutube.ru")
        }
        val map = LinkedHashMap<String, String>()
        for (domain in domains) {
            val raw = cm.getCookie(domain).orEmpty()
            for (pair in raw.split(';')) {
                val trimmed = pair.trim()
                val eq = trimmed.indexOf('=')
                if (eq <= 0) continue
                val name = trimmed.substring(0, eq).trim()
                val value = trimmed.substring(eq + 1).trim()
                if (name.isNotEmpty() && value.isNotEmpty()) {
                    map[name] = value
                }
            }
        }
        map.entries.map { "${it.key}=${it.value}" }
    }.getOrDefault(emptyList())

    /** Imports cookies received via LAN QR pairing into Android CookieManager. */
    fun importPlatformCookies(platform: VideoPlatform, cookies: List<String>) {
        runCatching {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            val targets = when (platform) {
                VideoPlatform.YOUTUBE -> listOf("https://www.youtube.com", "https://m.youtube.com")
                VideoPlatform.RUTUBE -> listOf("https://rutube.ru", "https://www.rutube.ru")
            }
            for (domain in targets) {
                val hostAttr = when {
                    "youtube.com" in domain -> "Domain=.youtube.com; Path=/; Secure"
                    else -> "Domain=.rutube.ru; Path=/; Secure"
                }
                for (pair in cookies) {
                    val clean = pair.trim()
                    if (!clean.contains('=')) continue
                    cm.setCookie(domain, "$clean; $hostAttr")
                }
            }
            cm.flush()
        }
    }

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

    /**
     * Computes YouTube multi-scheme Authorization header (SAPISIDHASH + 1P + 3P when available),
     * required by modern YouTube WEB InnerTube for FEsubscriptions / FEhistory / FEwhat_to_watch.
     */
    fun computeYouTubeAuthHeader(origin: String = "https://www.youtube.com"): String? {
        val ts = System.currentTimeMillis() / 1000L
        val sapisid = cookieValue("https://www.youtube.com", "SAPISID")
            ?: cookieValue("https://m.youtube.com", "SAPISID")
            ?: cookieValue("https://www.youtube.com", "__Secure-3PAPISID")
        val p1 = cookieValue("https://www.youtube.com", "__Secure-1PAPISID")
            ?: cookieValue("https://m.youtube.com", "__Secure-1PAPISID")
        val p3 = cookieValue("https://www.youtube.com", "__Secure-3PAPISID")
            ?: cookieValue("https://m.youtube.com", "__Secure-3PAPISID")

        val schemes = mutableListOf<String>()
        if (!sapisid.isNullOrBlank()) {
            schemes += "SAPISIDHASH ${ts}_${sha1Hex("$ts $sapisid $origin")}"
        }
        if (!p1.isNullOrBlank()) {
            schemes += "SAPISID1PHASH ${ts}_${sha1Hex("$ts $p1 $origin")}"
        }
        if (!p3.isNullOrBlank()) {
            schemes += "SAPISID3PHASH ${ts}_${sha1Hex("$ts $p3 $origin")}"
        }
        return if (schemes.isEmpty()) null else schemes.joinToString(" ")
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
