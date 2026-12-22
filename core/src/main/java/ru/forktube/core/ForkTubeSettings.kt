package ru.forktube.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URLEncoder

enum class UiMode(val storageValue: String) {
    UNSET("unset"),
    PHONE("phone"),
    TV("tv");

    companion object {
        fun fromStorage(raw: String?): UiMode =
            entries.firstOrNull { it.storageValue == raw } ?: UNSET
    }
}

enum class VideoPlatform(val storageValue: String, val displayName: String) {
    YOUTUBE("youtube", "YouTube"),
    RUTUBE("rutube", "RuTube");

    companion object {
        fun fromStorage(raw: String?): VideoPlatform =
            entries.firstOrNull { it.storageValue == raw } ?: YOUTUBE
    }
}

/** Central route registry for YouTube (mobile + TV) and RuTube. */
object PlatformRoutes {
    const val YT_PHONE_HOME = "https://m.youtube.com/"
    const val YT_PHONE_SHORTS = "https://m.youtube.com/shorts"
    const val YT_PHONE_SUBS = "https://m.youtube.com/feed/subscriptions"
    const val YT_PHONE_LIBRARY = "https://m.youtube.com/feed/you"
    const val YT_PHONE_SIGN_IN =
        "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F"

    const val YT_TV_HOME = "https://www.youtube.com/tv"

    const val RT_HOME = "https://rutube.ru/"
    const val RT_SHORTS = "https://rutube.ru/shorts/"
    const val RT_SUBS = "https://rutube.ru/my/subscriptions/"
    const val RT_LIBRARY = "https://rutube.ru/my/"
    const val RT_TOP = "https://rutube.ru/feeds/top/"
    const val RT_SIGN_IN = "https://rutube.ru/"

    fun home(platform: VideoPlatform, uiMode: UiMode): String = when (platform) {
        VideoPlatform.YOUTUBE -> if (uiMode == UiMode.TV) YT_TV_HOME else YT_PHONE_HOME
        VideoPlatform.RUTUBE -> RT_HOME
    }

    fun shorts(platform: VideoPlatform, uiMode: UiMode): String = when (platform) {
        VideoPlatform.YOUTUBE -> if (uiMode == UiMode.TV) "$YT_TV_HOME#/browse?c=FEshorts" else YT_PHONE_SHORTS
        VideoPlatform.RUTUBE -> RT_SHORTS
    }

    fun subscriptions(platform: VideoPlatform, uiMode: UiMode): String = when (platform) {
        VideoPlatform.YOUTUBE -> if (uiMode == UiMode.TV) "$YT_TV_HOME#/browse?c=FEsubscriptions" else YT_PHONE_SUBS
        VideoPlatform.RUTUBE -> RT_SUBS
    }

    fun library(platform: VideoPlatform, uiMode: UiMode): String = when (platform) {
        VideoPlatform.YOUTUBE -> if (uiMode == UiMode.TV) "$YT_TV_HOME#/browse?c=FElibrary" else YT_PHONE_LIBRARY
        VideoPlatform.RUTUBE -> RT_LIBRARY
    }

    fun signIn(platform: VideoPlatform, uiMode: UiMode): String = when (platform) {
        VideoPlatform.YOUTUBE -> if (uiMode == UiMode.TV) YT_TV_HOME else YT_PHONE_SIGN_IN
        VideoPlatform.RUTUBE -> RT_SIGN_IN
    }

    fun search(platform: VideoPlatform, uiMode: UiMode, query: String): String {
        val encoded = runCatching { URLEncoder.encode(query.trim(), "UTF-8") }.getOrDefault(query.trim())
        return when (platform) {
            VideoPlatform.YOUTUBE -> {
                if (uiMode == UiMode.TV) "$YT_TV_HOME#/results?q=$encoded"
                else "https://m.youtube.com/results?search_query=$encoded"
            }
            VideoPlatform.RUTUBE -> "https://rutube.ru/search/?query=$encoded"
        }
    }

    fun detectPlatform(url: String): VideoPlatform? {
        val lower = url.lowercase()
        return when {
            "rutube.ru" in lower -> VideoPlatform.RUTUBE
            "youtube.com" in lower || "youtu.be" in lower -> VideoPlatform.YOUTUBE
            else -> null
        }
    }

    fun normalizeDeepLink(rawUrl: String, uiMode: UiMode): String {
        val platform = detectPlatform(rawUrl) ?: return rawUrl
        return if (platform == VideoPlatform.YOUTUBE && uiMode == UiMode.PHONE) {
            rawUrl.replace("://www.youtube.com", "://m.youtube.com")
                .replace("://youtube.com", "://m.youtube.com")
        } else {
            rawUrl
        }
    }
}

data class ForkTubeSettings(
    val uiMode: UiMode = UiMode.UNSET,
    val platform: VideoPlatform = VideoPlatform.YOUTUBE,
    val adBlockEnabled: Boolean = true,
    val sponsorBlockEnabled: Boolean = true,
    val backgroundPlayEnabled: Boolean = true,
    val skipSponsor: Boolean = true,
    val skipIntro: Boolean = false,
    val skipOutro: Boolean = false,
    val skipSelfPromo: Boolean = true,
    val skipInteraction: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val tvSpatialNav: Boolean = true,
    val autoplayNext: Boolean = true,
    val hideShorts: Boolean = false,
    val preferredQualityHeight: Int = 0,
    val subtitleSizeSp: Float = 16f,
    val subtitleBgOpacity: Float = 0.65f,
    val autoBrightnessEnabled: Boolean = false,
    val videoBrightness: Float = 1.0f
)

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<ForkTubeSettings> = _settings.asStateFlow()

    private fun load(): ForkTubeSettings = ForkTubeSettings(
        uiMode = UiMode.fromStorage(prefs.getString(KEY_UI_MODE, UiMode.UNSET.storageValue)),
        platform = VideoPlatform.fromStorage(prefs.getString(KEY_PLATFORM, VideoPlatform.YOUTUBE.storageValue)),
        adBlockEnabled = prefs.getBoolean(KEY_AD_BLOCK, true),
        sponsorBlockEnabled = prefs.getBoolean(KEY_SPONSOR_BLOCK, true),
        backgroundPlayEnabled = prefs.getBoolean(KEY_BG_PLAY, true),
        skipSponsor = prefs.getBoolean(KEY_SKIP_SPONSOR, true),
        skipIntro = prefs.getBoolean(KEY_SKIP_INTRO, false),
        skipOutro = prefs.getBoolean(KEY_SKIP_OUTRO, false),
        skipSelfPromo = prefs.getBoolean(KEY_SKIP_SELF_PROMO, true),
        skipInteraction = prefs.getBoolean(KEY_SKIP_INTERACTION, false),
        playbackSpeed = prefs.getFloat(KEY_SPEED, 1.0f).coerceIn(0.5f, 2.5f),
        tvSpatialNav = prefs.getBoolean(KEY_TV_SPATIAL_NAV, true),
        autoplayNext = prefs.getBoolean(KEY_AUTOPLAY_NEXT, true),
        hideShorts = prefs.getBoolean(KEY_HIDE_SHORTS, false),
        preferredQualityHeight = prefs.getInt(KEY_PREFERRED_QUALITY, 0),
        subtitleSizeSp = prefs.getFloat(KEY_SUBTITLE_SIZE, 16f).coerceIn(12f, 28f),
        subtitleBgOpacity = prefs.getFloat(KEY_SUBTITLE_BG, 0.65f).coerceIn(0f, 1f),
        autoBrightnessEnabled = prefs.getBoolean(KEY_AUTO_BRIGHTNESS, false),
        videoBrightness = prefs.getFloat(KEY_VIDEO_BRIGHTNESS, 1.0f).coerceIn(0.15f, 1.4f)
    )

    fun update(transform: (ForkTubeSettings) -> ForkTubeSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit()
            .putString(KEY_UI_MODE, next.uiMode.storageValue)
            .putString(KEY_PLATFORM, next.platform.storageValue)
            .putBoolean(KEY_AD_BLOCK, next.adBlockEnabled)
            .putBoolean(KEY_SPONSOR_BLOCK, next.sponsorBlockEnabled)
            .putBoolean(KEY_BG_PLAY, next.backgroundPlayEnabled)
            .putBoolean(KEY_SKIP_SPONSOR, next.skipSponsor)
            .putBoolean(KEY_SKIP_INTRO, next.skipIntro)
            .putBoolean(KEY_SKIP_OUTRO, next.skipOutro)
            .putBoolean(KEY_SKIP_SELF_PROMO, next.skipSelfPromo)
            .putBoolean(KEY_SKIP_INTERACTION, next.skipInteraction)
            .putFloat(KEY_SPEED, next.playbackSpeed)
            .putBoolean(KEY_TV_SPATIAL_NAV, next.tvSpatialNav)
            .putBoolean(KEY_AUTOPLAY_NEXT, next.autoplayNext)
            .putBoolean(KEY_HIDE_SHORTS, next.hideShorts)
            .putInt(KEY_PREFERRED_QUALITY, next.preferredQualityHeight)
            .putFloat(KEY_SUBTITLE_SIZE, next.subtitleSizeSp)
            .putFloat(KEY_SUBTITLE_BG, next.subtitleBgOpacity)
            .putBoolean(KEY_AUTO_BRIGHTNESS, next.autoBrightnessEnabled)
            .putFloat(KEY_VIDEO_BRIGHTNESS, next.videoBrightness)
            .apply()
    }

    fun sponsorCategories(): List<String> = buildList {
        val s = _settings.value
        if (s.skipSponsor) add("sponsor")
        if (s.skipSelfPromo) add("selfpromo")
        if (s.skipIntro) add("intro")
        if (s.skipOutro) add("outro")
        if (s.skipInteraction) add("interaction")
    }

    private companion object {
        const val PREFS_NAME = "fork_tube_settings"
        const val KEY_UI_MODE = "ui_mode"
        const val KEY_PLATFORM = "platform"
        const val KEY_AD_BLOCK = "ad_block_enabled"
        const val KEY_SPONSOR_BLOCK = "sponsor_block_enabled"
        const val KEY_BG_PLAY = "background_play_enabled"
        const val KEY_SKIP_SPONSOR = "skip_sponsor"
        const val KEY_SKIP_INTRO = "skip_intro"
        const val KEY_SKIP_OUTRO = "skip_outro"
        const val KEY_SKIP_SELF_PROMO = "skip_self_promo"
        const val KEY_SKIP_INTERACTION = "skip_interaction"
        const val KEY_SPEED = "playback_speed"
        const val KEY_TV_SPATIAL_NAV = "tv_spatial_nav"
        const val KEY_AUTOPLAY_NEXT = "autoplay_next"
        const val KEY_HIDE_SHORTS = "hide_shorts"
        const val KEY_PREFERRED_QUALITY = "preferred_quality"
        const val KEY_SUBTITLE_SIZE = "subtitle_size_sp"
        const val KEY_SUBTITLE_BG = "subtitle_bg_opacity"
        const val KEY_AUTO_BRIGHTNESS = "auto_brightness_enabled"
        const val KEY_VIDEO_BRIGHTNESS = "video_brightness"
    }
}
