package ru.forktube.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeParsersTest {
    @Test fun parsesYouTubeInnerTubeVideosAndStreams() {
        val browseJson = JSONObject(
            """
            {
              "contents": [
                {
                  "videoRenderer": {
                    "videoId": "dQw4w9WgXcQ",
                    "title": {"runs": [{"text": "Test Video Title"}]},
                    "ownerText": {"runs": [{"text": "Test Channel", "navigationEndpoint": {"browseEndpoint": {"browseId": "UC123456"}}}]},
                    "lengthText": {"simpleText": "3:33"},
                    "shortViewCountText": {"simpleText": "10 тыс. просмотров"},
                    "thumbnail": {"thumbnails": [{"url": "//i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"}]}
                  }
                }
              ]
            }
            """.trimIndent()
        )
        val videos = YouTubeInnerTubeClient.parseInnerTubeVideos(browseJson)
        assertEquals(1, videos.size)
        assertEquals("dQw4w9WgXcQ", videos[0].id)
        assertEquals("Test Video Title", videos[0].title)
        assertEquals("Test Channel", videos[0].channelName)
        assertEquals("UC123456", videos[0].channelId)
        assertEquals(213L, videos[0].durationSec)
        assertTrue(videos[0].thumbnailUrl.startsWith("https://"))

        val playerJson = JSONObject(
            """
            {
              "streamingData": {
                "formats": [
                  {"url": "https://example.com/360.mp4", "height": 360, "qualityLabel": "360p", "mimeType": "video/mp4"}
                ],
                "adaptiveFormats": [
                  {"url": "https://example.com/1080.mp4", "height": 1080, "bitrate": 4000000, "qualityLabel": "1080p", "mimeType": "video/mp4; codecs=avc1"},
                  {"url": "https://example.com/audio.m4a", "bitrate": 128000, "mimeType": "audio/mp4; codecs=mp4a.40.2"}
                ]
              }
            }
            """.trimIndent()
        )
        val streams = YouTubeInnerTubeClient.parsePlayerStreams(playerJson, "TestUA")
        assertEquals(2, streams.size)
        // Muxed MP4 is sorted before split adaptive MP4 to reduce HTTP 403 risk
        assertEquals("360p", streams[0].label)
        assertEquals(null, streams[0].audioUrl)
        assertEquals("1080p", streams[1].label)
        assertEquals("https://example.com/audio.m4a", streams[1].audioUrl)
    }

    @Test fun parsesYouTubeLockupViewModelAndRuTubeHistory() {
        val lockupJson = JSONObject(
            """
            {
              "lockupViewModel": {
                "contentId": "abcDEF12345",
                "contentType": "LOCKUP_CONTENT_TYPE_VIDEO",
                "contentImage": {
                  "thumbnailViewModel": {
                    "image": {"sources": [{"url": "https://i.ytimg.com/vi/abcDEF12345/hq720.jpg"}]}
                  }
                },
                "metadata": {
                  "lockupMetadataViewModel": {
                    "title": {"content": "Modern Card Video"},
                    "metadata": {
                      "contentMetadataViewModel": {
                        "metadataRows": [
                          {"metadataParts": [{"text": {"content": "Modern Channel"}}]},
                          {"metadataParts": [{"text": {"content": "5 тыс."}}, {"text": {"content": "2 дня назад"}}]}
                        ]
                      }
                    }
                  }
                }
              }
            }
            """.trimIndent()
        )
        val ytItems = YouTubeInnerTubeClient.parseInnerTubeVideos(lockupJson)
        assertEquals(1, ytItems.size)
        assertEquals("abcDEF12345", ytItems[0].id)
        assertEquals("Modern Card Video", ytItems[0].title)
        assertEquals("Modern Channel", ytItems[0].channelName)

        val rtHistJson = JSONObject(
            """
            {
              "results": [
                {
                  "video": {
                    "id": "abcdef0123456789abcdef0123456789",
                    "title": "Watched Video",
                    "duration": 90,
                    "author": {"id": 7, "name": "Chan"}
                  }
                }
              ]
            }
            """.trimIndent()
        )
        val rtItems = RuTubeApiClient.parseRuTubeVideoList(rtHistJson)
        assertEquals(1, rtItems.size)
        assertEquals("Watched Video", rtItems[0].title)
    }

    @Test fun parsesRuTubeVideoListAndPlayOptions() {
        val listJson = JSONObject(
            """
            {
              "results": [
                {
                  "id": "0123456789abcdef0123456789abcdef",
                  "title": "RuTube Sample",
                  "duration": 125,
                  "hits": 25400,
                  "thumbnail_url": "https://pic.rutube.ru/thumb.jpg",
                  "author": {"id": 42, "name": "RuChannel", "avatar_url": "https://pic.rutube.ru/av.jpg"}
                }
              ]
            }
            """.trimIndent()
        )
        val videos = RuTubeApiClient.parseRuTubeVideoList(listJson)
        assertEquals(1, videos.size)
        assertEquals("RuTube Sample", videos[0].title)
        assertEquals("2:05", videos[0].durationText)
        assertEquals("RuChannel", videos[0].channelName)
        assertEquals("42", videos[0].channelId)

        val optsJson = JSONObject(
            """
            {
              "video_balancer": {
                "m3u8": "https://bl.rutube.ru/route/master.m3u8"
              }
            }
            """.trimIndent()
        )
        val streams = RuTubeApiClient.parseRuTubePlayOptions(optsJson)
        assertEquals(1, streams.size)
        assertTrue(streams[0].isHls)
        assertEquals("https://bl.rutube.ru/route/master.m3u8", streams[0].url)
    }

    @Test fun extractsVideoIdsFromDeepLinks() {
        val yt = extractVideoIdFromUrl("https://youtu.be/dQw4w9WgXcQ")
        assertEquals(VideoPlatform.YOUTUBE to "dQw4w9WgXcQ", yt)
        val ytWatch = extractVideoIdFromUrl("https://www.youtube.com/watch?v=abcDEF12345&t=10")
        assertEquals(VideoPlatform.YOUTUBE to "abcDEF12345", ytWatch)
        val rt = extractVideoIdFromUrl("https://rutube.ru/video/0123456789abcdef0123456789abcdef/")
        assertEquals(VideoPlatform.RUTUBE to "0123456789abcdef0123456789abcdef", rt)
    }
}
