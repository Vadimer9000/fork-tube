package ru.forktube.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI
import java.util.Locale

/**
 * Multi-layer client-side ad & tracking filter for YouTube and RuTube WebView clients:
 * 1) Network request host/path blocking (safe for login and real video streams)
 * 2) Cosmetic CSS injection hiding ad slots, banners, and upsells
 * 3) Auto-skip ad button clicker, playback speed, background visibility hook,
 *    and optional spatial D-pad navigation for TV mode on non-Leanback sites (RuTube).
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
            // YouTube / Google Ads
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
            "static.doubleclick.net",
            // RuTube / Yandex / Mail.ru Ads & Telemetry
            "yabs.yandex.ru",
            "an.yandex.ru",
            "mc.yandex.ru",
            "mc.yandex.com",
            "adfox.yandex.ru",
            "yandexadexchange.net",
            "ad.mail.ru",
            "r.mradx.net",
            "ads.rutube.ru",
            "stat.rutube.ru",
            "sentry.rutube.ru",
            "tns-counter.ru"
        )

        private val ytBlockedPathPrefixes = listOf(
            "/pagead/",
            "/api/stats/ads",
            "/ptracking",
            "/get_midroll_info",
            "/youtubei/v1/player/ad_break",
            "/youtubei/v1/log_event",
            "/generate_204",
            "/api/stats/atr"
        )

        private val rtBlockedPathPrefixes = listOf(
            "/api/ads/",
            "/tracks/",
            "/pangolin/api/web/ad",
            "/ad/"
        )

        private val allowedHosts = listOf(
            "accounts.google.com",
            "myaccount.google.com",
            "ssl.gstatic.com",
            "fonts.gstatic.com",
            "lh3.googleusercontent.com",
            "id.vk.com",
            "passport.yandex.ru"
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

            // YouTube paths
            if (host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be") {
                if (ytBlockedPathPrefixes.any { path.startsWith(it) }) return true
                if (path.contains("adformat=") || query.contains("adformat=")) return true
            }

            // RuTube ad paths (never block /api/play/, /api/video/, /api/search/, or HLS streams)
            if (host == "rutube.ru" || host.endsWith(".rutube.ru")) {
                if (host == "frontend.rutube.ru" && path.startsWith("/ads/")) return true
                if (rtBlockedPathPrefixes.any { path.startsWith(it) }) return true
            }

            // Never block real media playback unless marked as an explicit ad request.
            if (host.endsWith("googlevideo.com") && path.contains("initplayback")) {
                if (query.contains("oad=") || query.contains("ctier=l")) return true
            }
            return false
        }

        /** Cosmetic CSS rules hiding ad/promo containers on YouTube (mobile/TV) and RuTube. */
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
            .video-ads,
            [class*="ad-banner"],
            [class*="advertising"],
            [data-testid*="banner-ad"],
            [data-testid*="ad-slot"],
            .ad-module,
            .adv-module,
            .wdp-adv-module,
            .video-ad-overlay,
            .yandex_rtb,
            [id^="yandex_rtb"],
            [id^="adfox_"] {
                display: none !important;
                visibility: hidden !important;
                height: 0 !important;
                min-height: 0 !important;
                max-height: 0 !important;
                overflow: hidden !important;
            }
            .ft-spatial-focus {
                outline: 3px solid #0EA593 !important;
                outline-offset: 2px !important;
                border-radius: 6px !important;
            }
        """.trimIndent().replace("\n", " ")

        /**
         * Injects cosmetic CSS, ad-skipper (YouTube + RuTube), optional background playback hook,
         * playback state bridge, media helpers (seek/speed/fullscreen), and spatial D-pad navigator.
         */
        fun buildInjectedScript(
            adBlockEnabled: Boolean,
            keepPlayingInBackground: Boolean,
            playbackSpeed: Float = 1.0f,
            enableSpatialNav: Boolean = false
        ): String {
            val cssEscaped = COSMETIC_CSS.replace("'", "\\'")
            val speed = playbackSpeed.coerceIn(0.5f, 2.5f)
            return """
                (function() {
                    window.__forkTubeAdBlock = $adBlockEnabled;
                    window.__forkTubeBgPlay = $keepPlayingInBackground;
                    window.__forkTubeSpeed = $speed;
                    window.__forkTubeSpatialEnabled = $enableSpatialNav;

                    if (window.__forkTubeInstalled) {
                        var v = document.querySelector('video');
                        if (v && Math.abs(v.playbackRate - window.__forkTubeSpeed) > 0.05 && v.playbackRate <= 4.0) {
                            v.playbackRate = window.__forkTubeSpeed;
                        }
                        if (!window.__forkTubeSpatialEnabled) {
                            var oldF = document.querySelector('.ft-spatial-focus');
                            if (oldF) oldF.classList.remove('ft-spatial-focus');
                        }
                        return;
                    }
                    window.__forkTubeInstalled = true;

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

                    // 2. Cosmetic CSS (ad hiding + TV focus ring)
                    function ensureStyle() {
                        var existing = document.getElementById('forktube-adblock-css');
                        if (window.__forkTubeAdBlock || window.__forkTubeSpatialEnabled) {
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

                    // 3. Detect platform & video ID (YouTube + RuTube)
                    function detectPlatform() {
                        var h = (window.location.hostname || '').toLowerCase();
                        if (h.indexOf('rutube.ru') !== -1) return 'rutube';
                        return 'youtube';
                    }

                    function extractVideoId() {
                        try {
                            var url = new URL(window.location.href);
                            var h = url.hostname.toLowerCase();
                            if (h.indexOf('rutube.ru') !== -1) {
                                var rm = url.pathname.match(/\/(?:video|shorts|play\/embed)\/(?:private\/)?([a-zA-Z0-9]{16,})/);
                                return rm ? rm[1] : '';
                            }
                            var v = url.searchParams.get('v');
                            if (v) return v;
                            var ym = url.pathname.match(/\/shorts\/([a-zA-Z0-9_-]{6,})/);
                            if (ym) return ym[1];
                        } catch (e) {}
                        return '';
                    }

                    function cleanTitle(raw) {
                        return (raw || '')
                            .replace(/\s*-\s*YouTube$/i, '')
                            .replace(/\s*[—-]\s*RUTUBE$/i, '')
                            .replace(/\s*[—-]\s*смотреть видео онлайн.*$/i, '')
                            .trim();
                    }

                    // 4. Auto-skip ads (YouTube + RuTube), playback speed & bridge sync
                    var lastVideoId = '';
                    var lastPlaying = null;
                    var lastTitle = '';

                    function clickSkipButtons() {
                        var selectors = [
                            '.ytp-ad-skip-button',
                            '.ytp-skip-ad-button',
                            '.ytp-ad-skip-button-modern',
                            '.ytp-ad-overlay-close-button',
                            '[class*="skip-ad"]',
                            '[class*="adSkip"]',
                            '[data-testid="skip-ad"]'
                        ];
                        for (var i = 0; i < selectors.length; i++) {
                            var btn = document.querySelector(selectors[i]);
                            if (btn && btn.offsetParent !== null) {
                                btn.click();
                                return true;
                            }
                        }
                        return false;
                    }

                    function tick() {
                        ensureStyle();
                        var video = document.querySelector('video');
                        var platform = detectPlatform();
                        var isAd = false;

                        if (window.__forkTubeAdBlock) {
                            clickSkipButtons();
                            var player = document.querySelector('.html5-video-player');
                            if (player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting'))) {
                                isAd = true;
                            }
                            if (platform === 'rutube') {
                                var rtAd = document.querySelector('[class*="adv-timer"], [class*="ad-countdown"], [class*="adBreak"]');
                                if (rtAd && rtAd.offsetParent !== null) isAd = true;
                            }
                            if (isAd && video) {
                                video.muted = true;
                                if (isFinite(video.duration) && video.duration > 0 && video.duration < 180) {
                                    video.currentTime = video.duration;
                                } else {
                                    video.playbackRate = 16.0;
                                }
                            } else if (video) {
                                if (video.playbackRate > 4.0) {
                                    video.muted = false;
                                    video.playbackRate = window.__forkTubeSpeed || 1.0;
                                } else if (Math.abs(video.playbackRate - (window.__forkTubeSpeed || 1.0)) > 0.05) {
                                    video.playbackRate = window.__forkTubeSpeed || 1.0;
                                }
                            }
                        } else if (video && Math.abs(video.playbackRate - (window.__forkTubeSpeed || 1.0)) > 0.05) {
                            video.playbackRate = window.__forkTubeSpeed || 1.0;
                        }

                        if (window.ForkTubeBridge) {
                            var vid = extractVideoId();
                            var playing = !!(video && !video.paused && !video.ended);
                            var title = cleanTitle(document.title);
                            if (vid !== lastVideoId || playing !== lastPlaying || title !== lastTitle) {
                                lastVideoId = vid;
                                lastPlaying = playing;
                                lastTitle = title;
                                try {
                                    window.ForkTubeBridge.onPlaybackState(platform, vid, title, playing);
                                } catch (e) {}
                            }
                            if (vid && video && !video.paused && !isAd) {
                                try {
                                    window.ForkTubeBridge.onProgress(platform, vid, video.currentTime || 0);
                                } catch (e) {}
                            }
                        }
                    }

                    // 5. Playback control API called from native UI / notification / remote keys
                    window.__forkTubeTogglePlay = function() {
                        var v = document.querySelector('video');
                        if (!v) return;
                        if (v.paused) v.play(); else v.pause();
                    };
                    window.__forkTubeSeekTo = function(sec) {
                        var v = document.querySelector('video');
                        if (v && isFinite(sec)) v.currentTime = Math.max(0, sec);
                    };
                    window.__forkTubeSeekBy = function(deltaSec) {
                        var v = document.querySelector('video');
                        if (!v || !isFinite(deltaSec)) return;
                        var next = Math.max(0, (v.currentTime || 0) + deltaSec);
                        if (isFinite(v.duration) && v.duration > 0) next = Math.min(next, v.duration - 0.5);
                        v.currentTime = next;
                    };
                    window.__forkTubePause = function() {
                        var v = document.querySelector('video');
                        if (v) v.pause();
                    };
                    window.__forkTubePlay = function() {
                        var v = document.querySelector('video');
                        if (v) v.play();
                    };
                    window.__forkTubeSetSpeed = function(spd) {
                        window.__forkTubeSpeed = spd;
                        var v = document.querySelector('video');
                        if (v && isFinite(spd)) v.playbackRate = spd;
                    };
                    window.__forkTubeToggleFullscreen = function() {
                        var doc = document;
                        if (doc.fullscreenElement) {
                            doc.exitFullscreen && doc.exitFullscreen();
                            return;
                        }
                        var v = doc.querySelector('video');
                        var fsBtn = doc.querySelector('.ytp-fullscreen-button, [class*="fullscreen"], [aria-label*="полный"], [title*="Полный"], [title*="Full"]');
                        if (fsBtn) { fsBtn.click(); return; }
                        if (v && v.requestFullscreen) v.requestFullscreen();
                    };

                    // 6. Lightweight spatial D-pad navigation for RuTube on Android TV
                    var spatialEl = null;
                    function getFocusable() {
                        var raw = document.querySelectorAll('a[href], button:not([disabled]), input, [role="button"], [tabindex="0"], video');
                        var out = [];
                        var vw = window.innerWidth || 1280;
                        var vh = window.innerHeight || 720;
                        for (var i = 0; i < raw.length; i++) {
                            var el = raw[i];
                            var rect = el.getBoundingClientRect();
                            if (rect.width < 28 || rect.height < 20) continue;
                            if (rect.bottom < -120 || rect.top > vh + 480) continue;
                            if (rect.right < 0 || rect.left > vw) continue;
                            var cs = window.getComputedStyle(el);
                            if (cs.visibility === 'hidden' || cs.display === 'none' || parseFloat(cs.opacity) < 0.1) continue;
                            out.push({ el: el, r: rect });
                        }
                        return out;
                    }
                    function setSpatial(el) {
                        if (spatialEl) spatialEl.classList.remove('ft-spatial-focus');
                        spatialEl = el;
                        if (spatialEl) {
                            spatialEl.classList.add('ft-spatial-focus');
                            try {
                                spatialEl.scrollIntoView({ behavior: 'smooth', block: 'center', inline: 'nearest' });
                            } catch (e) {}
                        }
                    }
                    window.__forkTubeSpatialMove = function(dir) {
                        if (!window.__forkTubeSpatialEnabled) return false;
                        var list = getFocusable();
                        if (!list.length) return false;
                        if (!spatialEl || !document.body.contains(spatialEl)) {
                            // Prefer first visible card or button near top
                            var bestInit = list[0];
                            var bestScore = Infinity;
                            for (var i = 0; i < list.length; i++) {
                                var r = list[i].r;
                                if (r.top >= 0) {
                                    var sc = r.top * 2 + r.left;
                                    if (sc < bestScore) { bestScore = sc; bestInit = list[i]; }
                                }
                            }
                            setSpatial(bestInit.el);
                            return true;
                        }
                        var cur = spatialEl.getBoundingClientRect();
                        var cx = cur.left + cur.width / 2;
                        var cy = cur.top + cur.height / 2;
                        var best = null;
                        var minDist = Infinity;
                        for (var j = 0; j < list.length; j++) {
                            var item = list[j];
                            if (item.el === spatialEl) continue;
                            var tr = item.r;
                            var tx = tr.left + tr.width / 2;
                            var ty = tr.top + tr.height / 2;
                            var dx = tx - cx;
                            var dy = ty - cy;
                            if (dir === 'left' && dx >= -10) continue;
                            if (dir === 'right' && dx <= 10) continue;
                            if (dir === 'up' && dy >= -10) continue;
                            if (dir === 'down' && dy <= 10) continue;
                            var primary = (dir === 'left' || dir === 'right') ? Math.abs(dx) : Math.abs(dy);
                            var secondary = (dir === 'left' || dir === 'right') ? Math.abs(dy) : Math.abs(dx);
                            var dist = primary + secondary * 2.4;
                            if (dist < minDist) { minDist = dist; best = item.el; }
                        }
                        if (best) {
                            setSpatial(best);
                            return true;
                        }
                        if (dir === 'down') { window.scrollBy(0, 320); return true; }
                        if (dir === 'up') { window.scrollBy(0, -320); return true; }
                        return false;
                    };
                    window.__forkTubeSpatialActivate = function() {
                        if (!window.__forkTubeSpatialEnabled) return false;
                        if (!spatialEl || !document.body.contains(spatialEl)) return false;
                        if (spatialEl.tagName === 'VIDEO') {
                            window.__forkTubeTogglePlay();
                            return true;
                        }
                        spatialEl.focus && spatialEl.focus();
                        spatialEl.click();
                        return true;
                    };

                    setInterval(tick, 500);
                    tick();
                })();
            """.trimIndent()
        }
    }
}
