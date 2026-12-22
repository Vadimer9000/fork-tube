package ru.forktube.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockEngineTest {
    @Test fun blocksKnownYouTubeAdHostsAndPaths() {
        assertTrue(AdBlockEngine.isAdUrl("https://googleads.g.doubleclick.net/pagead/id"))
        assertTrue(AdBlockEngine.isAdUrl("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
        assertTrue(AdBlockEngine.isAdUrl("https://www.youtube.com/api/stats/ads?ns=yt"))
        assertTrue(AdBlockEngine.isAdUrl("https://m.youtube.com/youtubei/v1/player/ad_break"))
        assertTrue(AdBlockEngine.isAdUrl("https://www.youtube.com/get_midroll_info?v=abc"))
    }

    @Test fun blocksKnownRuTubeAdHostsAndPaths() {
        assertTrue(AdBlockEngine.isAdUrl("https://yabs.yandex.ru/meta/123"))
        assertTrue(AdBlockEngine.isAdUrl("https://mc.yandex.ru/watch/999"))
        assertTrue(AdBlockEngine.isAdUrl("https://ads.rutube.ru/vast.xml"))
        assertTrue(AdBlockEngine.isAdUrl("https://rutube.ru/api/ads/preroll"))
        assertTrue(AdBlockEngine.isAdUrl("https://frontend.rutube.ru/ads/banner.js"))
    }

    @Test fun allowsVideoPlaybackAndAuthForBothPlatforms() {
        assertFalse(AdBlockEngine.isAdUrl("https://accounts.google.com/ServiceLogin"))
        assertFalse(AdBlockEngine.isAdUrl("https://m.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(AdBlockEngine.isAdUrl("https://rr1---sn-test.googlevideo.com/videoplayback?itag=22"))
        assertFalse(AdBlockEngine.isAdUrl("https://www.youtube.com/youtubei/v1/browse"))
        assertFalse(AdBlockEngine.isAdUrl("https://rutube.ru/video/0123456789abcdef0123456789abcdef/"))
        assertFalse(AdBlockEngine.isAdUrl("https://rutube.ru/api/play/options/abc123/?format=json"))
        assertFalse(AdBlockEngine.isAdUrl("https://rutube.ru/api/video/abc123/?format=json"))
        assertFalse(AdBlockEngine.isAdUrl("https://id.vk.com/auth"))
        assertFalse(AdBlockEngine.isAdUrl("https://passport.yandex.ru/auth"))
    }

    @Test fun buildsPlatformSearchAndHomeUrls() {
        assertEquals("https://m.youtube.com/", PlatformRoutes.home(VideoPlatform.YOUTUBE, UiMode.PHONE))
        assertEquals("https://www.youtube.com/tv", PlatformRoutes.home(VideoPlatform.YOUTUBE, UiMode.TV))
        assertEquals("https://rutube.ru/", PlatformRoutes.home(VideoPlatform.RUTUBE, UiMode.PHONE))
        assertEquals("https://rutube.ru/", PlatformRoutes.home(VideoPlatform.RUTUBE, UiMode.TV))
        assertEquals(
            "https://rutube.ru/search/?query=%D0%BA%D0%BE%D1%82",
            PlatformRoutes.search(VideoPlatform.RUTUBE, UiMode.PHONE, "кот")
        )
        assertEquals(
            VideoPlatform.RUTUBE,
            PlatformRoutes.detectPlatform("https://rutube.ru/video/12345/")
        )
        assertEquals(
            VideoPlatform.YOUTUBE,
            PlatformRoutes.detectPlatform("https://youtu.be/dQw4w9WgXcQ")
        )
    }
}
