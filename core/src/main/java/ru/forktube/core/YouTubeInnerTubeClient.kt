package ru.forktube.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Direct YouTube InnerTube JSON API client (zero JitPack/extractor dependencies).
 * Sends merged raw WebView cookies, multi-scheme SAPISIDHASH, X-Goog-AuthUser, and visitorData
 * for personalized Home, Subscriptions, History, and Account Profile.
 */
class YouTubeInnerTubeClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    @Volatile
    private var visitorData: String = ""

    suspend fun fetchHome(): ApiResult<List<VideoItem>> = withContext(Dispatchers.IO) {
        val browseIds = listOf("FEwhat_to_watch", "FEtrending")
        var lastError = "Не удалось загрузить ленту YouTube"
        for (browseId in browseIds) {
            val res = postWeb("browse", JSONObject().put("browseId", browseId), authenticated = true)
            if (res is ApiResult.Success) {
                captureVisitorData(res.data)
                val items = parseInnerTubeVideos(res.data)
                if (items.isNotEmpty()) return@withContext ApiResult.Success(items)
            } else if (res is ApiResult.Error) {
                lastError = res.message
            }
        }
        val fallback = search("популярное сегодня")
        if (fallback is ApiResult.Success && fallback.data.isNotEmpty()) return@withContext fallback
        ApiResult.Error(lastError)
    }

    suspend fun fetchSubscriptions(): ApiResult<List<VideoItem>> = withContext(Dispatchers.IO) {
        if (!AccountHelper.isSignedIn(VideoPlatform.YOUTUBE)) {
            return@withContext ApiResult.Success(emptyList())
        }
        val res = postWeb("browse", JSONObject().put("browseId", "FEsubscriptions"), authenticated = true)
        when (res) {
            is ApiResult.Success -> {
                captureVisitorData(res.data)
                ApiResult.Success(parseInnerTubeVideos(res.data, limit = 60))
            }
            is ApiResult.Error -> res
        }
    }

    suspend fun fetchAccountHistory(): ApiResult<List<VideoItem>> = withContext(Dispatchers.IO) {
        if (!AccountHelper.isSignedIn(VideoPlatform.YOUTUBE)) {
            return@withContext ApiResult.Success(emptyList())
        }
        val res = postWeb("browse", JSONObject().put("browseId", "FEhistory"), authenticated = true)
        when (res) {
            is ApiResult.Success -> {
                captureVisitorData(res.data)
                ApiResult.Success(parseInnerTubeVideos(res.data, limit = 60))
            }
            is ApiResult.Error -> res
        }
    }

    suspend fun search(query: String): ApiResult<List<VideoItem>> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("query", query.trim())
        when (val res = postWeb("search", body, authenticated = true)) {
            is ApiResult.Success -> ApiResult.Success(parseInnerTubeVideos(res.data))
            is ApiResult.Error -> res
        }
    }

    suspend fun fetchChannel(channelId: String): ApiResult<ChannelDetails> = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("browseId", channelId)
            .put("params", "EgZ2aWRlb3PyBgQKAjoA")
        when (val res = postWeb("browse", body, authenticated = true)) {
            is ApiResult.Success -> {
                val root = res.data
                val meta = root.optJSONObject("metadata")?.optJSONObject("channelMetadataRenderer")
                val header = root.optJSONObject("header")
                val c4 = header?.optJSONObject("c4TabbedHeaderRenderer")
                val name = meta?.optString("title").orEmpty()
                    .ifBlank { c4?.optString("title").orEmpty() }
                    .ifBlank { channelId }
                val avatar = extractLastThumbnailUrl(meta?.optJSONObject("avatar"))
                    .ifBlank { extractLastThumbnailUrl(c4?.optJSONObject("avatar")) }
                val subs = readText(c4?.optJSONObject("subscriberCountText"))
                val desc = meta?.optString("description").orEmpty()
                val videos = parseInnerTubeVideos(root).map {
                    if (it.channelId.isBlank()) it.copy(channelId = channelId, channelName = it.channelName.ifBlank { name }) else it
                }
                ApiResult.Success(
                    ChannelDetails(
                        id = channelId,
                        platform = VideoPlatform.YOUTUBE,
                        name = name,
                        avatarUrl = avatar,
                        subscribersText = subs,
                        description = desc,
                        videos = videos
                    )
                )
            }
            is ApiResult.Error -> res
        }
    }

    suspend fun fetchAccountProfile(): AccountProfile = withContext(Dispatchers.IO) {
        if (!AccountHelper.isSignedIn(VideoPlatform.YOUTUBE)) return@withContext AccountProfile(signedIn = false)
        val res = postWeb("account/account_menu", JSONObject(), authenticated = true)
        if (res is ApiResult.Success) {
            val header = findFirstObject(res.data, "activeAccountHeaderRenderer")
            val name = readText(header?.optJSONObject("accountName"))
            val handle = readText(header?.optJSONObject("channelHandle"))
            val email = readText(header?.optJSONObject("email"))
            val avatar = extractLastThumbnailUrl(header?.optJSONObject("accountPhoto"))
            if (name.isNotBlank() || handle.isNotBlank()) {
                return@withContext AccountProfile(
                    signedIn = true,
                    displayName = name.ifBlank { handle },
                    subtitle = handle.ifBlank { email }.ifBlank { "YouTube" },
                    avatarUrl = avatar
                )
            }
        }
        AccountProfile(signedIn = true, displayName = "YouTube аккаунт", subtitle = "Проверьте вход при пустых подписках")
    }

    suspend fun fetchVideoDetails(videoId: String): ApiResult<VideoDetails> = withContext(Dispatchers.IO) {
        val fallbackWebUrl = "https://m.youtube.com/watch?v=$videoId"

        val signedIn = AccountHelper.isSignedIn(VideoPlatform.YOUTUBE)

        // When signed in, attach the user's legitimate session to compatible clients first
        // so YouTube recognizes the authenticated account instead of prompting as anonymous.
        val clientProfiles = buildList {
            if (signedIn) {
                add(
                    PlayerProfile(
                        name = "MWEB",
                        version = "2.20250601.00.00",
                        userAgent = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Mobile Safari/537.36",
                        extraClientFields = mapOf("osName" to "Android", "osVersion" to "14"),
                        sendAuth = true
                    )
                )
                add(
                    PlayerProfile(
                        name = "WEB",
                        version = WEB_CLIENT_VERSION,
                        userAgent = WEB_USER_AGENT,
                        sendAuth = true
                    )
                )
                add(
                    PlayerProfile(
                        name = "ANDROID",
                        version = "20.10.38",
                        userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 14; ru_RU) gzip",
                        extraClientFields = mapOf(
                            "androidSdkVersion" to 34,
                            "osName" to "Android",
                            "osVersion" to "14"
                        ),
                        sendAuth = true
                    )
                )
            }
            add(
                PlayerProfile(
                    name = "IOS",
                    version = "20.11.6",
                    userAgent = "com.google.ios.youtube/20.11.6 (iPhone10,4; U; CPU iOS 16_7_7 like Mac OS X)",
                    extraClientFields = mapOf(
                        "deviceMake" to "Apple",
                        "deviceModel" to "iPhone10,4",
                        "osName" to "iOS",
                        "osVersion" to "16.7.7"
                    ),
                    sendAuth = false
                )
            )
            add(
                PlayerProfile(
                    name = "ANDROID_VR",
                    version = "1.65.10",
                    userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                    extraClientFields = mapOf(
                        "deviceMake" to "Oculus",
                        "deviceModel" to "Quest 3",
                        "osName" to "Android",
                        "osVersion" to "12L"
                    ),
                    sendAuth = false
                )
            )
            add(
                PlayerProfile(
                    name = "ANDROID",
                    version = "20.10.38",
                    userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 14; ru_RU) gzip",
                    extraClientFields = mapOf(
                        "androidSdkVersion" to 34,
                        "osName" to "Android",
                        "osVersion" to "14"
                    ),
                    sendAuth = false
                )
            )
        }

        val collectedQualities = mutableListOf<StreamQuality>()
        var videoDetailsJson: JSONObject? = null
        var lastError = ""

        // Gather direct streams across profiles so ExoPlayer can auto-fallback if one returns HTTP 403
        for (profile in clientProfiles) {
            val res = postPlayer(videoId, profile)
            if (res is ApiResult.Success) {
                val root = res.data
                if (videoDetailsJson == null) videoDetailsJson = root.optJSONObject("videoDetails")
                val parsed = parsePlayerStreams(root, profile.userAgent)
                if (parsed.isNotEmpty()) {
                    collectedQualities.addAll(parsed)
                    if (videoDetailsJson == null) videoDetailsJson = root.optJSONObject("videoDetails")
                    // Stop early if we got an HLS manifest AND/OR progressive MP4s
                    if (collectedQualities.any { it.isHls } || collectedQualities.any { !it.isHls && it.audioUrl == null }) {
                        break
                    }
                }
                val reason = root.optJSONObject("playabilityStatus")?.optString("reason").orEmpty()
                if (reason.isNotBlank()) lastError = reason
            } else if (res is ApiResult.Error) {
                lastError = res.message
            }
        }

        val finalQualities = collectedQualities
            .distinctBy { it.url }
            .sortedWith(
                compareByDescending<StreamQuality> { it.isHls }
                    .thenByDescending { it.audioUrl == null } // Prefer muxed MP4 over split adaptive (less 403 risk)
                    .thenByDescending { it.height }
            )

        val nextRes = postWeb("next", JSONObject().put("videoId", videoId), authenticated = true)
        var description = videoDetailsJson?.optString("shortDescription").orEmpty()
        var likesText = ""
        var subsText = ""
        var channelAvatar = ""
        var related: List<VideoItem> = emptyList()

        if (nextRes is ApiResult.Success) {
            val nextRoot = nextRes.data
            val primary = findFirstObject(nextRoot, "videoPrimaryInfoRenderer")
            val secondary = findFirstObject(nextRoot, "videoSecondaryInfoRenderer")
            val owner = secondary?.optJSONObject("owner")?.optJSONObject("videoOwnerRenderer")
            channelAvatar = extractLastThumbnailUrl(owner?.optJSONObject("thumbnail"))
            subsText = readText(owner?.optJSONObject("subscriberCountText"))
            val fullDesc = readText(secondary?.optJSONObject("attributedDescription"))
                .ifBlank { readText(secondary?.optJSONObject("description")) }
            if (fullDesc.isNotBlank()) description = fullDesc
            val likeBtn = findFirstObject(primary, "segmentedLikeDislikeButtonViewModel")
            likesText = likeBtn?.optJSONObject("likeButtonViewModel")
                ?.optJSONObject("likeButtonViewModel")
                ?.optJSONObject("toggleButtonViewModel")
                ?.optJSONObject("toggleButtonViewModel")
                ?.optJSONObject("defaultButtonViewModel")
                ?.optJSONObject("buttonViewModel")
                ?.optString("title")
                .orEmpty()
            val secondaryResults = nextRoot
                .optJSONObject("contents")
                ?.optJSONObject("twoColumnWatchNextResults")
                ?.optJSONObject("secondaryResults")
            related = parseInnerTubeVideos(secondaryResults ?: nextRoot)
                .filter { it.id != videoId }
                .take(24)
        }

        val vd = videoDetailsJson
        if (vd == null && finalQualities.isEmpty()) {
            return@withContext ApiResult.Error(lastError.ifBlank { "Не удалось получить данные видео YouTube" })
        }

        val durationSec = vd?.optString("lengthSeconds")?.toLongOrNull() ?: 0L
        val viewCount = vd?.optString("viewCount")?.toLongOrNull() ?: 0L
        val isLive = vd?.optBoolean("isLiveContent", false) == true && durationSec == 0L
        val item = VideoItem(
            id = videoId,
            platform = VideoPlatform.YOUTUBE,
            title = vd?.optString("title").orEmpty().ifBlank { "Видео YouTube" },
            channelName = vd?.optString("author").orEmpty(),
            channelId = vd?.optString("channelId").orEmpty(),
            channelAvatarUrl = channelAvatar,
            thumbnailUrl = extractLastThumbnailUrl(vd?.optJSONObject("thumbnail"))
                .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" },
            durationText = if (isLive) "ЭФИР" else formatDurationSeconds(durationSec),
            durationSec = durationSec,
            viewsText = if (viewCount > 0) "${formatCompactCount(viewCount)} просмотров" else "",
            isLive = isLive
        )

        ApiResult.Success(
            VideoDetails(
                item = item,
                description = description,
                likesText = likesText,
                subscribersText = subsText,
                qualities = finalQualities,
                related = related,
                fallbackWebUrl = fallbackWebUrl
            )
        )
    }

    private fun captureVisitorData(root: JSONObject) {
        val vd = root.optJSONObject("responseContext")?.optString("visitorData").orEmpty()
        if (vd.isNotBlank()) visitorData = vd
    }

    private fun postWeb(
        endpoint: String,
        payload: JSONObject,
        authenticated: Boolean
    ): ApiResult<JSONObject> = runCatching {
        val clientObj = JSONObject()
            .put("clientName", "WEB")
            .put("clientVersion", WEB_CLIENT_VERSION)
            .put("hl", "ru")
            .put("gl", "RU")
        if (visitorData.isNotBlank()) {
            clientObj.put("visitorData", visitorData)
        }
        payload.put("context", JSONObject().put("client", clientObj))

        val reqBuilder = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/$endpoint?prettyPrint=false")
            .post(payload.toString().toRequestBody(jsonMedia))
            .header("Content-Type", "application/json")
            .header("User-Agent", WEB_USER_AGENT)
            .header("Origin", "https://www.youtube.com")
            .header("Referer", "https://www.youtube.com/")
            .header("X-Origin", "https://www.youtube.com")
            .header("X-YouTube-Client-Name", "1")
            .header("X-YouTube-Client-Version", WEB_CLIENT_VERSION)
            .header("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.8")

        if (visitorData.isNotBlank()) {
            reqBuilder.header("X-Goog-Visitor-Id", visitorData)
        }

        if (authenticated) {
            val rawCookie = WebViewCookieJar.getMergedCookieHeader(
                "https://www.youtube.com",
                "https://m.youtube.com",
                "https://youtube.com"
            )
            if (rawCookie.isNotBlank()) {
                reqBuilder.header("Cookie", rawCookie)
            }
            AccountHelper.buildYouTubeAuthHeader("https://www.youtube.com")?.let { auth ->
                reqBuilder.header("Authorization", auth)
                reqBuilder.header("X-Goog-AuthUser", "0")
            }
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return ApiResult.Error("YouTube API HTTP ${resp.code}")
            }
            ApiResult.Success(JSONObject(raw))
        }
    }.getOrElse { err ->
        ApiResult.Error(err.localizedMessage ?: "Ошибка сети YouTube", err)
    }

    private fun postPlayer(videoId: String, profile: PlayerProfile): ApiResult<JSONObject> = runCatching {
        val clientObj = JSONObject()
            .put("clientName", profile.name)
            .put("clientVersion", profile.version)
            .put("hl", "ru")
            .put("gl", "RU")
        if (visitorData.isNotBlank()) {
            clientObj.put("visitorData", visitorData)
        }
        profile.extraClientFields.forEach { (k, v) -> clientObj.put(k, v) }

        val payload = JSONObject()
            .put("context", JSONObject().put("client", clientObj))
            .put("videoId", videoId)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)

        val reqBuilder = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(payload.toString().toRequestBody(jsonMedia))
            .header("Content-Type", "application/json")
            .header("User-Agent", profile.userAgent)

        if (visitorData.isNotBlank()) {
            reqBuilder.header("X-Goog-Visitor-Id", visitorData)
        }

        if (profile.sendAuth) {
            val rawCookie = WebViewCookieJar.getMergedCookieHeader(
                "https://www.youtube.com",
                "https://m.youtube.com",
                "https://youtube.com"
            )
            if (rawCookie.isNotBlank()) reqBuilder.header("Cookie", rawCookie)
            AccountHelper.buildYouTubeAuthHeader("https://www.youtube.com")?.let { auth ->
                reqBuilder.header("Authorization", auth)
                reqBuilder.header("X-Goog-AuthUser", "0")
                reqBuilder.header("Origin", "https://www.youtube.com")
                reqBuilder.header("X-Origin", "https://www.youtube.com")
            }
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return ApiResult.Error("YouTube Player HTTP ${resp.code}")
            ApiResult.Success(JSONObject(raw))
        }
    }.getOrElse { err ->
        ApiResult.Error(err.localizedMessage ?: "Ошибка загрузки потока YouTube", err)
    }

    private data class PlayerProfile(
        val name: String,
        val version: String,
        val userAgent: String,
        val extraClientFields: Map<String, Any> = emptyMap(),
        val sendAuth: Boolean = false
    )

    companion object {
        private const val WEB_CLIENT_VERSION = "2.20250601.00.00"
        private const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"

        fun parsePlayerStreams(root: JSONObject, userAgent: String): List<StreamQuality> {
            val streaming = root.optJSONObject("streamingData") ?: return emptyList()
            val results = mutableListOf<StreamQuality>()

            val hls = streaming.optString("hlsManifestUrl")
            if (hls.isNotBlank()) {
                results += StreamQuality(
                    label = "Авто (HLS)",
                    url = hls,
                    mimeType = "application/x-mpegURL",
                    height = 1080,
                    isHls = true,
                    userAgent = userAgent
                )
            }

            val formats = streaming.optJSONArray("formats")
            if (formats != null) {
                for (i in 0 until formats.length()) {
                    val f = formats.optJSONObject(i) ?: continue
                    val url = f.optString("url")
                    if (url.isBlank()) continue
                    val height = f.optInt("height", 0)
                    val label = f.optString("qualityLabel").ifBlank { if (height > 0) "${height}p" else "MP4" }
                    results += StreamQuality(
                        label = label,
                        url = url,
                        mimeType = f.optString("mimeType"),
                        height = height,
                        isHls = false,
                        userAgent = userAgent
                    )
                }
            }

            val adaptive = streaming.optJSONArray("adaptiveFormats")
            if (adaptive != null) {
                var bestAudioUrl = ""
                var bestAudioBitrate = -1
                val videoByHeight = LinkedHashMap<Int, JSONObject>()

                for (i in 0 until adaptive.length()) {
                    val f = adaptive.optJSONObject(i) ?: continue
                    val url = f.optString("url")
                    if (url.isBlank()) continue
                    val mime = f.optString("mimeType")
                    if (mime.startsWith("audio/")) {
                        val br = f.optInt("bitrate", 0)
                        val preferMp4a = mime.contains("mp4a")
                        val score = br + if (preferMp4a) 50_000 else 0
                        if (score > bestAudioBitrate) {
                            bestAudioBitrate = score
                            bestAudioUrl = url
                        }
                    } else if (mime.startsWith("video/mp4")) {
                        val h = f.optInt("height", 0)
                        if (h in listOf(360, 480, 720, 1080, 1440, 2160)) {
                            val existing = videoByHeight[h]
                            if (existing == null || f.optInt("bitrate", 0) > existing.optInt("bitrate", 0)) {
                                videoByHeight[h] = f
                            }
                        }
                    }
                }

                if (bestAudioUrl.isNotBlank()) {
                    videoByHeight.entries
                        .sortedByDescending { it.key }
                        .forEach { (h, f) ->
                            val alreadyMuxed = results.any { !it.isHls && it.audioUrl == null && it.height == h }
                            if (!alreadyMuxed) {
                                results += StreamQuality(
                                    label = f.optString("qualityLabel").ifBlank { "${h}p" },
                                    url = f.optString("url"),
                                    mimeType = f.optString("mimeType"),
                                    audioUrl = bestAudioUrl,
                                    height = h,
                                    isHls = false,
                                    userAgent = userAgent
                                )
                            }
                        }
                }
            }

            return results
                .distinctBy { "${it.isHls}:${it.height}:${it.audioUrl != null}" }
                .sortedWith(
                    compareByDescending<StreamQuality> { it.isHls }
                        .thenByDescending { it.audioUrl == null }
                        .thenByDescending { it.height }
                )
        }

        /**
         * Recursively collects unique VideoItems from InnerTube browse/search/next payloads,
         * including both classic renderers and 2025/2026 lockupViewModel cards.
         */
        fun parseInnerTubeVideos(node: Any?, limit: Int = 50): List<VideoItem> {
            val out = LinkedHashMap<String, VideoItem>()
            collectVideos(node, out, limit)
            return out.values.toList()
        }

        private fun collectVideos(node: Any?, out: LinkedHashMap<String, VideoItem>, limit: Int) {
            if (node == null || out.size >= limit) return
            when (node) {
                is JSONObject -> {
                    for (key in listOf("videoRenderer", "compactVideoRenderer", "gridVideoRenderer", "playlistVideoRenderer", "reelItemRenderer")) {
                        val vr = node.optJSONObject(key)
                        if (vr != null) {
                            parseVideoRenderer(vr)?.let { out.putIfAbsent(it.id, it) }
                            if (out.size >= limit) return
                        }
                    }
                    node.optJSONObject("lockupViewModel")?.let { lockup ->
                        parseLockupViewModel(lockup)?.let { out.putIfAbsent(it.id, it) }
                        if (out.size >= limit) return
                    }
                    val iter = node.keys()
                    while (iter.hasNext() && out.size < limit) {
                        val k = iter.next()
                        collectVideos(node.opt(k), out, limit)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        if (out.size >= limit) return
                        collectVideos(node.opt(i), out, limit)
                    }
                }
            }
        }

        private fun parseLockupViewModel(lockup: JSONObject): VideoItem? {
            val id = lockup.optString("contentId")
            if (id.length < 10 || id.startsWith("PL") || id.startsWith("VL")) return null
            val contentType = lockup.optString("contentType")
            if (contentType.isNotBlank() && !contentType.contains("VIDEO", ignoreCase = true)) return null
            val meta = lockup.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel") ?: return null
            val title = readText(meta.optJSONObject("title"))
            if (title.isBlank()) return null

            val rows = meta.optJSONObject("metadata")
                ?.optJSONObject("contentMetadataViewModel")
                ?.optJSONArray("metadataRows")
            val channelName = rows?.optJSONObject(0)
                ?.optJSONArray("metadataParts")
                ?.optJSONObject(0)
                ?.optJSONObject("text")
                ?.optString("content")
                .orEmpty()
            val metaParts2 = rows?.optJSONObject(1)?.optJSONArray("metadataParts")
            val views = metaParts2?.optJSONObject(0)?.optJSONObject("text")?.optString("content").orEmpty()
            val published = metaParts2?.optJSONObject(1)?.optJSONObject("text")?.optString("content").orEmpty()

            val thumb = extractLastThumbnailUrl(
                lockup.optJSONObject("contentImage")
                    ?.optJSONObject("thumbnailViewModel")
                    ?.optJSONObject("image")
            ).ifBlank { "https://i.ytimg.com/vi/$id/hqdefault.jpg" }

            val avatar = extractLastThumbnailUrl(
                meta.optJSONObject("image")
                    ?.optJSONObject("decoratedAvatarViewModel")
                    ?.optJSONObject("avatar")
                    ?.optJSONObject("avatarViewModel")
                    ?.optJSONObject("image")
            )

            return VideoItem(
                id = id,
                platform = VideoPlatform.YOUTUBE,
                title = title,
                channelName = channelName,
                channelAvatarUrl = avatar,
                thumbnailUrl = thumb,
                viewsText = views,
                publishedText = published
            )
        }

        private fun parseVideoRenderer(vr: JSONObject): VideoItem? {
            val id = vr.optString("videoId")
            if (id.length < 6) return null
            val title = readText(vr.optJSONObject("title"))
                .ifBlank { readText(vr.optJSONObject("headline")) }
            if (title.isBlank()) return null

            val ownerObj = vr.optJSONObject("ownerText")
                ?: vr.optJSONObject("longBylineText")
                ?: vr.optJSONObject("shortBylineText")
            val channelName = readText(ownerObj)
            val channelId = extractBrowseId(ownerObj)
            val thumb = extractLastThumbnailUrl(vr.optJSONObject("thumbnail"))
                .ifBlank { "https://i.ytimg.com/vi/$id/hqdefault.jpg" }
            val avatar = extractLastThumbnailUrl(
                vr.optJSONObject("channelThumbnailSupportedRenderers")
                    ?.optJSONObject("channelThumbnailWithLinkRenderer")
                    ?.optJSONObject("thumbnail")
            )
            val lengthText = readText(vr.optJSONObject("lengthText"))
            val isLive = lengthText.isBlank() && (
                vr.toString().contains("\"style\":\"LIVE\"") ||
                    readText(vr.optJSONObject("viewCountText")).contains("смотрят", ignoreCase = true)
                )
            val views = readText(vr.optJSONObject("shortViewCountText"))
                .ifBlank { readText(vr.optJSONObject("viewCountText")) }
            val published = readText(vr.optJSONObject("publishedTimeText"))

            return VideoItem(
                id = id,
                platform = VideoPlatform.YOUTUBE,
                title = title,
                channelName = channelName,
                channelId = channelId,
                channelAvatarUrl = avatar,
                thumbnailUrl = thumb,
                durationText = if (isLive) "ЭФИР" else lengthText,
                durationSec = parseDurationText(lengthText),
                viewsText = views,
                publishedText = published,
                isLive = isLive
            )
        }

        private fun readText(obj: JSONObject?): String {
            if (obj == null) return ""
            val simple = obj.optString("simpleText")
            if (simple.isNotBlank()) return simple
            val content = obj.optString("content")
            if (content.isNotBlank()) return content
            val runs = obj.optJSONArray("runs") ?: return ""
            return buildString {
                for (i in 0 until runs.length()) {
                    append(runs.optJSONObject(i)?.optString("text").orEmpty())
                }
            }.trim()
        }

        private fun extractBrowseId(obj: JSONObject?): String {
            val runs = obj?.optJSONArray("runs") ?: return ""
            return runs.optJSONObject(0)
                ?.optJSONObject("navigationEndpoint")
                ?.optJSONObject("browseEndpoint")
                ?.optString("browseId")
                .orEmpty()
        }

        private fun extractLastThumbnailUrl(thumbObj: JSONObject?): String {
            val arr = thumbObj?.optJSONArray("thumbnails")
                ?: thumbObj?.optJSONArray("sources")
                ?: return ""
            if (arr.length() == 0) return ""
            val raw = arr.optJSONObject(arr.length() - 1)?.optString("url").orEmpty()
            return if (raw.startsWith("//")) "https:$raw" else raw
        }

        private fun findFirstObject(node: Any?, key: String): JSONObject? {
            if (node == null) return null
            when (node) {
                is JSONObject -> {
                    node.optJSONObject(key)?.let { return it }
                    val iter = node.keys()
                    while (iter.hasNext()) {
                        findFirstObject(node.opt(iter.next()), key)?.let { return it }
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        findFirstObject(node.opt(i), key)?.let { return it }
                    }
                }
            }
            return null
        }

        private fun parseDurationText(raw: String): Long {
            if (raw.isBlank() || !raw.contains(':')) return 0L
            val parts = raw.split(':').mapNotNull { it.trim().toLongOrNull() }
            return when (parts.size) {
                2 -> parts[0] * 60 + parts[1]
                3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                else -> 0L
            }
        }
    }
}
