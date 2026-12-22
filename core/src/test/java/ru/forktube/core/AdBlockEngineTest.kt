package ru.forktube.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockEngineTest {
    @Test fun blocksKnownAdHostsAndPaths() {
        assertTrue(AdBlockEngine.isAdUrl("https://googleads.g.doubleclick.net/pagead/id"))
        assertTrue(AdBlockEngine.isAdUrl("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
        assertTrue(AdBlockEngine.isAdUrl("https://www.youtube.com/api/stats/ads?ns=yt"))
        assertTrue(AdBlockEngine.isAdUrl("https://m.youtube.com/youtubei/v1/player/ad_break"))
        assertTrue(AdBlockEngine.isAdUrl("https://www.youtube.com/get_midroll_info?v=abc"))
    }

    @Test fun allowsVideoPlaybackAndGoogleLogin() {
        assertFalse(AdBlockEngine.isAdUrl("https://accounts.google.com/ServiceLogin"))
        assertFalse(AdBlockEngine.isAdUrl("https://m.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(AdBlockEngine.isAdUrl("https://rr1---sn-test.googlevideo.com/videoplayback?itag=22"))
        assertFalse(AdBlockEngine.isAdUrl("https://www.youtube.com/youtubei/v1/browse"))
    }
}
