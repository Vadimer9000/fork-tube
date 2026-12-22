package ru.forktube.core

data class VideoItem(
    val id: String,
    val platform: VideoPlatform,
    val title: String,
    val channelName: String = "",
    val channelId: String = "",
    val channelAvatarUrl: String = "",
    val thumbnailUrl: String = "",
    val durationText: String = "",
    val durationSec: Long = 0L,
    val viewsText: String = "",
    val publishedText: String = "",
    val isLive: Boolean = false,
    val resumePositionMs: Long = 0L
)

data class ChannelRef(
    val id: String,
    val platform: VideoPlatform,
    val name: String,
    val avatarUrl: String = ""
)

data class ChannelDetails(
    val id: String,
    val platform: VideoPlatform,
    val name: String,
    val avatarUrl: String = "",
    val subscribersText: String = "",
    val description: String = "",
    val videos: List<VideoItem> = emptyList()
)

data class StreamQuality(
    val label: String,
    val url: String,
    val mimeType: String = "",
    val audioUrl: String? = null,
    val height: Int = 0,
    val isHls: Boolean = false,
    val userAgent: String? = null
)

data class VideoDetails(
    val item: VideoItem,
    val description: String = "",
    val likesText: String = "",
    val subscribersText: String = "",
    val qualities: List<StreamQuality> = emptyList(),
    val related: List<VideoItem> = emptyList(),
    val fallbackWebUrl: String = ""
) {
    val hasPlayableStream: Boolean get() = qualities.isNotEmpty()
}

data class AccountProfile(
    val signedIn: Boolean = false,
    val displayName: String = "",
    val subtitle: String = "",
    val avatarUrl: String = ""
)

sealed interface ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>
    data class Error(val message: String, val cause: Throwable? = null) : ApiResult<Nothing>
}

fun formatDurationSeconds(totalSeconds: Long): String {
    if (totalSeconds <= 0L) return ""
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatCompactCount(count: Long): String = when {
    count <= 0L -> ""
    count >= 1_000_000L -> {
        val v = count / 100_000L
        if (v % 10L == 0L) "${v / 10} млн" else "${v / 10},${v % 10} млн"
    }
    count >= 1_000L -> {
        val v = count / 100L
        if (v % 10L == 0L) "${v / 10} тыс." else "${v / 10},${v % 10} тыс."
    }
    else -> count.toString()
}

fun extractVideoIdFromUrl(rawUrl: String): Pair<VideoPlatform, String>? {
    val lower = rawUrl.lowercase()
    return when {
        "rutube.ru" in lower -> {
            val regex = Regex("""/(?:video|shorts|play/embed)/(?:private/)?([a-zA-Z0-9]{16,})""")
            val id = regex.find(rawUrl)?.groupValues?.getOrNull(1) ?: return null
            VideoPlatform.RUTUBE to id
        }
        "youtu.be/" in lower -> {
            val regex = Regex("""youtu\.be/([a-zA-Z0-9_-]{11})""")
            val id = regex.find(rawUrl)?.groupValues?.getOrNull(1) ?: return null
            VideoPlatform.YOUTUBE to id
        }
        "youtube.com" in lower -> {
            val vParam = Regex("""[?&]v=([a-zA-Z0-9_-]{11})""").find(rawUrl)?.groupValues?.getOrNull(1)
            val shorts = Regex("""/shorts/([a-zA-Z0-9_-]{11})""").find(rawUrl)?.groupValues?.getOrNull(1)
            val live = Regex("""/live/([a-zA-Z0-9_-]{11})""").find(rawUrl)?.groupValues?.getOrNull(1)
            val id = vParam ?: shorts ?: live ?: return null
            VideoPlatform.YOUTUBE to id
        }
        else -> null
    }
}
