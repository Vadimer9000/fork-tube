package ru.forktube.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * YouTube InnerTube JSON API client with:
 * - Primary stream extraction via [NewPipeYouTubeExtractor] (signature & `n`-param deciphering)
 * - Clean InnerTube fallback rotating unauthenticated native clients (IOS / ANDROID_VR / ANDROID / TV_EMBED)
 *   before authenticated WEB/MWEB, with strictly isolated per-stream HTTP headers
 * - Paged Home/Subscriptions/History/Channel/Search with dynamic chips, filters, autocomplete, and comments
 */
class YouTubeInnerTubeClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build(),
    private val primaryExtractor: StreamExtractor? = runCatching { NewPipeYouTubeExtractor(client) }.getOrNull()
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    @Volatile
    private var visitorData: String = ""

    suspend fun fetchHome(
        category: FeedCategory? = null,
        continuation: String? = null
    ): ApiResult<PagedFeed> = withContext(Dispatchers.IO) {
        if (!continuation.isNullOrBlank()) {
            val res = postWeb("browse", JSONObject().put("continuation", continuation), authenticated = true)
            return@withContext when (res) {
                is ApiResult.Success -> {
                    captureVisitorData(res.data)
                    ApiResult.Success(
                        PagedFeed(
                            items = parseInnerTubeVideos(res.data),
                            continuationToken = extractContinuationToken(res.data)
                        )
                    )
                }
                is ApiResult.Error -> res
            }
        }

        // Handle virtual categories via targeted browse/search
        if (category != null && category.id != "all") {
            when (category.id) {
                "subscriptions" -> {
                    val sub = fetchSubscriptions()
                    return@withContext sub
                }
                "live" -> return@withContext searchPaged("прямой эфир", SearchFilters(type = SearchType.LIVE))
                "new" -> return@withContext searchPaged("новое видео", SearchFilters(sort = SearchSort.DATE))
                "gaming" -> return@withContext searchPaged("игры прохождение", SearchFilters(sort = SearchSort.RELEVANCE))
                "music" -> return@withContext searchPaged("музыка новинки", SearchFilters(sort = SearchSort.RELEVANCE))
                "auto" -> return@withContext searchPaged("автомобили обзоры", SearchFilters(sort = SearchSort.RELEVANCE))
                else -> if (category.browseParams.isNotBlank()) {
                    val res = postWeb(
                        "browse",
                        JSONObject().put("browseId", "FEwhat_to_watch").put("params", category.browseParams),
                        authenticated = true
                    )
                    if (res is ApiResult.Success) {
                        val items = parseInnerTubeVideos(res.data)
                        if (items.isNotEmpty()) {
                            return@withContext ApiResult.Success(
                                PagedFeed(
                                    items = items,
                                    continuationToken = extractContinuationToken(res.data),
                                    dynamicCategories = parseFilterChips(res.data)
                                )
                            )
                        }
                    }
                }
            }
        }

        val browseIds = listOf("FEwhat_to_watch", "FEtrending")
        var lastError = "Не удалось загрузить ленту YouTube"
        for (browseId in browseIds) {
            val res = postWeb("browse", JSONObject().put("browseId", browseId), authenticated = true)
            if (res is ApiResult.Success) {
                captureVisitorData(res.data)
                val items = parseInnerTubeVideos(res.data)
                if (items.isNotEmpty()) {
                    return@withContext ApiResult.Success(
                        PagedFeed(
                            items = items,
                            continuationToken = extractContinuationToken(res.data),
                            dynamicCategories = parseFilterChips(res.data)
                        )
                    )
                }
            } else if (res is ApiResult.Error) {
                lastError = res.message
            }
        }
        val fallback = searchPaged("популярное сегодня")
        if (fallback is ApiResult.Success && fallback.data.items.isNotEmpty()) return@withContext fallback
        ApiResult.Error(lastError)
    }

    suspend fun fetchSubscriptions(continuation: String? = null): ApiResult<PagedFeed> = withContext(Dispatchers.IO) {
        if (!AccountHelper.isSignedIn(VideoPlatform.YOUTUBE)) {
            return@withContext ApiResult.Success(PagedFeed(emptyList()))
        }
        val payload = if (!continuation.isNullOrBlank()) {
            JSONObject().put("continuation", continuation)
        } else {
            JSONObject().put("browseId", "FEsubscriptions")
        }
        when (val res = postWeb("browse", payload, authenticated = true)) {
            is ApiResult.Success -> {
                captureVisitorData(res.data)
                ApiResult.Success(
                    PagedFeed(
                        items = parseInnerTubeVideos(res.data, limit = 60),
                        continuationToken = extractContinuationToken(res.data)
                    )
                )
            }
            is ApiResult.Error -> res
        }
    }

    suspend fun fetchAccountHistory(): ApiResult<List<VideoItem>> = withContext(Dispatchers.IO) {
        if (!AccountHelper.isSignedIn(VideoPlatform.YOUTUBE)) {
            return@withContext ApiResult.Success(emptyList())
        }
        when (val res = postWeb("browse", JSONObject().put("browseId", "FEhistory"), authenticated = true)) {
            is ApiResult.Success -> {
                captureVisitorData(res.data)
                ApiResult.Success(parseInnerTubeVideos(res.data, limit = 60))
            }
            is ApiResult.Error -> res
        }
    }

    suspend fun search(query: String, filters: SearchFilters = SearchFilters()): ApiResult<List<VideoItem>> =
        when (val res = searchPaged(query, filters)) {
            is ApiResult.Success -> ApiResult.Success(res.data.items)
            is ApiResult.Error -> res
        }

    suspend fun searchPaged(
        query: String,
        filters: SearchFilters = SearchFilters(),
        continuation: String? = null
    ): ApiResult<PagedFeed> = withContext(Dispatchers.IO) {
        val body = if (!continuation.isNullOrBlank()) {
            JSONObject().put("continuation", continuation)
        } else {
            JSONObject().put("query", query.trim()).apply {
                buildYouTubeSearchParams(filters)?.let { put("params", it) }
            }
        }
        when (val res = postWeb("search", body, authenticated = true)) {
            is ApiResult.Success -> ApiResult.Success(
                PagedFeed(
                    items = parseInnerTubeVideos(res.data),
                    continuationToken = extractContinuationToken(res.data)
                )
            )
            is ApiResult.Error -> res
        }
    }

    suspend fun fetchSearchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        runCatching {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val url = "https://suggestqueries.google.com/complete/search?client=youtube&ds=yt&hl=ru&q=$encoded"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", WEB_USER_AGENT)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val raw = resp.body?.string().orEmpty()
                parseSuggestResponse(raw)
            }
        }.getOrDefault(emptyList())
    }

    suspend fun fetchChannel(channelId: String, continuation: String? = null): ApiResult<ChannelDetails> =
        withContext(Dispatchers.IO) {
            val body = if (!continuation.isNullOrBlank()) {
                JSONObject().put("continuation", continuation)
            } else {
                JSONObject()
                    .put("browseId", channelId)
                    .put("params", "EgZ2aWRlb3PyBgQKAjoA")
            }
            when (val res = postWeb("browse", body, authenticated = true)) {
                is ApiResult.Success -> {
                    val root = res.data
                    val meta = root.optJSONObject("metadata")?.optJSONObject("channelMetadataRenderer")
                    val header = root.optJSONObject("header")
                    val c4 = header?.optJSONObject("c4TabbedHeaderRenderer")
                    val pageHeader = header?.optJSONObject("pageHeaderRenderer")
                    val name = meta?.optString("title").orEmpty()
                        .ifBlank { c4?.optString("title").orEmpty() }
                        .ifBlank { pageHeader?.optString("pageTitle").orEmpty() }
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
                            videos = videos,
                            continuationToken = extractContinuationToken(root)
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

    suspend fun fetchComments(
        videoId: String,
        continuationToken: String? = null,
        sortNewest: Boolean = false
    ): ApiResult<CommentsPage> = withContext(Dispatchers.IO) {
        val token = continuationToken?.takeIf { it.isNotBlank() } ?: run {
            val nextRes = postWeb("next", JSONObject().put("videoId", videoId), authenticated = true)
            if (nextRes !is ApiResult.Success) return@withContext ApiResult.Error("Не удалось загрузить комментарии")
            val tokens = extractCommentsContinuationTokens(nextRes.data)
            if (sortNewest && tokens.size > 1) tokens[1] else tokens.firstOrNull()
        } ?: return@withContext ApiResult.Success(CommentsPage(emptyList(), null))

        when (val res = postWeb("next", JSONObject().put("continuation", token), authenticated = true)) {
            is ApiResult.Success -> ApiResult.Success(parseCommentsResponse(res.data))
            is ApiResult.Error -> res
        }
    }

    suspend fun fetchVideoDetails(
        videoId: String,
        forceInnerTubeOnly: Boolean = false,
        preferredSourceClient: String? = null
    ): ApiResult<VideoDetails> = withContext(Dispatchers.IO) {
        val fallbackWebUrl = "https://m.youtube.com/watch?v=$videoId"
        val collectedQualities = mutableListOf<StreamQuality>()
        var collectedSubtitles: List<SubtitleTrack> = emptyList()
        var extractedMeta: StreamExtractionResult? = null
        var loginRequired = false
        var playabilityStatus = ""
        var lastError = ""

        // 1. Primary path: NewPipeExtractor (signature + n-param deciphering, DASH/HLS/adaptive 1080p+)
        if (!forceInnerTubeOnly && primaryExtractor != null && preferredSourceClient != "InnerTube") {
            when (val npRes = primaryExtractor.extract(videoId)) {
                is ApiResult.Success -> {
                    val data = npRes.data
                    extractedMeta = data
                    collectedQualities.addAll(data.qualities)
                    collectedSubtitles = data.subtitles
                    playabilityStatus = data.playabilityStatus
                    loginRequired = data.loginRequired
                }
                is ApiResult.Error -> {
                    lastError = npRes.message
                    if (npRes.message.contains("sign in", true) || npRes.message.contains("LOGIN_REQUIRED", true)) {
                        loginRequired = true
                    }
                }
            }
        }

        // 2. Fallback path: InnerTube client rotation with strictly isolated per-client headers/cookies
        val shouldTryInnerTube = collectedQualities.isEmpty() ||
            forceInnerTubeOnly ||
            preferredSourceClient == "InnerTube" ||
            collectedQualities.all { it.height in 1..360 && !it.isHls && !it.isDash }

        if (shouldTryInnerTube) {
            val innerRes = extractViaInnerTube(videoId, preferredSourceClient)
            if (innerRes is ApiResult.Success) {
                val data = innerRes.data
                if (extractedMeta == null) extractedMeta = data
                collectedQualities.addAll(data.qualities)
                if (collectedSubtitles.isEmpty()) collectedSubtitles = data.subtitles
                if (playabilityStatus.isBlank()) playabilityStatus = data.playabilityStatus
                if (collectedQualities.isNotEmpty() && data.playabilityStatus == "OK") {
                    loginRequired = false
                } else if (data.loginRequired) {
                    loginRequired = true
                }
            } else if (innerRes is ApiResult.Error) {
                if (lastError.isBlank()) lastError = innerRes.message
                if (innerRes.message.contains("LOGIN_REQUIRED", true)) loginRequired = true
            }
        }

        val finalQualities = collectedQualities
            .distinctBy { "${it.sourceClient}:${it.kind}:${it.height}:${it.url}" }
            .sortedWith(
                compareByDescending<StreamQuality> { it.isHls || it.isDash }
                    .thenByDescending { it.height }
                    .thenByDescending { it.sourceClient == "NewPipeExtractor" }
                    .thenByDescending { it.audioUrl != null }
            )

        // 3. Enrich metadata, likes, description, comments token, related videos from InnerTube /next
        val nextRes = postWeb("next", JSONObject().put("videoId", videoId), authenticated = true)
        var description = extractedMeta?.description.orEmpty()
        var likesText = if ((extractedMeta?.likeCount ?: 0L) > 0L) formatCompactCount(extractedMeta!!.likeCount) else ""
        var subsText = extractedMeta?.subscribersText.orEmpty()
        var channelAvatar = extractedMeta?.channelAvatarUrl.orEmpty()
        var publishedRaw = extractedMeta?.publishedRaw.orEmpty()
        var related: List<VideoItem> = extractedMeta?.related.orEmpty()
        var commentsToken: String? = null

        if (nextRes is ApiResult.Success) {
            val nextRoot = nextRes.data
            val primary = findFirstObject(nextRoot, "videoPrimaryInfoRenderer")
            val secondary = findFirstObject(nextRoot, "videoSecondaryInfoRenderer")
            val owner = secondary?.optJSONObject("owner")?.optJSONObject("videoOwnerRenderer")
            val nextAvatar = extractLastThumbnailUrl(owner?.optJSONObject("thumbnail"))
            if (nextAvatar.isNotBlank()) channelAvatar = nextAvatar
            val nextSubs = readText(owner?.optJSONObject("subscriberCountText"))
            if (nextSubs.isNotBlank()) subsText = nextSubs
            val fullDesc = readText(secondary?.optJSONObject("attributedDescription"))
                .ifBlank { readText(secondary?.optJSONObject("description")) }
            if (fullDesc.isNotBlank()) description = fullDesc
            val pubText = readText(primary?.optJSONObject("relativeDateText"))
                .ifBlank { readText(primary?.optJSONObject("dateText")) }
            if (pubText.isNotBlank()) publishedRaw = pubText
            val likeBtn = findFirstObject(primary, "segmentedLikeDislikeButtonViewModel")
            val nextLikes = likeBtn?.optJSONObject("likeButtonViewModel")
                ?.optJSONObject("likeButtonViewModel")
                ?.optJSONObject("toggleButtonViewModel")
                ?.optJSONObject("toggleButtonViewModel")
                ?.optJSONObject("defaultButtonViewModel")
                ?.optJSONObject("buttonViewModel")
                ?.optString("title")
                .orEmpty()
            if (nextLikes.isNotBlank()) likesText = nextLikes
            commentsToken = extractCommentsContinuationTokens(nextRoot).firstOrNull()
            if (related.isEmpty()) {
                val secondaryResults = nextRoot
                    .optJSONObject("contents")
                    ?.optJSONObject("twoColumnWatchNextResults")
                    ?.optJSONObject("secondaryResults")
                related = parseInnerTubeVideos(secondaryResults ?: nextRoot)
                    .filter { it.id != videoId }
                    .take(24)
            }
        }

        if (extractedMeta == null && finalQualities.isEmpty()) {
            return@withContext ApiResult.Error(lastError.ifBlank { "Не удалось получить данные видео YouTube" })
        }

        val (safeLive, safeDur) = resolveIsLiveAndDuration(
            explicitLive = extractedMeta?.isLive == true,
            rawDurationSec = extractedMeta?.durationSec ?: 0L
        )
        val viewCount = extractedMeta?.viewCount ?: 0L
        val item = VideoItem(
            id = videoId,
            platform = VideoPlatform.YOUTUBE,
            title = extractedMeta?.title.orEmpty().ifBlank { "Видео YouTube" },
            channelName = extractedMeta?.author.orEmpty(),
            channelId = extractedMeta?.channelId.orEmpty(),
            channelAvatarUrl = channelAvatar,
            thumbnailUrl = extractedMeta?.thumbnailUrl.orEmpty()
                .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" },
            durationText = formatDurationBadge(safeLive, safeDur),
            durationSec = safeDur,
            viewsText = formatViewsLabel(viewCount),
            publishedText = RelativeDateFormatter.format(publishedRaw),
            publishedRaw = publishedRaw,
            likesText = likesText,
            isLive = safeLive,
            isShort = extractedMeta?.isShort == true
        )

        ApiResult.Success(
            VideoDetails(
                item = item,
                description = description,
                likesText = likesText,
                subscribersText = subsText,
                qualities = finalQualities,
                subtitles = collectedSubtitles,
                related = related,
                fallbackWebUrl = fallbackWebUrl,
                playabilityStatus = playabilityStatus,
                loginRequired = loginRequired,
                commentsContinuation = commentsToken
            )
        )
    }

    private fun extractViaInnerTube(
        videoId: String,
        preferredSourceClient: String? = null
    ): ApiResult<StreamExtractionResult> {
        val signedIn = AccountHelper.isSignedIn(VideoPlatform.YOUTUBE)
        val profiles = buildInnerTubePlayerProfiles(signedIn, preferredSourceClient)

        val collected = mutableListOf<StreamQuality>()
        var collectedSubs: List<SubtitleTrack> = emptyList()
        var videoDetailsJson: JSONObject? = null
        var lastPlayability = ""
        var lastError = ""
        var sawLoginRequired = false

        for (profile in profiles) {
            val started = System.currentTimeMillis()
            val res = postPlayer(videoId, profile)
            val latency = System.currentTimeMillis() - started
            when (res) {
                is ApiResult.Success -> {
                    val root = res.data
                    val ps = root.optJSONObject("playabilityStatus")
                    val status = ps?.optString("status").orEmpty()
                    val reason = ps?.optString("reason").orEmpty()
                    lastPlayability = status
                    if (status.equals("LOGIN_REQUIRED", ignoreCase = true)) {
                        sawLoginRequired = true
                    }
                    if (videoDetailsJson == null) videoDetailsJson = root.optJSONObject("videoDetails")

                    val rawFlags = inspectRawFormatFlags(root)
                    val parsedHeaders = buildPlaybackHeaders(profile, includeCookies = profile.sendAuth)
                    val parsed = parsePlayerStreams(
                        root = root,
                        userAgent = profile.userAgent,
                        headers = parsedHeaders,
                        sourceClient = profile.name,
                        withAuth = profile.sendAuth
                    )
                    if (collectedSubs.isEmpty()) {
                        collectedSubs = parseCaptionTracks(root, parsedHeaders)
                    }
                    val first = parsed.firstOrNull()
                    PlaybackDiagnostics.record(
                        PlaybackDiagnosticEntry(
                            timestampMs = System.currentTimeMillis(),
                            platform = VideoPlatform.YOUTUBE,
                            videoId = videoId,
                            stage = PlaybackEventStage.EXTRACTION,
                            sourceClient = profile.name,
                            streamType = first?.kind?.label ?: "none",
                            quality = first?.shortLabel ?: "-",
                            httpCode = 200,
                            playabilityStatus = status.ifBlank { "UNKNOWN" },
                            withAuth = profile.sendAuth,
                            hasSignature = rawFlags.hasSignature,
                            hasNParam = rawFlags.hasNParam,
                            streamHost = first?.url.orEmpty(),
                            latencyMs = latency,
                            ok = parsed.isNotEmpty(),
                            note = if (parsed.isNotEmpty()) "streams=${parsed.size}" else PlaybackDiagnostics.sanitizeText(reason)
                        )
                    )
                    if (parsed.isNotEmpty()) {
                        collected.addAll(parsed)
                        // Stop once we have HLS/DASH or HD stream (>= 720p)
                        if (collected.any { it.isHls || it.isDash || it.height >= 720 }) break
                    } else if (reason.isNotBlank()) {
                        lastError = reason
                    }
                }
                is ApiResult.Error -> {
                    val code = Regex("""HTTP (\d{3})""").find(res.message)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    PlaybackDiagnostics.record(
                        PlaybackDiagnosticEntry(
                            timestampMs = System.currentTimeMillis(),
                            platform = VideoPlatform.YOUTUBE,
                            videoId = videoId,
                            stage = PlaybackEventStage.EXTRACTION,
                            sourceClient = profile.name,
                            streamType = "-",
                            quality = "-",
                            httpCode = code,
                            playabilityStatus = "HTTP_ERROR",
                            withAuth = profile.sendAuth,
                            latencyMs = latency,
                            ok = false,
                            note = PlaybackDiagnostics.sanitizeText(res.message)
                        )
                    )
                    lastError = res.message
                }
            }
        }

        val vd = videoDetailsJson
        if (collected.isEmpty() && vd == null) {
            val errText = if (sawLoginRequired) "LOGIN_REQUIRED: ${lastError.ifBlank { "требуется вход" }}" else lastError.ifBlank { "Потоки YouTube не найдены" }
            return ApiResult.Error(errText)
        }

        val (safeLive, safeDur) = resolveIsLiveAndDuration(
            explicitLive = vd?.optBoolean("isLiveContent", false) == true,
            rawDurationSec = vd?.optString("lengthSeconds")?.toLongOrNull() ?: 0L
        )
        return ApiResult.Success(
            StreamExtractionResult(
                qualities = collected,
                subtitles = collectedSubs,
                title = vd?.optString("title").orEmpty(),
                description = vd?.optString("shortDescription").orEmpty(),
                author = vd?.optString("author").orEmpty(),
                channelId = vd?.optString("channelId").orEmpty(),
                thumbnailUrl = extractLastThumbnailUrl(vd?.optJSONObject("thumbnail")),
                durationSec = safeDur,
                viewCount = vd?.optString("viewCount")?.toLongOrNull() ?: 0L,
                isLive = safeLive,
                playabilityStatus = lastPlayability,
                loginRequired = collected.isEmpty() && sawLoginRequired,
                errorReason = lastError,
                sourceClient = collected.firstOrNull()?.sourceClient ?: "InnerTube"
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
        ApiResult.Error(PlaybackDiagnostics.sanitizeText(err.localizedMessage ?: "Ошибка сети YouTube"), err)
    }

    private fun postPlayer(videoId: String, profile: PlayerProfile): ApiResult<JSONObject> = runCatching {
        val clientObj = JSONObject()
            .put("clientName", profile.name)
            .put("clientVersion", profile.version)
            .put("hl", "ru")
            .put("gl", "RU")
        // Do NOT leak WEB visitorData into native app clients (IOS / ANDROID_VR / ANDROID)
        if (profile.isWeb && visitorData.isNotBlank()) {
            clientObj.put("visitorData", visitorData)
        }
        profile.extraClientFields.forEach { (k, v) -> clientObj.put(k, v) }

        val contextObj = JSONObject().put("client", clientObj)
        if (profile.name == "TVHTML5_SIMPLY_EMBEDDED_PLAYER") {
            contextObj.put(
                "thirdParty",
                JSONObject().put("embedUrl", "https://www.youtube.com/watch?v=$videoId")
            )
        }

        val payload = JSONObject()
            .put("context", contextObj)
            .put("videoId", videoId)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)

        val headers = buildInnerTubePlayerHeaders(
            clientName = profile.name,
            clientIdHeader = profile.clientIdHeader,
            clientVersion = profile.version,
            userAgent = profile.userAgent,
            isWeb = profile.isWeb,
            sendAuth = profile.sendAuth,
            originUrl = profile.originUrl,
            cookieHeader = if (profile.sendAuth) {
                WebViewCookieJar.getMergedCookieHeader(
                    "https://www.youtube.com",
                    "https://m.youtube.com",
                    "https://youtube.com"
                )
            } else "",
            authHeader = if (profile.sendAuth) AccountHelper.buildYouTubeAuthHeader("https://www.youtube.com") else null
        )

        val reqBuilder = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(payload.toString().toRequestBody(jsonMedia))
            .header("Content-Type", "application/json")
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }

        if (profile.isWeb && visitorData.isNotBlank()) {
            reqBuilder.header("X-Goog-Visitor-Id", visitorData)
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return ApiResult.Error("YouTube Player HTTP ${resp.code}")
            ApiResult.Success(JSONObject(raw))
        }
    }.getOrElse { err ->
        ApiResult.Error(PlaybackDiagnostics.sanitizeText(err.localizedMessage ?: "Ошибка загрузки потока YouTube"), err)
    }

    private fun buildPlaybackHeaders(profile: PlayerProfile, includeCookies: Boolean): Map<String, String> =
        buildStreamPlaybackHeaders(
            platform = VideoPlatform.YOUTUBE,
            isWebClient = profile.isWeb,
            originUrl = profile.originUrl,
            userAgent = profile.userAgent,
            cookieHeader = if (includeCookies && profile.sendAuth) {
                WebViewCookieJar.getMergedCookieHeader(
                    "https://www.youtube.com",
                    "https://m.youtube.com",
                    "https://youtube.com"
                )
            } else ""
        )

    private fun buildInnerTubePlayerProfiles(
        signedIn: Boolean,
        preferredSourceClient: String?
    ): List<PlayerProfile> {
        val list = mutableListOf(
            PlayerProfile(
                name = "ANDROID_VR",
                clientIdHeader = "28",
                version = "1.65.10",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                extraClientFields = mapOf(
                    "deviceMake" to "Oculus",
                    "deviceModel" to "Quest 3",
                    "androidSdkVersion" to 32,
                    "osName" to "Android",
                    "osVersion" to "12L"
                ),
                isWeb = false,
                sendAuth = false
            ),
            PlayerProfile(
                name = "IOS",
                clientIdHeader = "5",
                version = "20.11.6",
                userAgent = "com.google.ios.youtube/20.11.6 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)",
                extraClientFields = mapOf(
                    "deviceMake" to "Apple",
                    "deviceModel" to "iPhone16,2",
                    "osName" to "iOS",
                    "osVersion" to "18.3.2"
                ),
                isWeb = false,
                sendAuth = false
            ),
            PlayerProfile(
                name = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                clientIdHeader = "85",
                version = "2.0",
                userAgent = "Mozilla/5.0 (SMART-TV; Linux; Tizen 6.0) AppleWebKit/538.1 (KHTML, like Gecko) Version/6.0 TV Safari/538.1",
                isWeb = true,
                sendAuth = false,
                originUrl = "https://www.youtube.com"
            ),
            PlayerProfile(
                name = "ANDROID",
                clientIdHeader = "3",
                version = "20.10.38",
                userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 14; ru_RU) gzip",
                extraClientFields = mapOf(
                    "androidSdkVersion" to 34,
                    "osName" to "Android",
                    "osVersion" to "14"
                ),
                isWeb = false,
                sendAuth = false
            )
        )
        if (signedIn) {
            list += PlayerProfile(
                name = "MWEB",
                clientIdHeader = "2",
                version = "2.20250601.00.00",
                userAgent = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Mobile Safari/537.36",
                extraClientFields = mapOf("osName" to "Android", "osVersion" to "14"),
                isWeb = true,
                sendAuth = true,
                originUrl = "https://m.youtube.com"
            )
            list += PlayerProfile(
                name = "WEB",
                clientIdHeader = "1",
                version = WEB_CLIENT_VERSION,
                userAgent = WEB_USER_AGENT,
                isWeb = true,
                sendAuth = true,
                originUrl = "https://www.youtube.com"
            )
        }
        return if (!preferredSourceClient.isNullOrBlank()) {
            list.sortedByDescending { it.name.equals(preferredSourceClient, ignoreCase = true) }
        } else list
    }

    private data class PlayerProfile(
        val name: String,
        val clientIdHeader: String,
        val version: String,
        val userAgent: String,
        val extraClientFields: Map<String, Any> = emptyMap(),
        val isWeb: Boolean = false,
        val sendAuth: Boolean = false,
        val originUrl: String = ""
    )

    data class RawFormatFlags(
        val hasSignature: Boolean = false,
        val hasNParam: Boolean = false
    )

    companion object {
        const val WEB_CLIENT_VERSION = "2.20250601.00.00"
        const val WEB_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"

        val DEFAULT_CATEGORIES: List<FeedCategory> = listOf(
            FeedCategory("all", "Все", VideoPlatform.YOUTUBE),
            FeedCategory("subscriptions", "Подписки", VideoPlatform.YOUTUBE),
            FeedCategory("new", "Новое", VideoPlatform.YOUTUBE),
            FeedCategory("gaming", "Игры", VideoPlatform.YOUTUBE),
            FeedCategory("music", "Музыка", VideoPlatform.YOUTUBE),
            FeedCategory("auto", "Авто", VideoPlatform.YOUTUBE),
            FeedCategory("live", "Трансляции", VideoPlatform.YOUTUBE)
        )

        /**
         * Builds strictly isolated headers for `/youtubei/v1/player` requests.
         * Native clients (IOS / ANDROID_VR / ANDROID) NEVER receive web Cookie, Origin, or Referer.
         */
        fun buildInnerTubePlayerHeaders(
            clientName: String,
            clientIdHeader: String,
            clientVersion: String,
            userAgent: String,
            isWeb: Boolean,
            sendAuth: Boolean,
            originUrl: String = "",
            cookieHeader: String = "",
            authHeader: String? = null
        ): Map<String, String> = buildMap {
            put("User-Agent", userAgent)
            put("X-YouTube-Client-Name", clientIdHeader)
            put("X-YouTube-Client-Version", clientVersion)
            put("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.8")
            if (isWeb && originUrl.isNotBlank()) {
                put("Origin", originUrl)
                put("Referer", "${originUrl.trimEnd('/')}/")
                put("X-Origin", originUrl)
            }
            if (sendAuth && isWeb && cookieHeader.isNotBlank()) {
                put("Cookie", cookieHeader)
            }
            if (sendAuth && !authHeader.isNullOrBlank()) {
                put("Authorization", authHeader)
                put("X-Goog-AuthUser", "0")
            }
        }

        /**
         * Builds strictly isolated headers for ExoPlayer media segment/manifest requests.
         * Prevents leaking web Cookie/Referer onto native YouTube streams or cross-platform streams.
         */
        fun buildStreamPlaybackHeaders(
            platform: VideoPlatform,
            isWebClient: Boolean,
            originUrl: String = "",
            userAgent: String? = null,
            cookieHeader: String = ""
        ): Map<String, String> = buildMap {
            if (!userAgent.isNullOrBlank()) put("User-Agent", userAgent)
            put("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.8")
            when (platform) {
                VideoPlatform.RUTUBE -> {
                    put("Origin", "https://rutube.ru")
                    put("Referer", "https://rutube.ru/")
                    if (cookieHeader.isNotBlank()) put("Cookie", cookieHeader)
                }
                VideoPlatform.YOUTUBE -> {
                    if (isWebClient && originUrl.isNotBlank()) {
                        put("Origin", originUrl)
                        put("Referer", "${originUrl.trimEnd('/')}/")
                        if (cookieHeader.isNotBlank()) put("Cookie", cookieHeader)
                    }
                }
            }
        }

        fun inspectRawFormatFlags(root: JSONObject): RawFormatFlags {
            val streaming = root.optJSONObject("streamingData") ?: return RawFormatFlags()
            var hasSig = false
            var hasN = false
            for (key in listOf("formats", "adaptiveFormats")) {
                val arr = streaming.optJSONArray(key) ?: continue
                for (i in 0 until arr.length()) {
                    val f = arr.optJSONObject(i) ?: continue
                    if (f.optString("signatureCipher").isNotBlank() || f.optString("cipher").isNotBlank()) {
                        hasSig = true
                    }
                    val url = f.optString("url")
                    if (hasQueryParam(url, "n")) hasN = true
                }
            }
            return RawFormatFlags(hasSignature = hasSig, hasNParam = hasN)
        }

        fun parsePlayerStreams(
            root: JSONObject,
            userAgent: String,
            headers: Map<String, String> = emptyMap(),
            sourceClient: String = "",
            withAuth: Boolean = false
        ): List<StreamQuality> {
            val streaming = root.optJSONObject("streamingData") ?: return emptyList()
            val results = mutableListOf<StreamQuality>()
            val baseHeaders = headers.ifEmpty { mapOf("User-Agent" to userAgent) }

            val hls = streaming.optString("hlsManifestUrl")
            if (hls.isNotBlank()) {
                results += StreamQuality(
                    label = "Авто (HLS)",
                    url = hls,
                    mimeType = "application/x-mpegURL",
                    height = 0,
                    isHls = true,
                    userAgent = userAgent,
                    headers = baseHeaders,
                    sourceClient = sourceClient,
                    withAuth = withAuth,
                    expiresAtMs = parseStreamExpiryMs(hls)
                )
            }

            val dash = streaming.optString("dashManifestUrl")
            if (dash.isNotBlank()) {
                results += StreamQuality(
                    label = "Авто (DASH)",
                    url = dash,
                    mimeType = "application/dash+xml",
                    height = 0,
                    isDash = true,
                    userAgent = userAgent,
                    headers = baseHeaders,
                    sourceClient = sourceClient,
                    withAuth = withAuth,
                    expiresAtMs = parseStreamExpiryMs(dash)
                )
            }

            val formats = streaming.optJSONArray("formats")
            if (formats != null) {
                for (i in 0 until formats.length()) {
                    val f = formats.optJSONObject(i) ?: continue
                    // Skip ciphered/undeciphered URLs rather than feeding broken 403 URLs to ExoPlayer
                    val url = f.optString("url")
                    if (url.isBlank()) continue
                    val height = f.optInt("height", 0)
                    results += StreamQuality(
                        label = f.optString("qualityLabel").ifBlank { formatShortQualityLabel(height) },
                        url = url,
                        mimeType = f.optString("mimeType"),
                        height = height,
                        userAgent = userAgent,
                        headers = baseHeaders,
                        sourceClient = sourceClient,
                        withAuth = withAuth,
                        expiresAtMs = parseStreamExpiryMs(url)
                    )
                }
            }

            val adaptive = streaming.optJSONArray("adaptiveFormats")
            if (adaptive != null) {
                var bestAudioUrl = ""
                var bestAudioMime = ""
                var bestAudioScore = -1
                val videoByHeight = LinkedHashMap<Int, JSONObject>()

                for (i in 0 until adaptive.length()) {
                    val f = adaptive.optJSONObject(i) ?: continue
                    val url = f.optString("url")
                    if (url.isBlank()) continue
                    val mime = f.optString("mimeType")
                    if (mime.startsWith("audio/")) {
                        val br = f.optInt("bitrate", 0)
                        val lang = f.optJSONObject("audioTrack")?.optString("id").orEmpty().lowercase()
                        val isDefault = f.optJSONObject("audioTrack")?.optBoolean("audioIsDefault", false) == true
                        val score = br +
                            (if (mime.contains("mp4a")) 50_000 else 0) +
                            (if (isDefault) 80_000 else 0) +
                            (if (lang.startsWith("ru")) 60_000 else 0)
                        if (score > bestAudioScore) {
                            bestAudioScore = score
                            bestAudioUrl = url
                            bestAudioMime = mime
                        }
                    } else if (mime.startsWith("video/")) {
                        val h = f.optInt("height", 0)
                        if (h in listOf(360, 480, 720, 1080, 1440, 2160)) {
                            val existing = videoByHeight[h]
                            val curScore = f.optInt("bitrate", 0) + if (mime.startsWith("video/mp4")) 400_000 else 0
                            val prevScore = (existing?.optInt("bitrate", 0) ?: -1) +
                                if (existing?.optString("mimeType")?.startsWith("video/mp4") == true) 400_000 else 0
                            if (existing == null || curScore > prevScore) {
                                videoByHeight[h] = f
                            }
                        }
                    }
                }

                if (bestAudioUrl.isNotBlank()) {
                    videoByHeight.entries
                        .sortedByDescending { it.key }
                        .forEach { (h, f) ->
                            val url = f.optString("url")
                            results += StreamQuality(
                                label = f.optString("qualityLabel").ifBlank { formatShortQualityLabel(h) },
                                url = url,
                                mimeType = f.optString("mimeType"),
                                audioUrl = bestAudioUrl,
                                audioMimeType = bestAudioMime,
                                height = h,
                                userAgent = userAgent,
                                headers = baseHeaders,
                                audioHeaders = baseHeaders,
                                sourceClient = sourceClient,
                                withAuth = withAuth,
                                expiresAtMs = parseStreamExpiryMs(url)
                            )
                        }
                }
            }

            return results
                .distinctBy { "${it.isHls}:${it.isDash}:${it.height}:${it.audioUrl != null}" }
                .sortedWith(
                    compareByDescending<StreamQuality> { it.isHls || it.isDash }
                        .thenByDescending { it.height }
                        .thenByDescending { it.audioUrl != null }
                )
        }

        private fun parseCaptionTracks(root: JSONObject, headers: Map<String, String>): List<SubtitleTrack> {
            val arr = root.optJSONObject("captions")
                ?.optJSONObject("playerCaptionsTracklistRenderer")
                ?.optJSONArray("captionTracks") ?: return emptyList()
            return buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val baseUrl = obj.optString("baseUrl")
                    if (baseUrl.isBlank()) continue
                    val lang = obj.optString("languageCode")
                    val isAuto = obj.optString("kind").equals("asr", ignoreCase = true)
                    val label = readText(obj.optJSONObject("name")).ifBlank { lang }.ifBlank { "CC" } +
                        if (isAuto) " (авто)" else ""
                    val vttUrl = if (baseUrl.contains("fmt=")) baseUrl else "$baseUrl&fmt=vtt"
                    add(
                        SubtitleTrack(
                            id = "${lang}_${if (isAuto) "auto" else "manual"}",
                            label = label,
                            languageCode = lang,
                            url = vttUrl,
                            isAutoGenerated = isAuto,
                            mimeType = "text/vtt",
                            headers = headers
                        )
                    )
                }
            }
        }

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
                            parseVideoRenderer(vr, isReel = key == "reelItemRenderer")?.let { out.putIfAbsent(it.id, it) }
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
            val channelPart = rows?.optJSONObject(0)?.optJSONArray("metadataParts")?.optJSONObject(0)
            val channelName = channelPart?.optJSONObject("text")?.optString("content").orEmpty()
            val metaParts2 = rows?.optJSONObject(1)?.optJSONArray("metadataParts")
            val views = metaParts2?.optJSONObject(0)?.optJSONObject("text")?.optString("content").orEmpty()
            val pubRaw = metaParts2?.optJSONObject(1)?.optJSONObject("text")?.optString("content").orEmpty()

            val thumbViewModel = lockup.optJSONObject("contentImage")?.optJSONObject("thumbnailViewModel")
            val thumb = extractLastThumbnailUrl(thumbViewModel?.optJSONObject("image"))
                .ifBlank { "https://i.ytimg.com/vi/$id/hqdefault.jpg" }
            val durationFromOverlay = extractDurationFromOverlays(thumbViewModel?.optJSONArray("overlays"))
            val isLiveOverlay = thumbViewModel?.toString()?.contains("LIVE", ignoreCase = true) == true && durationFromOverlay.isBlank()
            val durSec = parseDurationText(durationFromOverlay)
            val (safeLive, safeDur) = resolveIsLiveAndDuration(isLiveOverlay, durSec)

            val avatar = extractLastThumbnailUrl(
                meta.optJSONObject("image")
                    ?.optJSONObject("decoratedAvatarViewModel")
                    ?.optJSONObject("avatar")
                    ?.optJSONObject("avatarViewModel")
                    ?.optJSONObject("image")
            )

            val isShort = title.contains("#shorts", ignoreCase = true) ||
                lockup.toString().contains("/shorts/", ignoreCase = true)

            return VideoItem(
                id = id,
                platform = VideoPlatform.YOUTUBE,
                title = title,
                channelName = channelName,
                channelAvatarUrl = avatar,
                thumbnailUrl = thumb,
                durationText = formatDurationBadge(safeLive, safeDur).ifBlank { durationFromOverlay },
                durationSec = safeDur,
                viewsText = views,
                publishedText = RelativeDateFormatter.format(pubRaw),
                publishedRaw = pubRaw,
                isLive = safeLive,
                isShort = isShort
            )
        }

        private fun extractDurationFromOverlays(overlays: JSONArray?): String {
            if (overlays == null) return ""
            for (i in 0 until overlays.length()) {
                val badges = overlays.optJSONObject(i)
                    ?.optJSONObject("thumbnailBottomOverlayViewModel")
                    ?.optJSONArray("badges") ?: continue
                for (j in 0 until badges.length()) {
                    val txt = badges.optJSONObject(j)
                        ?.optJSONObject("thumbnailBadgeViewModel")
                        ?.optString("text")
                        .orEmpty()
                    if (txt.contains(':')) return txt
                }
            }
            return ""
        }

        private fun parseVideoRenderer(vr: JSONObject, isReel: Boolean = false): VideoItem? {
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
            val parsedDur = parseDurationText(lengthText)
            val explicitLive = lengthText.isBlank() && (
                vr.toString().contains("\"style\":\"LIVE\"") ||
                    readText(vr.optJSONObject("viewCountText")).contains("смотрят", ignoreCase = true)
                )
            val (safeLive, safeDur) = resolveIsLiveAndDuration(explicitLive, parsedDur)
            val views = readText(vr.optJSONObject("shortViewCountText"))
                .ifBlank { readText(vr.optJSONObject("viewCountText")) }
            val pubRaw = readText(vr.optJSONObject("publishedTimeText"))
            val isShort = isReel ||
                title.contains("#shorts", ignoreCase = true) ||
                vr.optJSONObject("navigationEndpoint")?.optJSONObject("reelWatchEndpoint") != null

            return VideoItem(
                id = id,
                platform = VideoPlatform.YOUTUBE,
                title = title,
                channelName = channelName,
                channelId = channelId,
                channelAvatarUrl = avatar,
                thumbnailUrl = thumb,
                durationText = formatDurationBadge(safeLive, safeDur),
                durationSec = safeDur,
                viewsText = views,
                publishedText = RelativeDateFormatter.format(pubRaw),
                publishedRaw = pubRaw,
                isLive = safeLive,
                isShort = isShort
            )
        }

        fun parseFilterChips(root: JSONObject): List<FeedCategory> {
            val bar = findFirstObject(root, "feedFilterChipBarRenderer") ?: return emptyList()
            val arr = bar.optJSONArray("contents") ?: return emptyList()
            return buildList {
                for (i in 0 until arr.length()) {
                    val chip = arr.optJSONObject(i)?.optJSONObject("chipCloudChipRenderer") ?: continue
                    val label = readText(chip.optJSONObject("text")).trim()
                    val params = chip.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("continuationCommand")
                        ?.optString("token")
                        .orEmpty()
                    if (label.isNotBlank() && label.length <= 24) {
                        add(FeedCategory(id = "yt_chip_$i", label = label, platform = VideoPlatform.YOUTUBE, browseParams = params))
                    }
                }
            }.take(8)
        }

        fun parseSuggestResponse(raw: String): List<String> {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return emptyList()
            val jsonPart = if (trimmed.startsWith("[")) trimmed else {
                val start = trimmed.indexOf('[')
                val end = trimmed.lastIndexOf(']')
                if (start < 0 || end <= start) return emptyList()
                trimmed.substring(start, end + 1)
            }
            val arr = runCatching { JSONArray(jsonPart) }.getOrNull() ?: return emptyList()
            val suggestions = arr.optJSONArray(1) ?: return emptyList()
            return buildList {
                for (i in 0 until suggestions.length()) {
                    val item = suggestions.opt(i)
                    val text = when (item) {
                        is JSONArray -> item.optString(0)
                        is String -> item
                        else -> ""
                    }.trim()
                    if (text.isNotEmpty()) add(text)
                }
            }.distinct().take(10)
        }

        fun buildYouTubeSearchParams(filters: SearchFilters): String? {
            if (filters.type == SearchType.VIDEO &&
                filters.sort == SearchSort.RELEVANCE &&
                filters.duration == SearchDuration.ANY
            ) return null
            return when {
                filters.type == SearchType.CHANNEL -> "EgIQAg%3D%3D"
                filters.type == SearchType.PLAYLIST -> "EgIQAw%3D%3D"
                filters.type == SearchType.LIVE -> "EgJAAQ%3D%3D"
                filters.sort == SearchSort.DATE -> "CAI%3D"
                filters.sort == SearchSort.VIEWS -> "CAM%3D"
                filters.duration == SearchDuration.SHORT -> "EgIYAQ%3D%3D"
                filters.duration == SearchDuration.MEDIUM -> "EgIYAw%3D%3D"
                filters.duration == SearchDuration.LONG -> "EgIYAg%3D%3D"
                else -> "EgIQAQ%3D%3D"
            }
        }

        fun parseCommentsResponse(root: JSONObject): CommentsPage {
            val items = mutableListOf<CommentItem>()
            collectComments(root, items, 40)
            val next = extractContinuationToken(root)
            return CommentsPage(items = items.distinctBy { it.id }, continuationToken = next)
        }

        private fun collectComments(node: Any?, out: MutableList<CommentItem>, limit: Int) {
            if (node == null || out.size >= limit) return
            when (node) {
                is JSONObject -> {
                    val cr = node.optJSONObject("commentRenderer")
                    if (cr != null) {
                        val id = cr.optString("commentId")
                        val text = readText(cr.optJSONObject("contentText"))
                        if (id.isNotBlank() && text.isNotBlank()) {
                            out += CommentItem(
                                id = id,
                                authorName = readText(cr.optJSONObject("authorText")).ifBlank { "Пользователь" },
                                authorAvatarUrl = extractLastThumbnailUrl(cr.optJSONObject("authorThumbnail")),
                                text = text,
                                publishedText = RelativeDateFormatter.format(readText(cr.optJSONObject("publishedTimeText"))),
                                likesText = readText(cr.optJSONObject("voteCount")),
                                replyCount = cr.optInt("replyCount", 0)
                            )
                        }
                        return
                    }
                    val payload = node.optJSONObject("commentEntityPayload")
                    if (payload != null) {
                        val props = payload.optJSONObject("properties")
                        val author = payload.optJSONObject("author")
                        val toolbar = payload.optJSONObject("toolbar")
                        val id = props?.optString("commentId").orEmpty()
                        val text = props?.optJSONObject("content")?.optString("content").orEmpty()
                        if (id.isNotBlank() && text.isNotBlank()) {
                            out += CommentItem(
                                id = id,
                                authorName = author?.optString("displayName").orEmpty().ifBlank { "Пользователь" },
                                authorAvatarUrl = author?.optString("avatarThumbnailUrl").orEmpty(),
                                text = text,
                                publishedText = RelativeDateFormatter.format(props?.optString("publishedTime")),
                                likesText = toolbar?.optString("likeCountNotliked").orEmpty(),
                                replyCount = toolbar?.optString("replyCount")?.toIntOrNull() ?: 0
                            )
                        }
                        return
                    }
                    val iter = node.keys()
                    while (iter.hasNext() && out.size < limit) {
                        collectComments(node.opt(iter.next()), out, limit)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        if (out.size >= limit) return
                        collectComments(node.opt(i), out, limit)
                    }
                }
            }
        }

        private fun extractCommentsContinuationTokens(root: JSONObject): List<String> {
            val tokens = mutableListOf<String>()
            fun walk(node: Any?) {
                if (node == null) return
                when (node) {
                    is JSONObject -> {
                        val sub = node.optJSONObject("sortFilterSubMenuRenderer")?.optJSONArray("subMenuItems")
                        if (sub != null) {
                            for (i in 0 until sub.length()) {
                                val t = sub.optJSONObject(i)
                                    ?.optJSONObject("serviceEndpoint")
                                    ?.optJSONObject("continuationCommand")
                                    ?.optString("token")
                                    .orEmpty()
                                if (t.isNotBlank()) tokens += t
                            }
                        }
                        val sec = node.optJSONObject("itemSectionRenderer")
                        if (sec != null && sec.optString("sectionIdentifier").contains("comment", ignoreCase = true)) {
                            extractContinuationToken(sec)?.let { if (it !in tokens) tokens += it }
                        }
                        val iter = node.keys()
                        while (iter.hasNext()) walk(node.opt(iter.next()))
                    }
                    is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i))
                }
            }
            walk(root)
            return tokens.distinct()
        }

        private fun extractContinuationToken(node: Any?): String? {
            if (node == null) return null
            when (node) {
                is JSONObject -> {
                    node.optJSONObject("continuationItemRenderer")
                        ?.optJSONObject("continuationEndpoint")
                        ?.optJSONObject("continuationCommand")
                        ?.optString("token")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { return it }
                    val iter = node.keys()
                    while (iter.hasNext()) {
                        extractContinuationToken(node.opt(iter.next()))?.let { return it }
                    }
                }
                is JSONArray -> {
                    for (i in node.length() - 1 downTo 0) {
                        extractContinuationToken(node.opt(i))?.let { return it }
                    }
                }
            }
            return null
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
