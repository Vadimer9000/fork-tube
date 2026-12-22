package ru.forktube.core

import android.webkit.CookieManager
import android.webkit.WebStorage

/** Checks YouTube session presence using cookies locally without ever logging token values. */
object AccountHelper {
    private val authCookieNames = setOf("SAPISID", "__Secure-3PAPISID", "SID")
    private val domains = listOf("https://www.youtube.com", "https://m.youtube.com", "https://youtube.com")

    fun isSignedIn(): Boolean = runCatching {
        val manager = CookieManager.getInstance()
        domains.any { domain ->
            val raw = manager.getCookie(domain).orEmpty()
            raw.split(';').any { pair ->
                val name = pair.substringBefore('=').trim()
                val value = pair.substringAfter('=', "").trim()
                name in authCookieNames && value.isNotEmpty()
            }
        }
    }.getOrDefault(false)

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
