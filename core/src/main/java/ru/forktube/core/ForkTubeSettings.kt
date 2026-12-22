package ru.forktube.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ForkTubeSettings(
    val adBlockEnabled: Boolean = true,
    val sponsorBlockEnabled: Boolean = true,
    val backgroundPlayEnabled: Boolean = true,
    val skipIntro: Boolean = false,
    val skipOutro: Boolean = false,
    val skipSelfPromo: Boolean = true,
    val skipInteraction: Boolean = false
)

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<ForkTubeSettings> = _settings.asStateFlow()

    private fun load(): ForkTubeSettings = ForkTubeSettings(
        adBlockEnabled = prefs.getBoolean(KEY_AD_BLOCK, true),
        sponsorBlockEnabled = prefs.getBoolean(KEY_SPONSOR_BLOCK, true),
        backgroundPlayEnabled = prefs.getBoolean(KEY_BG_PLAY, true),
        skipIntro = prefs.getBoolean(KEY_SKIP_INTRO, false),
        skipOutro = prefs.getBoolean(KEY_SKIP_OUTRO, false),
        skipSelfPromo = prefs.getBoolean(KEY_SKIP_SELF_PROMO, true),
        skipInteraction = prefs.getBoolean(KEY_SKIP_INTERACTION, false)
    )

    fun update(transform: (ForkTubeSettings) -> ForkTubeSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit()
            .putBoolean(KEY_AD_BLOCK, next.adBlockEnabled)
            .putBoolean(KEY_SPONSOR_BLOCK, next.sponsorBlockEnabled)
            .putBoolean(KEY_BG_PLAY, next.backgroundPlayEnabled)
            .putBoolean(KEY_SKIP_INTRO, next.skipIntro)
            .putBoolean(KEY_SKIP_OUTRO, next.skipOutro)
            .putBoolean(KEY_SKIP_SELF_PROMO, next.skipSelfPromo)
            .putBoolean(KEY_SKIP_INTERACTION, next.skipInteraction)
            .apply()
    }

    fun sponsorCategories(): List<String> = buildList {
        val s = _settings.value
        add("sponsor")
        if (s.skipSelfPromo) add("selfpromo")
        if (s.skipIntro) add("intro")
        if (s.skipOutro) add("outro")
        if (s.skipInteraction) add("interaction")
    }

    private companion object {
        const val PREFS_NAME = "fork_tube_settings"
        const val KEY_AD_BLOCK = "ad_block_enabled"
        const val KEY_SPONSOR_BLOCK = "sponsor_block_enabled"
        const val KEY_BG_PLAY = "background_play_enabled"
        const val KEY_SKIP_INTRO = "skip_intro"
        const val KEY_SKIP_OUTRO = "skip_outro"
        const val KEY_SKIP_SELF_PROMO = "skip_self_promo"
        const val KEY_SKIP_INTERACTION = "skip_interaction"
    }
}
