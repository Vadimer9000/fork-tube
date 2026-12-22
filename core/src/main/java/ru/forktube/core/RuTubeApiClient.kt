package ru.forktube.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Native RuTube JSON API + HLS (.m3u8) stream client.
 * Sends merged WebView cookies, CSRF token, and optional Bearer token for
 * personalized recommendations, subscriptions, watch history, and profile.
 */
class RuTubeApiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()
) {
    suspend fun fetchHome(page: Int = 1): ApiResult<List<VideoItem>> = withContext(Dispatchers.IO) {
        val urls = buildList {
            if (AccountHelper.isSignedIn(VideoPlatform.RUTUBE)) {
                add("https://rutube.ru/api/feeds/recommendations/?page=$page&format=json")
            }
            add("https://rutube.ru/api/metainfo/top/?page=$page&format=json")
            add("https://rutube.ru/api/video/curated/?page=$page&format=json")
            add("https://rutube.ru/api/search/video/?query=%D0%BD%D0%BE%D0%B2%D0%BE%D1%81%D1%82%D0%B8&ordering=-hits&page=$page&format=json")
        }
        var lastError = "Не удалось загрузить ленту RuTube"
        for (url in urls) {
            val res = getJson(url)
            if (res is ApiResult.Success) {
                val items = parseRuTubeVideoList(res.data)
                if (items.isNotEmpty()) return@withContext ApiResult.Success(items)
            } else if (res is ApiResult.Error) {
                lastError = res.message
            }
        }
        ApiResult.Error(lastError)
    }

    suspend fun fetchSubscriptions(page: Int = 1): ApiResult<List<VideoItem>> = withContext(Dispatchers.IO) {
        if (!AccountHelper.isSignedIn(VideoPlatform.RUTUBE)) {
            return@withContext ApiResult.Success(emptyList())
        }
        val urls = listOf(
            "https://rutube.ru/api/subscription/video/?page=$page&format=json",
            "https://rutube.ru/api/feeds/subscriptions/?page=$page&format=json",
            "https://rutube.ru/api/my/subscriptions/videos/?page=$page&format=json"
        )
        var lastError: ApiResult.Error? = null
        for (url in urls) {
            val res = getJson(url)
            if (res is ApiResult.Success) {
                val items = parseRuTubeVideoList(res.data)
                if (items.isNotEmpty()) return@withContext ApiResult.Success(items)
            } else if (res is ApiResult.Error) {
                lastError = res
            }
        }
        lastError ?: ApiResult.Success(emptyList())
    }

    suspend fun fetchAccountHistory(page: Int = 1): ApiResult<List<VideoItem>> = withContext(Dispatchers.IO) {
        if (!AccountHelper.isSignedIn(VideoPlatform.RUTUBE)) {
            return@withContext ApiResult.Success(emptyList())
        }
        val urls = listOf(
            "https://rutube.ru/api/video/history/?page=$page&format=json",
            "https://rutube.ru/api/history/?page=$page&format=json",
            "https://rutube.ru/api/user/history/?page=$page&format=json"
        )
        for (url in urls) {
            val res = getJson(url)
            if (res is ApiResult.Success) {
                val items = parseRuTubeVideoList(res.data)
                if (items.isNotEmpty()) return@withContext ApiResult.Success(items)
            }
        }
        ApiResult.Success(emptyList())
    }

    suspend fun search(query: String, page: Int = 1): ApiResult<List<VideoItem>> = withContext(Dispatchers.IO) {
        val encoded = runCatching { URLEncoder.encode(query.trim(), "UTF-8") }.getOrDefault(query.trim())
        when (val res = getJson("https://rutube.ru/api/search/video/?query=$encoded&page=$page&format=json")) {
            is ApiResult.Success -> ApiResult.Success(parseRuTubeVideoList(res.data))
            is ApiResult.Error -> res
        }
    }

    suspend fun fetchChannel(channelId: String, page: Int = 1): ApiResult<ChannelDetails> = withContext(Dispatchers.IO) {
        when (val res = getJson("https://rutube.ru/api/video/person/$channelId/?page=$page&format=json")) {
            is ApiResult.Success -> {
                val videos = parseRuTubeVideoList(res.data)
                val firstAuthor = videos.firstOrNull()
                ApiResult.Success(
                    ChannelDetails(
                        id = channelId,
                        platform = VideoPlatform.RUTUBE,
                        name = firstAuthor?.channelName?.ifBlank { "Канал $channelId" } ?: "Канал $channelId",
                        avatarUrl = firstAuthor?.channelAvatarUrl.orEmpty(),
                        videos = videos
                    )
                )
            }
            is ApiResult.Error -> res
        }
    }

    suspend fun fetchAccountProfile(): AccountProfile = withContext(Dispatchers.IO) {
        if (!AccountHelper.isSignedIn(VideoPlatform.RUTUBE)) return@withContext AccountProfile(signedIn = false)
        for (url in listOf(
            "https://rutube.ru/api/accounts/visitor/?format=json",
            "https://rutube.ru/api/profile/user/?format=json"
        )) {
            val res = getJson(url)
            if (res is ApiResult.Success) {
                val obj = res.data
                val name = obj.optString("name")
                    .ifBlank { obj.optString("username") }
                    .ifBlank { obj.optString("email") }
                val avatar = obj.optString("avatar_url")
                    .ifBlank { obj.optJSONObject("avatar")?.optString("url").orEmpty() }
                if (name.isNotBlank() || obj.optLong("id", 0L) > 0L) {
                    return@withContext AccountProfile(
                        signedIn = true,
                        displayName = name.ifBlank { "RuTube аккаунт" },
                        subtitle = "Сессия активна",
                        avatarUrl = avatar
                    )
                }
            }
        }
        AccountProfile(signedIn = true, displayName = "RuTube аккаунт", subtitle = "Сессия активна")
    }

    suspend fun fetchVideoDetails(videoId: String): ApiResult<VideoDetails> = withContext(Dispatchers.IO) {
        val fallbackWebUrl = "https://rutube.ru/video/$videoId/"
        val metaRes = getJson("https://rutube.ru/api/video/$videoId/?format=json")
        val optionsRes = getJson("https://rutube.ru/api/play/options/$videoId/?format=json&no_404=true&referer=https://rutube.ru/")
        val similarRes = getJson("https://rutube.ru/api/video/$videoId/similar/?format=json")

        val meta = (metaRes as? ApiResult.Success)?.data
        val opts = (optionsRes as? ApiResult.Success)?.data
        val qualities = opts?.let { parseRuTubePlayOptions(it) }.orEmpty()

        if (meta == null && qualities.isEmpty()) {
            val errMsg = (optionsRes as? ApiResult.Error)?.message
                ?: (metaRes as? ApiResult.Error)?.message
                ?: "Не удалось загрузить видео RuTube"
            return@withContext ApiResult.Error(errMsg)
        }

        val author = meta?.optJSONObject("author") ?: opts?.optJSONObject("author")
        val durationSec = meta?.optLong("duration", 0L)
            ?: opts?.optLong("duration", 0L)?.div(1000L)
            ?: 0L
        val hits = meta?.optLong("hits", 0L) ?: 0L
        val isLive = meta?.optBoolean("is_livestream", false) == true || opts?.optBoolean("live_streams", false) == true
        val title = meta?.optString("title").orEmpty()
            .ifBlank { opts?.optString("title").orEmpty() }
            .ifBlank { "Видео RuTube" }
        val thumb = meta?.optString("thumbnail_url").orEmpty()
            .ifBlank { opts?.optString("thumbnail_url").orEmpty() }
        val related = (similarRes as? ApiResult.Success)?.data?.let { parseRuTubeVideoList(it) }.orEmpty()
            .filter { it.id != videoId }
            .take(24)

        val item = VideoItem(
            id = videoId,
            platform = VideoPlatform.RUTUBE,
            title = title,
            channelName = author?.optString("name").orEmpty(),
            channelId = author?.optString("id").orEmpty(),
            channelAvatarUrl = author?.optString("avatar_url").orEmpty(),
            thumbnailUrl = thumb,
            durationText = if (isLive) "ЭФИР" else formatDurationSeconds(durationSec),
            durationSec = durationSec,
            viewsText = if (hits > 0) "${formatCompactCount(hits)} просмотров" else "",
            isLive = isLive
        )

        ApiResult.Success(
            VideoDetails(
                item = item,
                description = meta?.optString("description").orEmpty(),
                qualities = qualities,
                related = related,
                fallbackWebUrl = fallbackWebUrl
            )
        )
    }

    private fun getJson(url: String): ApiResult<JSONObject> = runCatching {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Referer", "https://rutube.ru/")
            .header("Origin", "https://rutube.ru")
            .header("Accept", "application/json")

        val rawCookie = WebViewCookieJar.getMergedCookieHeader("https://rutube.ru", "https://www.rutube.ru")
        if (rawCookie.isNotBlank()) {
            reqBuilder.header("Cookie", rawCookie)
        }
        val csrf = WebViewCookieJar.cookieValue("https://rutube.ru", "csrftoken")
        if (!csrf.isNullOrBlank()) {
            reqBuilder.header("X-CSRFToken", csrf)
        }
        val bearer = WebViewCookieJar.getRuTubeBearerToken()
        if (bearer.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $bearer")
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return ApiResult.Error("RuTube API HTTP ${resp.code}")
            }
            val trimmed = raw.trim()
            val obj = if (trimmed.startsWith("[")) {
                JSONObject().put("results", JSONArray(trimmed))
            } else {
                JSONObject(trimmed)
            }
            ApiResult.Success(obj)
        }
    }.getOrElse { err ->
        ApiResult.Error(err.localizedMessage ?: "Ошибка сети RuTube", err)
    }

    companion object {
        const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"

        fun parseRuTubeVideoList(root: JSONObject): List<VideoItem> {
            val arr = root.optJSONArray("results")
                ?: root.optJSONArray("videos")
                ?: return emptyList()
            val out = LinkedHashMap<String, VideoItem>()
            for (i in 0 until arr.length()) {
                val raw = arr.optJSONObject(i) ?: continue
                // History endpoints sometimes wrap the video inside a nested "video" object
                val obj = raw.optJSONObject("video") ?: raw
                val id = obj.optString("id")
                if (id.length < 8) continue
                val title = obj.optString("title")
                if (title.isBlank()) continue
                val author = obj.optJSONObject("author")
                val durationSec = obj.optLong("duration", 0L)
                val hits = obj.optLong("hits", 0L)
                val isLive = obj.optBoolean("is_livestream", false)
                val pub = obj.optString("publication_ts").take(10)
                out.putIfAbsent(
                    id,
                    VideoItem(
                        id = id,
                        platform = VideoPlatform.RUTUBE,
                        title = title,
                        channelName = author?.optString("name").orEmpty(),
                        channelId = author?.optString("id").orEmpty(),
                        channelAvatarUrl = author?.optString("avatar_url").orEmpty(),
                        thumbnailUrl = obj.optString("thumbnail_url"),
                        durationText = if (isLive) "ЭФИР" else formatDurationSeconds(durationSec),
                        durationSec = durationSec,
                        viewsText = if (hits > 0) "${formatCompactCount(hits)} просмотров" else "",
                        publishedText = pub,
                        isLive = isLive
                    )
                )
            }
            return out.values.toList()
        }

        fun parseRuTubePlayOptions(opts: JSONObject): List<StreamQuality> {
            val out = mutableListOf<StreamQuality>()
            val balancer = opts.optJSONObject("video_balancer")
            val m3u8 = balancer?.optString("m3u8").orEmpty()
            val def = balancer?.optString("default").orEmpty()
            if (m3u8.isNotBlank() && m3u8.startsWith("http")) {
                out += StreamQuality(
                    label = "Авто (HLS)",
                    url = m3u8,
                    mimeType = "application/x-mpegURL",
                    height = 1080,
                    isHls = true,
                    userAgent = DESKTOP_UA
                )
            }
            if (def.isNotBlank() && def.startsWith("http") && def != m3u8) {
                out += StreamQuality(
                    label = "Резервный (HLS)",
                    url = def,
                    mimeType = "application/x-mpegURL",
                    height = 720,
                    isHls = def.contains(".m3u8"),
                    userAgent = DESKTOP_UA
                )
            }
            val liveStreams = opts.optJSONObject("live_streams")?.optJSONArray("hls")
            if (liveStreams != null) {
                for (i in 0 until liveStreams.length()) {
                    val liveUrl = liveStreams.optJSONObject(i)?.optString("url").orEmpty()
                    if (liveUrl.isNotBlank()) {
                        out += StreamQuality(
                            label = "Прямой эфир",
                            url = liveUrl,
                            mimeType = "application/x-mpegURL",
                            height = 1080,
                            isHls = true,
                            userAgent = DESKTOP_UA
                        )
                        break
                    }
                }
            }
            return out.distinctBy { it.url }
        }
    }
}
