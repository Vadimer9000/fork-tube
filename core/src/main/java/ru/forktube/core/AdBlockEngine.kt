package ru.forktube.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI
import java.util.Locale

/**
 * Multi-layer client-side ad & tracking filter for WebView YouTube clients:
 * 1) Network request host/path blocking (safe for login and real video streams)
 * 2) Cosmetic CSS injection hiding ad slots, banners, and upsells
 * 3) Auto-skip ad button clicker + background playback visibility hook
 */
class AdBlockEngine {
    private val _blockedCount = MutableStateFlow(0L)
    val blockedCount: StateFlow<Long> = _blockedCount.asStateFlow()

    fun shouldBlock(url: String, enabled: Boolean): Boolean {
        if (!enabled || url.isBlank()) return false
        val blocked = isAdUrl(url)
        if (blocked) _blockedCount.value = _blockedCount.value + 1L
        return blocked
    }

    fun resetCounter() {
        _blockedCount.value = 0L
    }

    companion object {
        private val blockedHostSuffixes = listOf(
            "doubleclick.net",
            "googlesyndication.com",
            "googleadservices.com",
            "adservice.google.com",
            "pagead2.googlesyndication.com",
            "tpc.googlesyndication.com",
            "ade.googlesyndication.com",
            "ad.youtube.com",
            "ads.youtube.com",
            "analytics.google.com",
            "google-analytics.com",
            "googletagmanager.com",
            "static.doubleclick.net"
        )

        private val blockedPathPrefixes = listOf(
            "/pagead/",
            "/api/stats/ads",
            "/ptracking",
            "/get_midroll_info",
            "/youtubei/v1/player/ad_break",
            "/youtubei/v1/log_event",
            "/generate_204",
            "/api/stats/atr"
        )

        private val allowedHosts = listOf(
            "accounts.google.com",
            "myaccount.google.com",
            "ssl.gstatic.com",
            "fonts.gstatic.com",
            "lh3.googleusercontent.com"
        )

        /** Pure helper exposed for unit testing. */
        fun isAdUrl(rawUrl: String): Boolean {
            val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return false
            val host = uri.host?.lowercase(Locale.ROOT) ?: return false
            if (allowedHosts.any { host == it || host.endsWith(".$it") }) return false

            if (blockedHostSuffixes.any { host == it || host.endsWith(".$it") }) {
                return true
            }

            val path = uri.rawPath?.lowercase(Locale.ROOT).orEmpty()
            val query = uri.rawQuery?.lowercase(Locale.ROOT).orEmpty()

            if (host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be") {
                if (blockedPathPrefixes.any { path.startsWith(it) }) return true
                if (path.contains("adformat=") || query.contains("adformat=")) return true
            }

            // Never block real media playback unless marked as an explicit ad request.
            if (host.endsWith("googlevideo.com") && path.contains("initplayback")) {
                if (query.contains("oad=") || query.contains("ctier=l")) return true
            }
            return false
        }

        /** Cosmetic CSS rules hiding common ad/promo containers on mobile and TV YouTube. */
        val COSMETIC_CSS: String = """
            ytm-promoted-sparkles-web-renderer,
            ytm-promoted-video-renderer,
            ytm-companion-slot-renderer,
            ytm-statement-banner-renderer,
            ytm-brand-video-shelf-renderer,
            ytm-in-feed-ad-layout-renderer,
            ytm-ad-slot-renderer,
            ytd-ad-slot-renderer,
            ytd-banner-promo-renderer,
            ytd-promoted-sparkles-web-renderer,
            ytd-companion-slot-renderer,
            ytd-in-feed-ad-layout-renderer,
            .ytp-ad-overlay-container,
            .ytp-ad-message-container,
            .ytp-ad-text-overlay,
            .ad-showing .ytp-ad-player-overlay,
            #masthead-ad,
            #player-ads,
            .video-ads {
                display: none !important;
                visibility: hidden !important;
                height: 0 !important;
                min-height: 0 !important;
                max-height: 0 !important;
                overflow: hidden !important;
            }
        """.trimIndent().replace("\n", " ")

        /**
         * Injects cosmetic CSS, ad-skipper, optional background playback visibility patch,
         * and lightweight playback bridge callbacks to native Android code.
         */
        fun buildInjectedScript(
            adBlockEnabled: Boolean,
            keepPlayingInBackground: Boolean
        ): String {
            val cssEscaped = COSMETIC_CSS.replace("'", "\\'")
            return """
                (function() {
                    if (window.__forkTubeInstalled) {
                        window.__forkTubeAdBlock = $adBlockEnabled;
                        window.__forkTubeBgPlay = $keepPlayingInBackground;
                        return;
                    }
                    window.__forkTubeInstalled = true;
                    window.__forkTubeAdBlock = $adBlockEnabled;
                    window.__forkTubeBgPlay = $keepPlayingInBackground;

                    // 1. Background playback visibility override
                    try {
                        var origHidden = Object.getOwnPropertyDescriptor(Document.prototype, 'hidden');
                        var origVis = Object.getOwnPropertyDescriptor(Document.prototype, 'visibilityState');
                        Object.defineProperty(document, 'hidden', {
                            get: function() {
                                if (window.__forkTubeBgPlay) return false;
                                return origHidden && origHidden.get ? origHidden.get.call(document) : false;
                            },
                            configurable: true
                        });
                        Object.defineProperty(document, 'visibilityState', {
                            get: function() {
                                if (window.__forkTubeBgPlay) return 'visible';
                                return origVis && origVis.get ? origVis.get.call(document) : 'visible';
                            },
                            configurable: true
                        });
                    } catch (e) {}
                    window.addEventListener('visibilitychange', function(e) {
                        if (window.__forkTubeBgPlay) e.stopImmediatePropagation();
                    }, true);
                    document.addEventListener('visibilitychange', function(e) {
                        if (window.__forkTubeBgPlay) e.stopImmediatePropagation();
                    }, true);

                    // 2. Cosmetic ad-hide CSS
                    function ensureStyle() {
                        var existing = document.getElementById('forktube-adblock-css');
                        if (window.__forkTubeAdBlock) {
                            if (!existing) {
                                var style = document.createElement('style');
                                style.id = 'forktube-adblock-css';
                                style.textContent = '$cssEscaped';
                                (document.head || document.documentElement).appendChild(style);
                            }
                        } else if (existing) {
                            existing.remove();
                        }
                    }

                    // 3. Auto-skip active video ads + playback state bridge
                    var lastVideoId = '';
                    var lastPlaying = null;
                    var lastTitle = '';

                    function extractVideoId() {
                        try {
                            var url = new URL(window.location.href);
                            var v = url.searchParams.get('v');
                            if (v) return v;
                            var m = url.pathname.match(/\/shorts\/([a-zA-Z0-9_-]{6,})/);
                            if (m) return m[1];
                        } catch (e) {}
                        return '';
                    }

                    function tick() {
                        ensureStyle();
                        var video = document.querySelector('video');
                        if (window.__forkTubeAdBlock) {
                            var skipBtn = document.querySelector('.ytp-ad-skip-button, .ytp-skip-ad-button, .ytp-ad-skip-button-modern, .ytp-ad-overlay-close-button');
                            if (skipBtn) { skipBtn.click(); }
                            var player = document.querySelector('.html5-video-player');
                            var isAd = player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting'));
                            if (isAd && video) {
                                video.muted = true;
                                if (isFinite(video.duration) && video.duration > 0) {
                                    video.currentTime = video.duration;
                                } else {
                                    video.playbackRate = 16.0;
                                }
                            } else if (video && video.playbackRate > 4.0) {
                                video.playbackRate = 1.0;
                                video.muted = false;
                            }
                        }

                        // Report state to native bridge
                        if (window.ForkTubeBridge) {
                            var vid = extractVideoId();
                            var playing = !!(video && !video.paused && !video.ended);
                            var title = (document.title || '').replace(/ - YouTube$/i, '').trim();
                            if (vid !== lastVideoId || playing !== lastPlaying || title !== lastTitle) {
                                lastVideoId = vid;
                                lastPlaying = playing;
                                lastTitle = title;
                                try {
                                    window.ForkTubeBridge.onPlaybackState(vid, title, playing);
                                } catch (e) {}
                            }
                            if (vid && video && !video.paused) {
                                try {
                                    window.ForkTubeBridge.onProgress(vid, video.currentTime || 0);
                                } catch (e) {}
                            }
                        }
                    }

                    window.__forkTubeTogglePlay = function() {
                        var v = document.querySelector('video');
                        if (!v) return;
                        if (v.paused) v.play(); else v.pause();
                    };
                    window.__forkTubeSeekTo = function(sec) {
                        var v = document.querySelector('video');
                        if (v && isFinite(sec)) v.currentTime = sec;
                    };
                    window.__forkTubePause = function() {
                        var v = document.querySelector('video');
                        if (v) v.pause();
                    };
                    window.__forkTubePlay = function() {
                        var v = document.querySelector('video');
                        if (v) v.play();
                    };

                    setInterval(tick, 500);
                    tick();
                })();
            """.trimIndent()
        }
    }
}
