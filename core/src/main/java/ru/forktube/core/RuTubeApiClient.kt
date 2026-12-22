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
 * Native RuTube JSON API + HLS (.m3u8) stream client with:
 * - Category feeds (curated/top/subscriptions/live/bloggers/gaming/auto/movies/science)
 *   so Home is not flooded by live news streams
 * - Unified Russian ISO-8601 relative dates & likes parsing
 * - Related videos fallback (author uploads) for Shorts / vertical clips
 * - Search filters, pagination, comments (when API responds), and strict per-stream headers
 */
class RuTubeApiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()
) {
    suspend fun fetchHome(
        page: Int = 1,
        category: FeedCategory? = null
    ): ApiResult<PagedFeed> = withContext(Dispatchers.IO) {
        val catId = category?.id ?: "home"
        if (catId == "subscriptions") {
            return@withContext fetchSubscriptions(page)
        }
        val urls = when (catId) {
            "top" -> listOf(
                "https://rutube.ru/api/metainfo/top/?page=$page&format=json",
                "https://rutube.ru/api/video/curated/?page=$page&format=json"
            )
            "live" -> listOf(
                "https://rutube.ru/api/search/video/?query=%D1%8D%D1%84%D0%B8%D1%80&is_livestream=true&page=$page&format=json",
                "https://rutube.ru/api/metainfo/top/?page=$page&format=json"
            )
            "bloggers" -> listOf(
                "https://rutube.ru/api/search/video/?query=%D0%B1%D0%BB%D0%BE%D0%B3%D0%B5%D1%80%D1%8B+%D0%BE%D0%B1%D0%B7%D0%BE%D1%80&ordering=-hits&page=$page&format=json"
            )
            "gaming" -> listOf(
                "https://rutube.ru/api/search/video/?query=%D0%B8%D0%B3%D1%80%D1%8B+%D0%BF%D1%80%D0%BE%D1%85%D0%BE%D0%B6%D0%B4%D0%B5%D0%BD%D0%B8%D0%B5&ordering=-hits&page=$page&format=json"
            )
            "auto" -> listOf(
                "https://rutube.ru/api/search/video/?query=%D0%B0%D0%B2%D1%82%D0%BE+%D0%BE%D0%B1%D0%B7%D0%BE%D1%80&ordering=-hits&page=$page&format=json"
            )
            "movies" -> listOf(
                "https://rutube.ru/api/search/video/?query=%D1%84%D0%B8%D0%BB%D1%8C%D0%BC%D1%8B+%D1%88%D0%BE%D1%83&ordering=-hits&page=$page&format=json"
            )
            "science" -> listOf(
                "https://rutube.ru/api/search/video/?query=%D0%BD%D0%B0%D1%83%D0%BA%D0%B0+%D1%82%D0%B5%D1%85%D0%BD%D0%BE%D0%BB%D0%BE%D0%B3%D0%B8%D0%B8&ordering=-hits&page=$page&format=json"
            )
            else -> buildList {
                if (AccountHelper.isSignedIn(VideoPlatform.RUTUBE)) {
                    add("https://rutube.ru/api/feeds/recommendations/?page=$page&format=json")
                }
                add("https://rutube.ru/api/video/curated/?page=$page&format=json")
                add("https://rutube.ru/api/metainfo/top/?page=$page&format=json")
                add("https://rutube.ru/api/search/video/?query=%D0%BF%D0%BE%D0%BF%D1%83%D0%BB%D1%8F%D1%80%D0%BD%D0%BE%D0%B5&ordering=-hits&page=$page&format=json")
            }
        }
        var lastError = "Не удалось загрузить ленту RuTube"
        for (url in urls) {
            val res = getJson(url)
            if (res is ApiResult.Success) {
                var items = parseRuTubeVideoList(res.data)
                if (catId == "live") {
                    items = items.filter { it.isLive }.ifEmpty { items }
                } else if (catId == "home") {
                    // Push live news streams below regular VODs so Home isn't flooded by live TV channels
                    items = items.sortedBy { if (it.isLive) 1 else 0 }
                }
                if (items.isNotEmpty()) {
                    val hasNext = res.data.optBoolean("has_next", items.size >= 15)
                    return@withContext ApiResult.Success(
                        PagedFeed(
                            items = items,
                            continuationToken = if (hasNext) (page + 1).toString() else null
                        )
                    )
                }
            } else if (res is ApiResult.Error) {
                lastError = res.message
            }
        }
        ApiResult.Error(lastError)
    }

    suspend fun fetchSubscriptions(page: Int = 1): ApiResult<PagedFeed> = withContext(Dispatchers.IO) {
        if (!AccountHelper.isSignedIn(VideoPlatform.RUTUBE)) {
            return@withContext ApiResult.Success(PagedFeed(emptyList()))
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
                if (items.isNotEmpty()) {
                    val hasNext = res.data.optBoolean("has_next", items.size >= 15)
                    return@withContext ApiResult.Success(
                        PagedFeed(items = items, continuationToken = if (hasNext) (page + 1).toString() else null)
                    )
                }
            } else if (res is ApiResult.Error) {
                lastError = res
            }
        }
        lastError ?: ApiResult.Success(PagedFeed(emptyList()))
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

    suspend fun search(
        query: String,
        page: Int = 1,
        filters: SearchFilters = SearchFilters()
    ): ApiResult<List<VideoItem>> = when (val res = searchPaged(query, page, filters)) {
        is ApiResult.Success -> ApiResult.Success(res.data.items)
        is ApiResult.Error -> res
    }

    suspend fun searchPaged(
        query: String,
        page: Int = 1,
        filters: SearchFilters = SearchFilters()
    ): ApiResult<PagedFeed> = withContext(Dispatchers.IO) {
        val encoded = runCatching { URLEncoder.encode(query.trim(), "UTF-8") }.getOrDefault(query.trim())
        val ordering = when (filters.sort) {
            SearchSort.DATE -> "&ordering=-publication_ts"
            SearchSort.VIEWS -> "&ordering=-hits"
            SearchSort.RELEVANCE -> ""
        }
        val liveParam = if (filters.type == SearchType.LIVE) "&is_livestream=true" else ""
        val url = "https://rutube.ru/api/search/video/?query=$encoded$ordering$liveParam&page=$page&format=json"
        when (val res = getJson(url)) {
            is ApiResult.Success -> {
                var items = parseRuTubeVideoList(res.data)
                if (filters.type == SearchType.LIVE) {
                    items = items.filter { it.isLive }.ifEmpty { items }
                }
                items = when (filters.duration) {
                    SearchDuration.SHORT -> items.filter { it.durationSec in 1..240 }
                    SearchDuration.MEDIUM -> items.filter { it.durationSec in 241..1200 }
                    SearchDuration.LONG -> items.filter { it.durationSec > 1200 }
                    SearchDuration.ANY -> items
                }
                val hasNext = res.data.optBoolean("has_next", items.size >= 15)
                ApiResult.Success(PagedFeed(items = items, continuationToken = if (hasNext) (page + 1).toString() else null))
            }
            is ApiResult.Error -> res
        }
    }

    suspend fun fetchChannel(channelId: String, page: Int = 1): ApiResult<ChannelDetails> = withContext(Dispatchers.IO) {
        when (val res = getJson("https://rutube.ru/api/video/person/$channelId/?page=$page&format=json")) {
            is ApiResult.Success -> {
                val videos = parseRuTubeVideoList(res.data)
                val firstAuthor = videos.firstOrNull()
                val hasNext = res.data.optBoolean("has_next", videos.size >= 15)
                ApiResult.Success(
                    ChannelDetails(
                        id = channelId,
                        platform = VideoPlatform.RUTUBE,
                        name = firstAuthor?.channelName?.ifBlank { "Канал $channelId" } ?: "Канал $channelId",
                        avatarUrl = firstAuthor?.channelAvatarUrl.orEmpty(),
                        videos = videos,
                        continuationToken = if (hasNext) (page + 1).toString() else null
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
                val userObj = obj.optJSONObject("user") ?: obj
                val name = userObj.optString("name")
                    .ifBlank { userObj.optString("username") }
                    .ifBlank { userObj.optString("email") }
                val avatar = normalizeUrl(
                    userObj.optString("avatar_url")
                        .ifBlank { userObj.optJSONObject("avatar")?.optString("url").orEmpty() }
                        .ifBlank { userObj.optString("photo") }
                        .ifBlank { obj.optString("avatar_url") }
                )
                if (name.isNotBlank() || userObj.optLong("id", 0L) > 0L) {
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

    suspend fun fetchComments(videoId: String, page: Int = 1): ApiResult<CommentsPage> = withContext(Dispatchers.IO) {
        val urls = listOf(
            "https://rutube.ru/api/comments/video/$videoId/?page=$page&format=json",
            "https://rutube.ru/api/video/$videoId/comments/?page=$page&format=json"
        )
        for (url in urls) {
            val res = getJson(url)
            if (res is ApiResult.Success) {
                val parsed = parseRuTubeComments(res.data)
                if (parsed.isNotEmpty()) {
                    val hasNext = res.data.optBoolean("has_next", false)
                    return@withContext ApiResult.Success(
                        CommentsPage(parsed, if (hasNext) (page + 1).toString() else null)
                    )
                }
            }
        }
        ApiResult.Success(CommentsPage(emptyList(), null))
    }

    suspend fun fetchVideoDetails(videoId: String): ApiResult<VideoDetails> = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val fallbackWebUrl = "https://rutube.ru/video/$videoId/"
        val metaRes = getJson("https://rutube.ru/api/video/$videoId/?format=json")
        val optionsRes = getJson("https://rutube.ru/api/play/options/$videoId/?format=json&no_404=true&referer=https://rutube.ru/")
        val similarRes = getJson("https://rutube.ru/api/video/$videoId/similar/?format=json")

        val meta = (metaRes as? ApiResult.Success)?.data
        val opts = (optionsRes as? ApiResult.Success)?.data
        val playbackHeaders = buildPlaybackHeaders()
        val qualities = opts?.let { parseRuTubePlayOptions(it, playbackHeaders) }.orEmpty()

        val latency = System.currentTimeMillis() - started
        val firstSample = qualities.firstOrNull()
        PlaybackDiagnostics.record(
            PlaybackDiagnosticEntry(
                timestampMs = System.currentTimeMillis(),
                platform = VideoPlatform.RUTUBE,
                videoId = videoId,
                stage = PlaybackEventStage.EXTRACTION,
                sourceClient = "RuTube",
                streamType = firstSample?.kind?.label ?: "none",
                quality = firstSample?.shortLabel ?: "-",
                httpCode = if (qualities.isNotEmpty()) 200 else null,
                playabilityStatus = if (qualities.isNotEmpty()) "OK" else "EMPTY",
                withAuth = AccountHelper.isSignedIn(VideoPlatform.RUTUBE),
                streamHost = firstSample?.url.orEmpty(),
                latencyMs = latency,
                ok = qualities.isNotEmpty(),
                note = if (qualities.isNotEmpty()) "streams=${qualities.size}" else ((optionsRes as? ApiResult.Error)?.message ?: "empty options")
            )
        )

        if (meta == null && qualities.isEmpty()) {
            val errMsg = (optionsRes as? ApiResult.Error)?.message
                ?: (metaRes as? ApiResult.Error)?.message
                ?: "Не удалось загрузить видео RuTube"
            return@withContext ApiResult.Error(errMsg)
        }

        val author = meta?.optJSONObject("author") ?: opts?.optJSONObject("author")
        val authorId = author?.optString("id").orEmpty()
        val rawDur = meta?.optLong("duration", 0L)
            ?: opts?.optLong("duration", 0L)?.div(1000L)
            ?: 0L
        val hits = meta?.optLong("hits", 0L) ?: 0L
        val hasLiveHls = (opts?.optJSONObject("live_streams")?.optJSONArray("hls")?.length() ?: 0) > 0
        val explicitLive = meta?.optBoolean("is_livestream", false) == true || hasLiveHls
        val (safeLive, safeDur) = resolveIsLiveAndDuration(explicitLive, rawDur)
        val title = meta?.optString("title").orEmpty()
            .ifBlank { opts?.optString("title").orEmpty() }
            .ifBlank { "Видео RuTube" }
        val thumb = normalizeUrl(
            meta?.optString("thumbnail_url").orEmpty()
                .ifBlank { opts?.optString("thumbnail_url").orEmpty() }
        )
        val pubRaw = meta?.optString("publication_ts").orEmpty()
            .ifBlank { meta?.optString("created_ts").orEmpty() }
        val likeCount = meta?.optLong("like_count", 0L)?.takeIf { it > 0L }
            ?: meta?.optJSONObject("votes")?.optLong("up", 0L)?.takeIf { it > 0L }
            ?: 0L
        val likesText = if (likeCount > 0L) formatCompactCount(likeCount) else ""

        // Related videos fallback (critical for Shorts & vertical RuTube clips where /similar/ returns empty)
        var related = (similarRes as? ApiResult.Success)?.data
            ?.let { parseRuTubeVideoList(it) }
            .orEmpty()
            .filter { it.id != videoId }
            .take(24)

        if (related.isEmpty() && authorId.isNotBlank()) {
            val authorVideos = getJson("https://rutube.ru/api/video/person/$authorId/?page=1&format=json")
            related = (authorVideos as? ApiResult.Success)?.data
                ?.let { parseRuTubeVideoList(it) }
                .orEmpty()
                .filter { it.id != videoId }
                .take(20)
        }
        if (related.isEmpty()) {
            val topRes = getJson("https://rutube.ru/api/metainfo/top/?page=1&format=json")
            related = (topRes as? ApiResult.Success)?.data
                ?.let { parseRuTubeVideoList(it) }
                .orEmpty()
                .filter { it.id != videoId }
                .take(16)
        }

        val isShort = meta?.optBoolean("is_vertical", false) == true ||
            meta?.optString("video_url").orEmpty().contains("/shorts/", ignoreCase = true) ||
            (safeDur in 1..60 && meta?.optBoolean("is_shorts", false) == true)

        val item = VideoItem(
            id = videoId,
            platform = VideoPlatform.RUTUBE,
            title = title,
            channelName = author?.optString("name").orEmpty(),
            channelId = authorId,
            channelAvatarUrl = normalizeUrl(author?.optString("avatar_url").orEmpty()),
            thumbnailUrl = thumb,
            durationText = formatDurationBadge(safeLive, safeDur),
            durationSec = safeDur,
            viewsText = formatViewsLabel(hits),
            publishedText = RelativeDateFormatter.format(pubRaw),
            publishedRaw = pubRaw,
            likesText = likesText,
            isLive = safeLive,
            isShort = isShort
        )

        ApiResult.Success(
            VideoDetails(
                item = item,
                description = meta?.optString("description").orEmpty(),
                likesText = likesText,
                qualities = qualities,
                related = related,
                fallbackWebUrl = fallbackWebUrl,
                playabilityStatus = if (qualities.isNotEmpty()) "OK" else "EMPTY"
            )
        )
    }

    private fun buildPlaybackHeaders(): Map<String, String> =
        YouTubeInnerTubeClient.buildStreamPlaybackHeaders(
            platform = VideoPlatform.RUTUBE,
            isWebClient = true,
            originUrl = "https://rutube.ru",
            userAgent = DESKTOP_UA,
            cookieHeader = WebViewCookieJar.getMergedCookieHeader("https://rutube.ru", "https://www.rutube.ru")
        )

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
        ApiResult.Error(PlaybackDiagnostics.sanitizeText(err.localizedMessage ?: "Ошибка сети RuTube"), err)
    }

    companion object {
        const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"

        val DEFAULT_CATEGORIES: List<FeedCategory> = listOf(
            FeedCategory("home", "Главная", VideoPlatform.RUTUBE),
            FeedCategory("top", "Топ", VideoPlatform.RUTUBE),
            FeedCategory("subscriptions", "Подписки", VideoPlatform.RUTUBE),
            FeedCategory("live", "Эфиры", VideoPlatform.RUTUBE),
            FeedCategory("bloggers", "Блогеры", VideoPlatform.RUTUBE),
            FeedCategory("gaming", "Игры", VideoPlatform.RUTUBE),
            FeedCategory("auto", "Авто", VideoPlatform.RUTUBE),
            FeedCategory("movies", "Фильмы/Шоу", VideoPlatform.RUTUBE),
            FeedCategory("science", "Наука", VideoPlatform.RUTUBE)
        )

        private fun normalizeUrl(raw: String): String {
            val clean = raw.trim()
            return if (clean.startsWith("//")) "https:$clean" else clean
        }

        fun parseRuTubeVideoList(root: JSONObject): List<VideoItem> {
            val arr = root.optJSONArray("results")
                ?: root.optJSONArray("videos")
                ?: return emptyList()
            val out = LinkedHashMap<String, VideoItem>()
            for (i in 0 until arr.length()) {
                val raw = arr.optJSONObject(i) ?: continue
                val obj = raw.optJSONObject("video") ?: raw
                val id = obj.optString("id")
                if (id.length < 8) continue
                val title = obj.optString("title")
                if (title.isBlank()) continue
                val author = obj.optJSONObject("author")
                val rawDur = obj.optLong("duration", 0L)
                val hits = obj.optLong("hits", 0L)
                val explicitLive = obj.optBoolean("is_livestream", false)
                val (safeLive, safeDur) = resolveIsLiveAndDuration(explicitLive, rawDur)
                val pubRaw = obj.optString("publication_ts")
                    .ifBlank { obj.optString("created_ts") }
                val likes = obj.optLong("like_count", 0L)
                val isShort = obj.optBoolean("is_vertical", false) ||
                    obj.optBoolean("is_shorts", false) ||
                    obj.optString("video_url").contains("/shorts/", ignoreCase = true)

                out.putIfAbsent(
                    id,
                    VideoItem(
                        id = id,
                        platform = VideoPlatform.RUTUBE,
                        title = title,
                        channelName = author?.optString("name").orEmpty(),
                        channelId = author?.optString("id").orEmpty(),
                        channelAvatarUrl = normalizeUrl(author?.optString("avatar_url").orEmpty()),
                        thumbnailUrl = normalizeUrl(obj.optString("thumbnail_url")),
                        durationText = formatDurationBadge(safeLive, safeDur),
                        durationSec = safeDur,
                        viewsText = formatViewsLabel(hits),
                        publishedText = RelativeDateFormatter.format(pubRaw),
                        publishedRaw = pubRaw,
                        likesText = if (likes > 0L) formatCompactCount(likes) else "",
                        isLive = safeLive,
                        isShort = isShort
                    )
                )
            }
            return out.values.toList()
        }

        fun parseRuTubePlayOptions(
            opts: JSONObject,
            headers: Map<String, String> = mapOf(
                "User-Agent" to DESKTOP_UA,
                "Origin" to "https://rutube.ru",
                "Referer" to "https://rutube.ru/"
            )
        ): List<StreamQuality> {
            val out = mutableListOf<StreamQuality>()
            val balancer = opts.optJSONObject("video_balancer")
            val m3u8 = balancer?.optString("m3u8").orEmpty()
            val def = balancer?.optString("default").orEmpty()
            if (m3u8.isNotBlank() && m3u8.startsWith("http")) {
                out += StreamQuality(
                    label = "Авто (HLS)",
                    url = m3u8,
                    mimeType = "application/x-mpegURL",
                    height = 0,
                    isHls = true,
                    userAgent = DESKTOP_UA,
                    headers = headers,
                    sourceClient = "RuTube",
                    expiresAtMs = parseStreamExpiryMs(m3u8)
                )
            }
            if (def.isNotBlank() && def.startsWith("http") && def != m3u8) {
                out += StreamQuality(
                    label = "Авто (резерв)",
                    url = def,
                    mimeType = if (def.contains(".m3u8")) "application/x-mpegURL" else "video/mp4",
                    height = 0,
                    isHls = def.contains(".m3u8"),
                    userAgent = DESKTOP_UA,
                    headers = headers,
                    sourceClient = "RuTube",
                    expiresAtMs = parseStreamExpiryMs(def)
                )
            }
            val liveStreams = opts.optJSONObject("live_streams")?.optJSONArray("hls")
            if (liveStreams != null) {
                for (i in 0 until liveStreams.length()) {
                    val liveUrl = liveStreams.optJSONObject(i)?.optString("url").orEmpty()
                    if (liveUrl.isNotBlank()) {
                        out += StreamQuality(
                            label = "Авто (эфир HLS)",
                            url = liveUrl,
                            mimeType = "application/x-mpegURL",
                            height = 0,
                            isHls = true,
                            userAgent = DESKTOP_UA,
                            headers = headers,
                            sourceClient = "RuTube",
                            expiresAtMs = parseStreamExpiryMs(liveUrl)
                        )
                        break
                    }
                }
            }
            return out.distinctBy { it.url }
        }

        fun parseRuTubeComments(root: JSONObject): List<CommentItem> {
            val arr = root.optJSONArray("results") ?: return emptyList()
            return buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").ifBlank { i.toString() }
                    val text = obj.optString("text").ifBlank { obj.optString("body") }.trim()
                    if (text.isBlank()) continue
                    val author = obj.optJSONObject("author")
                    add(
                        CommentItem(
                            id = id,
                            authorName = author?.optString("name").orEmpty().ifBlank { "Пользователь" },
                            authorAvatarUrl = normalizeUrl(author?.optString("avatar_url").orEmpty()),
                            text = text,
                            publishedText = RelativeDateFormatter.format(obj.optString("created_ts")),
                            likesText = obj.optInt("likes_number", 0).takeIf { it > 0 }?.toString().orEmpty()
                        )
                    )
                }
            }
        }
    }
}
