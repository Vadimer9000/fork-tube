package ru.forktube.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight local SQLite library:
 * - Subscriptions (YouTube & RuTube channels)
 * - Watch history with playback resume position
 * - Watch later queue
 * - Custom local playlists
 * - Hidden / "Not interested" videos
 * - Search history
 * - JSON export/import + Google Takeout subscriptions import
 */
class LocalLibraryDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE subscriptions (
                platform TEXT NOT NULL,
                channel_id TEXT NOT NULL,
                name TEXT NOT NULL,
                avatar_url TEXT NOT NULL DEFAULT '',
                added_at INTEGER NOT NULL,
                PRIMARY KEY (platform, channel_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE history (
                platform TEXT NOT NULL,
                video_id TEXT NOT NULL,
                title TEXT NOT NULL,
                channel_name TEXT NOT NULL DEFAULT '',
                channel_id TEXT NOT NULL DEFAULT '',
                thumbnail_url TEXT NOT NULL DEFAULT '',
                duration_text TEXT NOT NULL DEFAULT '',
                duration_sec INTEGER NOT NULL DEFAULT 0,
                position_ms INTEGER NOT NULL DEFAULT 0,
                watched_at INTEGER NOT NULL,
                PRIMARY KEY (platform, video_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE watch_later (
                platform TEXT NOT NULL,
                video_id TEXT NOT NULL,
                title TEXT NOT NULL,
                channel_name TEXT NOT NULL DEFAULT '',
                channel_id TEXT NOT NULL DEFAULT '',
                thumbnail_url TEXT NOT NULL DEFAULT '',
                duration_text TEXT NOT NULL DEFAULT '',
                duration_sec INTEGER NOT NULL DEFAULT 0,
                added_at INTEGER NOT NULL,
                PRIMARY KEY (platform, video_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE search_history (
                platform TEXT NOT NULL,
                query TEXT NOT NULL,
                searched_at INTEGER NOT NULL,
                PRIMARY KEY (platform, query)
            )
            """.trimIndent()
        )
        createV2Tables(db)
    }

    private fun createV2Tables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS playlists (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                platform TEXT NOT NULL,
                name TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS playlist_items (
                playlist_id INTEGER NOT NULL,
                platform TEXT NOT NULL,
                video_id TEXT NOT NULL,
                title TEXT NOT NULL,
                channel_name TEXT NOT NULL DEFAULT '',
                channel_id TEXT NOT NULL DEFAULT '',
                thumbnail_url TEXT NOT NULL DEFAULT '',
                duration_text TEXT NOT NULL DEFAULT '',
                duration_sec INTEGER NOT NULL DEFAULT 0,
                added_at INTEGER NOT NULL,
                PRIMARY KEY (playlist_id, platform, video_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS hidden_videos (
                platform TEXT NOT NULL,
                video_id TEXT NOT NULL,
                hidden_at INTEGER NOT NULL,
                PRIMARY KEY (platform, video_id)
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createV2Tables(db)
        }
    }

    private fun bump() {
        _revision.value = _revision.value + 1L
    }

    // --- Subscriptions ---

    fun getSubscriptions(platform: VideoPlatform): List<ChannelRef> = runCatching {
        readableDatabase.rawQuery(
            "SELECT channel_id, name, avatar_url FROM subscriptions WHERE platform = ? ORDER BY added_at DESC",
            arrayOf(platform.storageValue)
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        ChannelRef(
                            id = c.getString(0),
                            platform = platform,
                            name = c.getString(1),
                            avatarUrl = c.getString(2)
                        )
                    )
                }
            }
        }
    }.getOrDefault(emptyList())

    fun isSubscribed(platform: VideoPlatform, channelId: String): Boolean {
        if (channelId.isBlank()) return false
        return runCatching {
            readableDatabase.rawQuery(
                "SELECT 1 FROM subscriptions WHERE platform = ? AND channel_id = ? LIMIT 1",
                arrayOf(platform.storageValue, channelId)
            ).use { it.moveToFirst() }
        }.getOrDefault(false)
    }

    fun upsertSubscription(channel: ChannelRef) {
        if (channel.id.isBlank()) return
        runCatching {
            val cv = ContentValues().apply {
                put("platform", channel.platform.storageValue)
                put("channel_id", channel.id)
                put("name", channel.name.ifBlank { channel.id })
                put("avatar_url", channel.avatarUrl)
                put("added_at", System.currentTimeMillis())
            }
            writableDatabase.insertWithOnConflict("subscriptions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
        bump()
    }

    fun toggleSubscription(channel: ChannelRef): Boolean {
        if (channel.id.isBlank()) return false
        val currently = isSubscribed(channel.platform, channel.id)
        if (currently) {
            runCatching {
                writableDatabase.delete(
                    "subscriptions",
                    "platform = ? AND channel_id = ?",
                    arrayOf(channel.platform.storageValue, channel.id)
                )
            }
            bump()
        } else {
            upsertSubscription(channel)
        }
        return !currently
    }

    // --- Watch History ---

    fun recordHistory(item: VideoItem, positionMs: Long = 0L) {
        if (item.id.isBlank()) return
        runCatching {
            val cv = ContentValues().apply {
                put("platform", item.platform.storageValue)
                put("video_id", item.id)
                put("title", item.title)
                put("channel_name", item.channelName)
                put("channel_id", item.channelId)
                put("thumbnail_url", item.thumbnailUrl)
                put("duration_text", item.durationText)
                put("duration_sec", item.durationSec)
                put("position_ms", positionMs.coerceAtLeast(0L))
                put("watched_at", System.currentTimeMillis())
            }
            writableDatabase.insertWithOnConflict("history", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
        bump()
    }

    fun updateHistoryPosition(platform: VideoPlatform, videoId: String, positionMs: Long) {
        if (videoId.isBlank()) return
        runCatching {
            val cv = ContentValues().apply {
                put("position_ms", positionMs.coerceAtLeast(0L))
                put("watched_at", System.currentTimeMillis())
            }
            writableDatabase.update(
                "history",
                cv,
                "platform = ? AND video_id = ?",
                arrayOf(platform.storageValue, videoId)
            )
        }
    }

    fun getHistoryPosition(platform: VideoPlatform, videoId: String): Long = runCatching {
        readableDatabase.rawQuery(
            "SELECT position_ms FROM history WHERE platform = ? AND video_id = ? LIMIT 1",
            arrayOf(platform.storageValue, videoId)
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
    }.getOrDefault(0L)

    fun getResumePositionsMap(platform: VideoPlatform): Map<String, Long> = runCatching {
        readableDatabase.rawQuery(
            "SELECT video_id, position_ms FROM history WHERE platform = ? AND position_ms > 3000",
            arrayOf(platform.storageValue)
        ).use { c ->
            buildMap {
                while (c.moveToNext()) put(c.getString(0), c.getLong(1))
            }
        }
    }.getOrDefault(emptyMap())

    fun getHistory(platform: VideoPlatform, limit: Int = 80): List<VideoItem> = runCatching {
        readableDatabase.rawQuery(
            """
            SELECT video_id, title, channel_name, channel_id, thumbnail_url, duration_text, duration_sec, position_ms
            FROM history WHERE platform = ? ORDER BY watched_at DESC LIMIT ?
            """.trimIndent(),
            arrayOf(platform.storageValue, limit.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        VideoItem(
                            id = c.getString(0),
                            platform = platform,
                            title = c.getString(1),
                            channelName = c.getString(2),
                            channelId = c.getString(3),
                            thumbnailUrl = c.getString(4),
                            durationText = c.getString(5),
                            durationSec = c.getLong(6),
                            resumePositionMs = c.getLong(7)
                        )
                    )
                }
            }
        }
    }.getOrDefault(emptyList())

    fun clearHistory(platform: VideoPlatform) {
        runCatching {
            writableDatabase.delete("history", "platform = ?", arrayOf(platform.storageValue))
        }
        bump()
    }

    // --- Watch Later ---

    fun isInWatchLater(platform: VideoPlatform, videoId: String): Boolean {
        if (videoId.isBlank()) return false
        return runCatching {
            readableDatabase.rawQuery(
                "SELECT 1 FROM watch_later WHERE platform = ? AND video_id = ? LIMIT 1",
                arrayOf(platform.storageValue, videoId)
            ).use { it.moveToFirst() }
        }.getOrDefault(false)
    }

    fun toggleWatchLater(item: VideoItem): Boolean {
        if (item.id.isBlank()) return false
        val exists = isInWatchLater(item.platform, item.id)
        runCatching {
            if (exists) {
                writableDatabase.delete(
                    "watch_later",
                    "platform = ? AND video_id = ?",
                    arrayOf(item.platform.storageValue, item.id)
                )
            } else {
                val cv = ContentValues().apply {
                    put("platform", item.platform.storageValue)
                    put("video_id", item.id)
                    put("title", item.title)
                    put("channel_name", item.channelName)
                    put("channel_id", item.channelId)
                    put("thumbnail_url", item.thumbnailUrl)
                    put("duration_text", item.durationText)
                    put("duration_sec", item.durationSec)
                    put("added_at", System.currentTimeMillis())
                }
                writableDatabase.insertWithOnConflict("watch_later", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
        bump()
        return !exists
    }

    fun getWatchLater(platform: VideoPlatform, limit: Int = 80): List<VideoItem> = runCatching {
        readableDatabase.rawQuery(
            """
            SELECT video_id, title, channel_name, channel_id, thumbnail_url, duration_text, duration_sec
            FROM watch_later WHERE platform = ? ORDER BY added_at DESC LIMIT ?
            """.trimIndent(),
            arrayOf(platform.storageValue, limit.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        VideoItem(
                            id = c.getString(0),
                            platform = platform,
                            title = c.getString(1),
                            channelName = c.getString(2),
                            channelId = c.getString(3),
                            thumbnailUrl = c.getString(4),
                            durationText = c.getString(5),
                            durationSec = c.getLong(6)
                        )
                    )
                }
            }
        }
    }.getOrDefault(emptyList())

    // --- Local Playlists ---

    fun createPlaylist(platform: VideoPlatform, name: String): Long {
        val clean = name.trim()
        if (clean.isEmpty()) return -1L
        val id = runCatching {
            val cv = ContentValues().apply {
                put("platform", platform.storageValue)
                put("name", clean)
                put("created_at", System.currentTimeMillis())
            }
            writableDatabase.insert("playlists", null, cv)
        }.getOrDefault(-1L)
        bump()
        return id
    }

    fun deletePlaylist(playlistId: Long) {
        runCatching {
            writableDatabase.delete("playlist_items", "playlist_id = ?", arrayOf(playlistId.toString()))
            writableDatabase.delete("playlists", "id = ?", arrayOf(playlistId.toString()))
        }
        bump()
    }

    fun getPlaylists(platform: VideoPlatform): List<PlaylistItem> = runCatching {
        readableDatabase.rawQuery(
            """
            SELECT p.id, p.name, COUNT(pi.video_id)
            FROM playlists p
            LEFT JOIN playlist_items pi ON p.id = pi.playlist_id
            WHERE p.platform = ?
            GROUP BY p.id
            ORDER BY p.created_at DESC
            """.trimIndent(),
            arrayOf(platform.storageValue)
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(PlaylistItem(id = c.getLong(0), platform = platform, name = c.getString(1), videoCount = c.getInt(2)))
                }
            }
        }
    }.getOrDefault(emptyList())

    fun addVideoToPlaylist(playlistId: Long, item: VideoItem) {
        if (playlistId <= 0L || item.id.isBlank()) return
        runCatching {
            val cv = ContentValues().apply {
                put("playlist_id", playlistId)
                put("platform", item.platform.storageValue)
                put("video_id", item.id)
                put("title", item.title)
                put("channel_name", item.channelName)
                put("channel_id", item.channelId)
                put("thumbnail_url", item.thumbnailUrl)
                put("duration_text", item.durationText)
                put("duration_sec", item.durationSec)
                put("added_at", System.currentTimeMillis())
            }
            writableDatabase.insertWithOnConflict("playlist_items", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
        bump()
    }

    fun removeVideoFromPlaylist(playlistId: Long, platform: VideoPlatform, videoId: String) {
        runCatching {
            writableDatabase.delete(
                "playlist_items",
                "playlist_id = ? AND platform = ? AND video_id = ?",
                arrayOf(playlistId.toString(), platform.storageValue, videoId)
            )
        }
        bump()
    }

    fun getPlaylistVideos(playlistId: Long): List<VideoItem> = runCatching {
        readableDatabase.rawQuery(
            """
            SELECT platform, video_id, title, channel_name, channel_id, thumbnail_url, duration_text, duration_sec
            FROM playlist_items WHERE playlist_id = ? ORDER BY added_at DESC
            """.trimIndent(),
            arrayOf(playlistId.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        VideoItem(
                            platform = VideoPlatform.fromStorage(c.getString(0)),
                            id = c.getString(1),
                            title = c.getString(2),
                            channelName = c.getString(3),
                            channelId = c.getString(4),
                            thumbnailUrl = c.getString(5),
                            durationText = c.getString(6),
                            durationSec = c.getLong(7)
                        )
                    )
                }
            }
        }
    }.getOrDefault(emptyList())

    // --- Hidden / "Not interested" ---

    fun hideVideo(platform: VideoPlatform, videoId: String) {
        if (videoId.isBlank()) return
        runCatching {
            val cv = ContentValues().apply {
                put("platform", platform.storageValue)
                put("video_id", videoId)
                put("hidden_at", System.currentTimeMillis())
            }
            writableDatabase.insertWithOnConflict("hidden_videos", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
        bump()
    }

    fun getHiddenVideoIds(platform: VideoPlatform): Set<String> = runCatching {
        readableDatabase.rawQuery(
            "SELECT video_id FROM hidden_videos WHERE platform = ?",
            arrayOf(platform.storageValue)
        ).use { c ->
            buildSet {
                while (c.moveToNext()) add(c.getString(0))
            }
        }
    }.getOrDefault(emptySet())

    // --- Search History ---

    fun recordSearch(platform: VideoPlatform, query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        runCatching {
            val cv = ContentValues().apply {
                put("platform", platform.storageValue)
                put("query", clean)
                put("searched_at", System.currentTimeMillis())
            }
            writableDatabase.insertWithOnConflict("search_history", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
        bump()
    }

    fun removeSearchHistoryItem(platform: VideoPlatform, query: String) {
        runCatching {
            writableDatabase.delete(
                "search_history",
                "platform = ? AND query = ?",
                arrayOf(platform.storageValue, query)
            )
        }
        bump()
    }

    fun getSearchHistory(platform: VideoPlatform, limit: Int = 15): List<String> = runCatching {
        readableDatabase.rawQuery(
            "SELECT query FROM search_history WHERE platform = ? ORDER BY searched_at DESC LIMIT ?",
            arrayOf(platform.storageValue, limit.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(c.getString(0))
            }
        }
    }.getOrDefault(emptyList())

    fun clearSearchHistory(platform: VideoPlatform) {
        runCatching {
            writableDatabase.delete("search_history", "platform = ?", arrayOf(platform.storageValue))
        }
        bump()
    }

    // --- Export / Import ---

    fun exportLibraryJson(): String {
        val root = JSONObject().put("version", 2).put("exportedAt", System.currentTimeMillis())
        val subsArr = JSONArray()
        VideoPlatform.entries.forEach { p ->
            getSubscriptions(p).forEach { ch ->
                subsArr.put(
                    JSONObject()
                        .put("platform", p.storageValue)
                        .put("channelId", ch.id)
                        .put("name", ch.name)
                        .put("avatarUrl", ch.avatarUrl)
                )
            }
        }
        root.put("subscriptions", subsArr)

        val wlArr = JSONArray()
        VideoPlatform.entries.forEach { p ->
            getWatchLater(p, 500).forEach { v ->
                wlArr.put(videoToJson(v))
            }
        }
        root.put("watchLater", wlArr)

        val histArr = JSONArray()
        VideoPlatform.entries.forEach { p ->
            getHistory(p, 300).forEach { v ->
                histArr.put(videoToJson(v).put("positionMs", v.resumePositionMs))
            }
        }
        root.put("history", histArr)
        return root.toString(2)
    }

    fun importLibraryJson(raw: String): Int {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return 0
        // Auto-detect Google Takeout CSV subscriptions
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            return importGoogleTakeoutSubscriptions(trimmed)
        }
        // Check if JSON is Google Takeout NewPipe/YT subscriptions array
        if (trimmed.startsWith("[")) {
            return importGoogleTakeoutSubscriptions(trimmed)
        }
        var imported = 0
        runCatching {
            val root = JSONObject(trimmed)
            root.optJSONArray("subscriptions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val p = VideoPlatform.fromStorage(o.optString("platform"))
                    val id = o.optString("channelId")
                    if (id.isNotBlank()) {
                        upsertSubscription(ChannelRef(id, p, o.optString("name"), o.optString("avatarUrl")))
                        imported++
                    }
                }
            }
            root.optJSONArray("watchLater")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = jsonToVideo(arr.optJSONObject(i) ?: continue) ?: continue
                    if (!isInWatchLater(v.platform, v.id)) {
                        toggleWatchLater(v)
                        imported++
                    }
                }
            }
            root.optJSONArray("history")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val v = jsonToVideo(o) ?: continue
                    recordHistory(v, o.optLong("positionMs", 0L))
                    imported++
                }
            }
        }
        return imported
    }

    /** Imports YouTube subscriptions from Google Takeout CSV (`Channel ID,Channel URL,Channel title`) or JSON. */
    fun importGoogleTakeoutSubscriptions(raw: String): Int {
        var count = 0
        val trimmed = raw.trim()
        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            runCatching {
                val arr = if (trimmed.startsWith("[")) JSONArray(trimmed)
                else JSONObject(trimmed).optJSONArray("subscriptions") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("channelId")
                        .ifBlank { extractChannelIdFromUrl(o.optString("url")) }
                        .ifBlank { o.optJSONObject("snippet")?.optJSONObject("resourceId")?.optString("channelId").orEmpty() }
                    val name = o.optString("name")
                        .ifBlank { o.optJSONObject("snippet")?.optString("title").orEmpty() }
                        .ifBlank { id }
                    if (id.startsWith("UC")) {
                        upsertSubscription(ChannelRef(id, VideoPlatform.YOUTUBE, name))
                        count++
                    }
                }
            }
            return count
        }

        trimmed.lineSequence().forEach { line ->
            val clean = line.trim()
            if (clean.isEmpty() || clean.startsWith("Channel Id", true) || clean.startsWith("ID канала", true)) return@forEach
            val parts = clean.split(',').map { it.trim().trim('"') }
            val id = parts.firstOrNull { it.startsWith("UC") && it.length >= 20 } ?: return@forEach
            val title = parts.lastOrNull { it.isNotBlank() && it != id && !it.startsWith("http") } ?: id
            upsertSubscription(ChannelRef(id, VideoPlatform.YOUTUBE, title))
            count++
        }
        return count
    }

    private fun videoToJson(v: VideoItem): JSONObject = JSONObject()
        .put("platform", v.platform.storageValue)
        .put("id", v.id)
        .put("title", v.title)
        .put("channelName", v.channelName)
        .put("channelId", v.channelId)
        .put("thumbnailUrl", v.thumbnailUrl)
        .put("durationText", v.durationText)
        .put("durationSec", v.durationSec)

    private fun jsonToVideo(o: JSONObject): VideoItem? {
        val id = o.optString("id")
        if (id.isBlank()) return null
        return VideoItem(
            platform = VideoPlatform.fromStorage(o.optString("platform")),
            id = id,
            title = o.optString("title").ifBlank { id },
            channelName = o.optString("channelName"),
            channelId = o.optString("channelId"),
            thumbnailUrl = o.optString("thumbnailUrl"),
            durationText = o.optString("durationText"),
            durationSec = o.optLong("durationSec", 0L)
        )
    }

    private companion object {
        const val DB_NAME = "forktube_library.db"
        const val DB_VERSION = 2
    }
}
