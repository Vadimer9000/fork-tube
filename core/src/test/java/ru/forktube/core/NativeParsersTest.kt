package ru.forktube.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
                    "publishedTimeText": {"simpleText": "6 часов назад"},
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
        assertEquals("6 ч назад", videos[0].publishedText)
        assertFalse(videos[0].isLive)
        assertTrue(videos[0].thumbnailUrl.startsWith("https://"))

        val playerJson = JSONObject(
            """
            {
              "streamingData": {
                "formats": [
                  {"url": "https://rr1.googlevideo.com/videoplayback?expire=1900000000&n=abc", "height": 360, "qualityLabel": "360p", "mimeType": "video/mp4"},
                  {"signatureCipher": "s=xyz&url=https://example.com/locked", "height": 720, "qualityLabel": "720p", "mimeType": "video/mp4"}
                ],
                "adaptiveFormats": [
                  {"url": "https://rr1.googlevideo.com/videoplayback?expire=1900000000&h=1080", "height": 1080, "bitrate": 4000000, "qualityLabel": "1080p", "mimeType": "video/mp4; codecs=avc1"},
                  {"url": "https://rr1.googlevideo.com/videoplayback?expire=1900000000&a=1", "bitrate": 128000, "mimeType": "audio/mp4; codecs=mp4a.40.2"}
                ]
              }
            }
            """.trimIndent()
        )
        val flags = YouTubeInnerTubeClient.inspectRawFormatFlags(playerJson)
        assertTrue(flags.hasSignature)
        assertTrue(flags.hasNParam)

        val streams = YouTubeInnerTubeClient.parsePlayerStreams(playerJson, "TestUA", sourceClient = "ANDROID_VR")
        // Undeciphered signatureCipher must be skipped; 1080p adaptive must be sorted before 360p muxed!
        assertEquals(2, streams.size)
        assertEquals("1080p", streams[0].shortLabel)
        assertEquals("https://rr1.googlevideo.com/videoplayback?expire=1900000000&a=1", streams[0].audioUrl)
        assertEquals("360p", streams[1].shortLabel)
        assertEquals(null, streams[1].audioUrl)
    }

    @Test fun parsesYouTubeLockupViewModelCommentsAndSuggest() {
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
        assertEquals("2 д назад", ytItems[0].publishedText)
        assertFalse(ytItems[0].isLive)

        val commentsJson = JSONObject(
            """
            {
              "onResponseReceivedEndpoints": [
                {
                  "commentEntityPayload": {
                    "properties": {"commentId": "c1", "content": {"content": "Отличное видео!"}, "publishedTime": "3 дня назад"},
                    "author": {"displayName": "Иван", "avatarThumbnailUrl": "https://example.com/a.jpg"},
                    "toolbar": {"likeCountNotliked": "42", "replyCount": "3"}
                  }
                }
              ]
            }
            """.trimIndent()
        )
        val comments = YouTubeInnerTubeClient.parseCommentsResponse(commentsJson)
        assertEquals(1, comments.items.size)
        assertEquals("Иван", comments.items[0].authorName)
        assertEquals("42", comments.items[0].likesText)
        assertEquals(3, comments.items[0].replyCount)

        val suggestRaw = """window.google.ac.h(["кот",[["котики",0],["кот смешные видео",0]]])"""
        val suggestions = YouTubeInnerTubeClient.parseSuggestResponse(suggestRaw)
        assertEquals(listOf("котики", "кот смешные видео"), suggestions)
    }

    @Test fun parsesRuTubeVideoListCommentsAndPlayOptions() {
        val listJson = JSONObject(
            """
            {
              "results": [
                {
                  "id": "0123456789abcdef0123456789abcdef",
                  "title": "RuTube Sample",
                  "duration": 125,
                  "hits": 25400,
                  "like_count": 320,
                  "is_vertical": true,
                  "publication_ts": "2020-01-01T10:00:00+03:00",
                  "thumbnail_url": "//pic.rutube.ru/thumb.jpg",
                  "author": {"id": 42, "name": "RuChannel", "avatar_url": "//pic.rutube.ru/av.jpg"}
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
        assertTrue(videos[0].isShort)
        assertEquals("320", videos[0].likesText)
        assertTrue(videos[0].thumbnailUrl.startsWith("https://"))
        assertTrue(videos[0].channelAvatarUrl.startsWith("https://"))
        assertTrue(videos[0].publishedText.contains("г назад"))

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
        assertEquals("Авто", streams[0].shortLabel)
        assertTrue(streams[0].sheetLabel.contains("HLS"))
        assertEquals("https://rutube.ru/", streams[0].headers["Referer"])

        val rtComments = RuTubeApiClient.parseRuTubeComments(
            JSONObject("""{"results":[{"id":"1","text":"Круто!","author":{"name":"Олег"},"likes_number":5}]}""")
        )
        assertEquals(1, rtComments.size)
        assertEquals("Олег", rtComments[0].authorName)
        assertEquals("5", rtComments[0].likesText)
    }

    @Test fun extractsVideoIdsFromDeepLinks() {
        assertEquals(VideoPlatform.YOUTUBE to "dQw4w9WgXcQ", extractVideoIdFromUrl("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals(VideoPlatform.YOUTUBE to "abcDEF12345", extractVideoIdFromUrl("https://www.youtube.com/watch?v=abcDEF12345&t=10"))
        assertEquals(VideoPlatform.YOUTUBE to "abcDEF12345", extractVideoIdFromUrl("https://youtube.com/shorts/abcDEF12345"))
        assertEquals(
            VideoPlatform.RUTUBE to "0123456789abcdef0123456789abcdef",
            extractVideoIdFromUrl("https://rutube.ru/video/0123456789abcdef0123456789abcdef/")
        )
    }
}
