package ru.forktube.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CoreFormatAndDiagnosticsTest {
    @Test fun formatsRussianRelativeDatesAndRejectsInvalidValues() {
        val now = Instant.parse("2026-12-22T18:00:00Z")
        assertEquals("только что", RelativeDateFormatter.format("2026-12-22T17:59:30Z", now))
        assertEquals("15 мин назад", RelativeDateFormatter.format("2026-12-22T17:45:00Z", now))
        assertEquals("6 ч назад", RelativeDateFormatter.format("2026-12-22T12:00:00Z", now))
        assertEquals("2 д назад", RelativeDateFormatter.format("2026-12-20T18:00:00Z", now))
        assertEquals("3 нед назад", RelativeDateFormatter.format("2026-12-01T18:00:00Z", now))
        assertEquals("6 мес назад", RelativeDateFormatter.format("2026-06-20T18:00:00Z", now))
        assertEquals("2 г назад", RelativeDateFormatter.format("2024-12-01T18:00:00Z", now))
        // RuTube ISO-8601 with timezone offset
        assertEquals("3 ч назад", RelativeDateFormatter.format("2026-12-22T18:00:00+03:00", now))
        // Verbose YouTube strings compacted cleanly
        assertEquals("6 ч назад", RelativeDateFormatter.format("6 часов назад", now))
        assertEquals("2 д назад", RelativeDateFormatter.format("2 дня назад", now))
        assertEquals("5 мин назад", RelativeDateFormatter.format("5 минут назад", now))
        assertEquals("1 г назад", RelativeDateFormatter.format("1 год назад", now))
        // Null, blank, invalid inputs must return empty string (never "2025-06...")
        assertEquals("", RelativeDateFormatter.format(null, now))
        assertEquals("", RelativeDateFormatter.format("", now))
        assertEquals("", RelativeDateFormatter.format("   ", now))
        assertEquals("", RelativeDateFormatter.format("2025-99-99", now))
    }

    @Test fun formatsCompactCountsAndShortQualityLabels() {
        assertEquals("84,8 тыс.", formatCompactCount(84_800L))
        assertEquals("2 млн", formatCompactCount(2_000_000L))
        assertEquals("7,6 тыс.", formatCompactCount(7_600L))
        assertEquals("84,8 тыс. просмотров", formatViewsLabel(84_800L))
        assertEquals("", formatCompactCount(0L))

        assertEquals("Авто", formatShortQualityLabel(0, isAuto = true))
        assertEquals("Авто", formatShortQualityLabel(1080, isAuto = true))
        assertEquals("4K", formatShortQualityLabel(2160))
        assertEquals("1440p", formatShortQualityLabel(1440))
        assertEquals("1080p", formatShortQualityLabel(1080))
        assertEquals("720p", formatShortQualityLabel(720))
        assertEquals("360p", formatShortQualityLabel(360))
    }

    @Test fun isolatesPerStreamHeadersBetweenNativeAndWebClients() {
        val nativePlayer = YouTubeInnerTubeClient.buildInnerTubePlayerHeaders(
            clientName = "ANDROID_VR",
            clientIdHeader = "28",
            clientVersion = "1.65.10",
            userAgent = "VR-UA",
            isWeb = false,
            sendAuth = false,
            originUrl = "https://www.youtube.com",
            cookieHeader = "SAPISID=secret123",
            authHeader = "SAPISIDHASH 123_abc"
        )
        assertFalse(nativePlayer.containsKey("Cookie"))
        assertFalse(nativePlayer.containsKey("Origin"))
        assertFalse(nativePlayer.containsKey("Referer"))
        assertFalse(nativePlayer.containsKey("Authorization"))
        assertEquals("28", nativePlayer["X-YouTube-Client-Name"])

        val webPlayer = YouTubeInnerTubeClient.buildInnerTubePlayerHeaders(
            clientName = "WEB",
            clientIdHeader = "1",
            clientVersion = "2.20250601.00.00",
            userAgent = "Mozilla/5.0",
            isWeb = true,
            sendAuth = true,
            originUrl = "https://www.youtube.com",
            cookieHeader = "SAPISID=secret123",
            authHeader = "SAPISIDHASH 123_abc"
        )
        assertEquals("SAPISID=secret123", webPlayer["Cookie"])
        assertEquals("https://www.youtube.com", webPlayer["Origin"])
        assertEquals("https://www.youtube.com/", webPlayer["Referer"])
        assertEquals("SAPISIDHASH 123_abc", webPlayer["Authorization"])

        val nativeMedia = YouTubeInnerTubeClient.buildStreamPlaybackHeaders(
            platform = VideoPlatform.YOUTUBE,
            isWebClient = false,
            originUrl = "https://www.youtube.com",
            userAgent = "IOS-UA",
            cookieHeader = "SAPISID=secret"
        )
        assertFalse(nativeMedia.containsKey("Cookie"))
        assertFalse(nativeMedia.containsKey("Referer"))
        assertFalse(nativeMedia.containsKey("Origin"))

        val rtMedia = YouTubeInnerTubeClient.buildStreamPlaybackHeaders(
            platform = VideoPlatform.RUTUBE,
            isWebClient = true,
            userAgent = "RT-UA",
            cookieHeader = "sessionid=abc"
        )
        assertEquals("https://rutube.ru/", rtMedia["Referer"])
        assertEquals("https://rutube.ru", rtMedia["Origin"])
        assertEquals("sessionid=abc", rtMedia["Cookie"])
    }

    @Test fun enforcesUnknownDurationIsNeverLive() {
        val (live1, dur1) = resolveIsLiveAndDuration(explicitLive = false, rawDurationSec = 0L)
        assertFalse(live1)
        assertEquals(0L, dur1)
        assertEquals("", formatDurationBadge(live1, dur1))

        val (live2, dur2) = resolveIsLiveAndDuration(explicitLive = true, rawDurationSec = 0L)
        assertTrue(live2)
        assertEquals("ЭФИР", formatDurationBadge(live2, dur2))

        val (live3, dur3) = resolveIsLiveAndDuration(explicitLive = true, rawDurationSec = 600L)
        assertFalse(live3)
        assertEquals("10:00", formatDurationBadge(live3, dur3))
    }

    @Test fun parsesExpiryAndSelectsBestNonExpiredQuality() {
        val futureSec = (System.currentTimeMillis() / 1000L) + 3600L
        val pastSec = (System.currentTimeMillis() / 1000L) - 100L
        val expiredUrl = "https://rr1.googlevideo.com/v?expire=$pastSec"
        val futureUrl = "https://rr1.googlevideo.com/v?expire=$futureSec"
        val expiredQ = StreamQuality("1080p", expiredUrl, height = 1080, expiresAtMs = parseStreamExpiryMs(expiredUrl))
        val q360 = StreamQuality("360p", futureUrl, height = 360, expiresAtMs = parseStreamExpiryMs(futureUrl))
        val q1080 = StreamQuality("1080p", futureUrl, audioUrl = "https://a", height = 1080, expiresAtMs = parseStreamExpiryMs(futureUrl))
        val q2160 = StreamQuality("2160p", futureUrl, audioUrl = "https://a", height = 2160, expiresAtMs = parseStreamExpiryMs(futureUrl))

        assertTrue(expiredQ.isExpired())
        assertFalse(q1080.isExpired())
        assertEquals(1080, pickPreferredQuality(listOf(expiredQ, q360, q1080, q2160), maxAutoHeight = 1080)?.height)
        assertEquals(2160, pickPreferredQuality(listOf(q360, q1080, q2160), maxAutoHeight = 2160)?.height)
        assertEquals(360, pickPreferredQuality(listOf(q360, q1080), preferredHeight = 360)?.height)
    }

    @Test fun diagnosticsRingBufferLimitsTo15AndRedactsAllSecrets() {
        PlaybackDiagnostics.clear()
        repeat(20) { idx ->
            PlaybackDiagnostics.record(
                PlaybackDiagnosticEntry(
                    timestampMs = 1000L + idx,
                    platform = VideoPlatform.YOUTUBE,
                    videoId = "vid$idx",
                    stage = PlaybackEventStage.EXTRACTION,
                    sourceClient = "IOS",
                    streamType = "HLS",
                    quality = "1080p",
                    streamHost = "https://rr5---sn.googlevideo.com/videoplayback?sig=TOPSECRET&pot=MYTOKEN&n=abc",
                    note = "Cookie: SAPISID=verysecret123; Authorization: SAPISIDHASH 1234_deadbeef; Bearer eyJhbGciOiJIUzI1NiJ9.eyJhIjoxfQ.abcdef123456"
                )
            )
        }
        val snap = PlaybackDiagnostics.snapshot()
        assertEquals(15, snap.size)
        assertEquals("vid19", snap.first().videoId)
        assertEquals("rr5---sn.googlevideo.com", snap.first().streamHost)
        val report = PlaybackDiagnostics.formatReport(snap)
        assertFalse(report.contains("verysecret123"))
        assertFalse(report.contains("deadbeef"))
        assertFalse(report.contains("TOPSECRET"))
        assertFalse(report.contains("MYTOKEN"))
        assertFalse(report.contains("eyJhbGciOi"))
    }

    @Test fun parsesDescriptionTimestamps() {
        assertEquals(155L, parseTimestampToSeconds("02:35"))
        assertEquals(3755L, parseTimestampToSeconds("1:02:35"))
        assertNull(parseTimestampToSeconds("12:99"))
        assertNull(parseTimestampToSeconds("abc"))
    }
}
