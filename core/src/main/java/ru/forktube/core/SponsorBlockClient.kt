package ru.forktube.core

import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class SponsorSegment(
    val uuid: String,
    val category: String,
    val startSec: Double,
    val endSec: Double
)

/** Lightweight SponsorBlock API client with local LRU cache and graceful offline fallback. */
class SponsorBlockClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()
) {
    private val cache = LruCache<String, List<SponsorSegment>>(64)

    suspend fun fetchSegments(
        videoId: String,
        categories: List<String> = listOf("sponsor", "selfpromo")
    ): List<SponsorSegment> {
        if (videoId.isBlank() || categories.isEmpty()) return emptyList()
        val cacheKey = "$videoId:${categories.sorted().joinToString(",")}"
        cache.get(cacheKey)?.let { return it }

        return withContext(Dispatchers.IO) {
            runCatching {
                val catsJson = categories.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
                val encodedCats = URLEncoder.encode(catsJson, "UTF-8")
                val url = "https://sponsor.ajay.app/api/skipSegments?videoID=$videoId&categories=$encodedCats"
                val req = Request.Builder().url(url).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        cache.put(cacheKey, emptyList())
                        return@withContext emptyList()
                    }
                    val body = resp.body?.string().orEmpty()
                    val parsed = parseSegmentsJson(body)
                    cache.put(cacheKey, parsed)
                    parsed
                }
            }.getOrDefault(emptyList())
        }
    }

    companion object {
        fun parseSegmentsJson(raw: String): List<SponsorSegment> {
            if (raw.isBlank()) return emptyList()
            val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
            return buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val seg = obj.optJSONArray("segment") ?: continue
                    if (seg.length() < 2) continue
                    val start = seg.optDouble(0, Double.NaN)
                    val end = seg.optDouble(1, Double.NaN)
                    if (!start.isFinite() || !end.isFinite() || end <= start) continue
                    add(
                        SponsorSegment(
                            uuid = obj.optString("UUID", ""),
                            category = obj.optString("category", "sponsor"),
                            startSec = start,
                            endSec = end
                        )
                    )
                }
            }
        }
    }
}
