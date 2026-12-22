package ru.forktube.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as NpRequest
import org.schabi.newpipe.extractor.downloader.Response as NpResponse
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Primary YouTube stream extractor backed by TeamNewPipe/NewPipeExtractor v0.27.1.
 * Handles signature deciphering, `n`-parameter throttling decode, HLS/DASH/adaptive 1080p+,
 * audio track language preference, subtitles, and clean unauthenticated headers.
 * Does NOT bypass CAPTCHAs or anti-bot gates — fails cleanly and logs to [PlaybackDiagnostics].
 */
class NewPipeYouTubeExtractor(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) : StreamExtractor {

    override val name: String = "NewPipeExtractor"

    init {
        ensureInitialized(httpClient)
    }

    override suspend fun extract(videoId: String): ApiResult<StreamExtractionResult> =
        withContext(Dispatchers.IO) {
            val started = System.currentTimeMillis()
            val watchUrl = "https://www.youtube.com/watch?v=$videoId"
            try {
                val info = StreamInfo.getInfo(ServiceList.YouTube, watchUrl)
                val latency = System.currentTimeMillis() - started
                val isLive = info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM
                val rawDur = if (info.duration > 0) info.duration else 0L
                val (safeLive, safeDur) = resolveIsLiveAndDuration(isLive, rawDur)

                val cleanHeaders = mapOf("Accept-Language" to "ru-RU,ru;q=0.9,en;q=0.8")
                val qualities = mutableListOf<StreamQuality>()

                val hlsUrl = info.hlsUrl.orEmpty()
                if (hlsUrl.isNotBlank()) {
                    qualities += StreamQuality(
                        label = "Авто (HLS)",
                        url = hlsUrl,
                        mimeType = "application/x-mpegURL",
                        height = if (safeLive) 1080 else 0,
                        isHls = true,
                        userAgent = NP_USER_AGENT,
                        headers = cleanHeaders,
                        sourceClient = name,
                        withAuth = false,
                        expiresAtMs = parseStreamExpiryMs(hlsUrl)
                    )
                }

                val dashUrl = info.dashMpdUrl.orEmpty()
                if (dashUrl.isNotBlank()) {
                    qualities += StreamQuality(
                        label = "Авто (DASH)",
                        url = dashUrl,
                        mimeType = "application/dash+xml",
                        height = 0,
                        isDash = true,
                        userAgent = NP_USER_AGENT,
                        headers = cleanHeaders,
                        sourceClient = name,
                        withAuth = false,
                        expiresAtMs = parseStreamExpiryMs(dashUrl)
                    )
                }

                val bestAudio = pickBestAudio(info.audioStreams.orEmpty())
                val bestAudioUrl = bestAudio?.content?.takeIf { bestAudio.isUrl && it.isNotBlank() }
                val bestAudioMime = bestAudio?.format?.mimeType.orEmpty()

                // Adaptive video-only streams (1080p, 1440p, 2160p, 720p, 480p, 360p)
                if (!bestAudioUrl.isNullOrBlank()) {
                    val videoOnlyByHeight = LinkedHashMap<Int, VideoStream>()
                    info.videoOnlyStreams.orEmpty()
                        .filter { it.isUrl && it.content.isNotBlank() }
                        .forEach { vs ->
                            val h = parseHeight(vs)
                            if (h <= 0) return@forEach
                            val existing = videoOnlyByHeight[h]
                            if (existing == null || scoreVideoStream(vs) > scoreVideoStream(existing)) {
                                videoOnlyByHeight[h] = vs
                            }
                        }
                    videoOnlyByHeight.entries
                        .sortedByDescending { it.key }
                        .forEach { (h, vs) ->
                            val url = vs.content
                            qualities += StreamQuality(
                                label = "${formatShortQualityLabel(h)} (adaptive)",
                                url = url,
                                mimeType = vs.format?.mimeType.orEmpty(),
                                audioUrl = bestAudioUrl,
                                audioMimeType = bestAudioMime,
                                height = h,
                                isHls = false,
                                isDash = false,
                                userAgent = NP_USER_AGENT,
                                headers = cleanHeaders,
                                audioHeaders = cleanHeaders,
                                sourceClient = name,
                                withAuth = false,
                                expiresAtMs = parseStreamExpiryMs(url)
                            )
                        }
                }

                // Progressive muxed streams (fallback)
                val muxedByHeight = LinkedHashMap<Int, VideoStream>()
                info.videoStreams.orEmpty()
                    .filter { it.isUrl && it.content.isNotBlank() }
                    .forEach { vs ->
                        val h = parseHeight(vs)
                        if (h <= 0) return@forEach
                        val existing = muxedByHeight[h]
                        if (existing == null || scoreVideoStream(vs) > scoreVideoStream(existing)) {
                            muxedByHeight[h] = vs
                        }
                    }
                muxedByHeight.entries
                    .sortedByDescending { it.key }
                    .forEach { (h, vs) ->
                        val url = vs.content
                        qualities += StreamQuality(
                            label = "${formatShortQualityLabel(h)} (muxed)",
                            url = url,
                            mimeType = vs.format?.mimeType.orEmpty(),
                            height = h,
                            userAgent = NP_USER_AGENT,
                            headers = cleanHeaders,
                            sourceClient = name,
                            withAuth = false,
                            expiresAtMs = parseStreamExpiryMs(url)
                        )
                    }

                val subtitles = info.subtitles.orEmpty()
                    .filter { it.isUrl && it.content.isNotBlank() }
                    .map { st ->
                        val lang = st.languageTag.orEmpty().ifBlank { st.locale?.language.orEmpty() }
                        val autoTag = if (st.isAutoGenerated) " (авто)" else ""
                        val nameLabel = st.displayLanguageName.orEmpty().ifBlank { lang }.ifBlank { "CC" } + autoTag
                        SubtitleTrack(
                            id = "${lang}_${if (st.isAutoGenerated) "auto" else "manual"}_${st.extension.orEmpty()}",
                            label = nameLabel,
                            languageCode = lang,
                            url = st.content,
                            isAutoGenerated = st.isAutoGenerated,
                            mimeType = when (st.extension?.lowercase(Locale.US)) {
                                "ttml" -> "application/ttml+xml"
                                "srt" -> "application/x-subrip"
                                else -> "text/vtt"
                            },
                            headers = cleanHeaders
                        )
                    }
                    .distinctBy { "${it.languageCode}:${it.isAutoGenerated}" }

                val related = info.relatedItems.orEmpty()
                    .filterIsInstance<StreamInfoItem>()
                    .filter { !it.url.isNullOrBlank() }
                    .mapNotNull { rel ->
                        val relId = extractVideoIdFromUrl(rel.url)?.second ?: return@mapNotNull null
                        if (relId == videoId) return@mapNotNull null
                        val (relLive, relDur) = resolveIsLiveAndDuration(
                            rel.streamType == StreamType.LIVE_STREAM,
                            if (rel.duration > 0) rel.duration else 0L
                        )
                        val relPubRaw = rel.textualUploadDate.orEmpty()
                        VideoItem(
                            id = relId,
                            platform = VideoPlatform.YOUTUBE,
                            title = rel.name.orEmpty(),
                            channelName = rel.uploaderName.orEmpty(),
                            channelId = extractChannelIdFromUrl(rel.uploaderUrl.orEmpty()),
                            channelAvatarUrl = rel.uploaderAvatars.orEmpty().lastOrNull()?.url.orEmpty(),
                            thumbnailUrl = rel.thumbnails.orEmpty().lastOrNull()?.url.orEmpty()
                                .ifBlank { "https://i.ytimg.com/vi/$relId/hqdefault.jpg" },
                            durationText = formatDurationBadge(relLive, relDur),
                            durationSec = relDur,
                            viewsText = if (rel.viewCount > 0) formatViewsLabel(rel.viewCount) else "",
                            publishedText = RelativeDateFormatter.format(relPubRaw),
                            publishedRaw = relPubRaw,
                            isLive = relLive,
                            isShort = rel.isShortFormContent
                        )
                    }
                    .take(24)

                val firstSample = qualities.firstOrNull()
                PlaybackDiagnostics.record(
                    PlaybackDiagnosticEntry(
                        timestampMs = System.currentTimeMillis(),
                        platform = VideoPlatform.YOUTUBE,
                        videoId = videoId,
                        stage = PlaybackEventStage.EXTRACTION,
                        sourceClient = name,
                        streamType = firstSample?.kind?.label ?: "none",
                        quality = firstSample?.shortLabel ?: "-",
                        httpCode = if (qualities.isNotEmpty()) 200 else null,
                        playabilityStatus = if (qualities.isNotEmpty()) "OK" else "EMPTY",
                        withAuth = false,
                        hasSignature = false,
                        hasNParam = firstSample?.url?.let { hasQueryParam(it, "n") } ?: false,
                        streamHost = firstSample?.url.orEmpty(),
                        latencyMs = latency,
                        ok = qualities.isNotEmpty(),
                        note = "found=${qualities.size}, subs=${subtitles.size}, rel=${related.size}"
                    )
                )

                if (qualities.isEmpty()) {
                    return@withContext ApiResult.Error("NewPipeExtractor не вернул потоки")
                }

                val isShort = info.isShortFormContent || (safeDur in 1..60 && info.name.orEmpty().contains("#shorts", ignoreCase = true))
                ApiResult.Success(
                    StreamExtractionResult(
                        qualities = qualities,
                        subtitles = subtitles,
                        title = info.name.orEmpty(),
                        description = info.description?.content.orEmpty(),
                        author = info.uploaderName.orEmpty(),
                        channelId = extractChannelIdFromUrl(info.uploaderUrl.orEmpty()),
                        channelAvatarUrl = info.uploaderAvatars.orEmpty().lastOrNull()?.url.orEmpty(),
                        thumbnailUrl = info.thumbnails.orEmpty().lastOrNull()?.url.orEmpty(),
                        durationSec = safeDur,
                        viewCount = info.viewCount.coerceAtLeast(0L),
                        likeCount = info.likeCount.coerceAtLeast(0L),
                        subscribersText = if (info.uploaderSubscriberCount > 0) "${formatCompactCount(info.uploaderSubscriberCount)} подписчиков" else "",
                        publishedRaw = info.textualUploadDate.orEmpty(),
                        isLive = safeLive,
                        isShort = isShort,
                        playabilityStatus = "OK",
                        loginRequired = false,
                        sourceClient = name,
                        related = related
                    )
                )
            } catch (e: SignInConfirmNotBotException) {
                recordErr(videoId, started, "BOT_CHECK", "Требуется подтверждение на стороне YouTube (anti-bot)")
                ApiResult.Error("YouTube запросил подтверждение (anti-bot)", e)
            } catch (e: ReCaptchaException) {
                recordErr(videoId, started, "RECAPTCHA", "YouTube ограничил запросы (HTTP 429 / CAPTCHA)", httpCode = 429)
                ApiResult.Error("YouTube временно ограничил запросы (429)", e)
            } catch (e: ContentNotAvailableException) {
                val msg = PlaybackDiagnostics.sanitizeText(e.message ?: "Контент недоступен")
                val loginReq = msg.contains("sign in", ignoreCase = true) ||
                    msg.contains("age", ignoreCase = true) ||
                    msg.contains("login", ignoreCase = true)
                recordErr(videoId, started, if (loginReq) "LOGIN_REQUIRED" else "UNAVAILABLE", msg)
                ApiResult.Error(msg, e)
            } catch (t: Throwable) {
                val msg = PlaybackDiagnostics.sanitizeText(t.message ?: t.javaClass.simpleName)
                recordErr(videoId, started, "ERROR", msg)
                ApiResult.Error(msg, t)
            }
        }

    private fun recordErr(
        videoId: String,
        started: Long,
        status: String,
        note: String,
        httpCode: Int? = null
    ) {
        PlaybackDiagnostics.record(
            PlaybackDiagnosticEntry(
                timestampMs = System.currentTimeMillis(),
                platform = VideoPlatform.YOUTUBE,
                videoId = videoId,
                stage = PlaybackEventStage.EXTRACTION,
                sourceClient = name,
                streamType = "-",
                quality = "-",
                httpCode = httpCode,
                playabilityStatus = status,
                withAuth = false,
                latencyMs = System.currentTimeMillis() - started,
                ok = false,
                note = note
            )
        )
    }

    private fun pickBestAudio(streams: List<AudioStream>): AudioStream? {
        val usable = streams.filter { it.isUrl && it.content.isNotBlank() }
        if (usable.isEmpty()) return null
        return usable.maxByOrNull { a ->
            var score = a.averageBitrate.coerceAtLeast(a.bitrate / 1000)
            val lang = a.audioLocale?.language.orEmpty().lowercase(Locale.US)
            if (a.audioTrackType == AudioTrackType.ORIGINAL) score += 200
            if (lang == "ru") score += 120
            val mime = a.format?.mimeType.orEmpty().lowercase(Locale.US)
            if (mime.contains("mp4") || mime.contains("m4a")) score += 80
            score
        }
    }

    private fun parseHeight(vs: VideoStream): Int {
        if (vs.height > 0) return vs.height
        val res = vs.resolution.orEmpty()
        return Regex("""(\d{3,4})p""").find(res)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun scoreVideoStream(vs: VideoStream): Int {
        val mime = vs.format?.mimeType.orEmpty().lowercase(Locale.US)
        val mp4Bonus = if (mime.contains("mp4")) 500_000 else 0
        val fpsBonus = vs.fps * 1000
        return mp4Bonus + fpsBonus + vs.bitrate
    }

    private class OkHttpNewPipeDownloader(private val client: OkHttpClient) : Downloader() {
        @Throws(IOException::class, ReCaptchaException::class)
        override fun execute(request: NpRequest): NpResponse {
            val method = request.httpMethod()
            val url = request.url()
            val headers = request.headers()
            val data = request.dataToSend()

            val contentType = headers.entries
                .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                ?.value?.firstOrNull()
                ?.toMediaTypeOrNull()

            val body = when {
                data != null -> data.toRequestBody(contentType)
                method.equals("POST", true) || method.equals("PUT", true) || method.equals("PATCH", true) -> {
                    ByteArray(0).toRequestBody(contentType)
                }
                else -> null
            }

            val reqBuilder = okhttp3.Request.Builder()
                .url(url)
                .method(method, body)
                .header("User-Agent", NP_USER_AGENT)

            headers.forEach { (key, values) ->
                if (values.size > 1) {
                    reqBuilder.removeHeader(key)
                    values.forEach { v -> reqBuilder.addHeader(key, v) }
                } else if (values.size == 1) {
                    reqBuilder.header(key, values[0])
                }
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 429) {
                    throw ReCaptchaException("reCaptcha Challenge requested", url)
                }
                val bodyStr = resp.body?.string().orEmpty()
                return NpResponse(
                    resp.code,
                    resp.message,
                    resp.headers.toMultimap(),
                    bodyStr,
                    resp.request.url.toString()
                )
            }
        }
    }

    companion object {
        const val NP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

        @Volatile
        private var initialized = false

        @Synchronized
        fun ensureInitialized(client: OkHttpClient) {
            if (initialized) return
            NewPipe.init(
                OkHttpNewPipeDownloader(client),
                Localization("ru", "RU"),
                ContentCountry("RU")
            )
            initialized = true
        }
    }
}
