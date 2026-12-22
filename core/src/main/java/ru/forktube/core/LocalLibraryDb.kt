package ru.forktube.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight local SQLite library (no KSP/annotation-processor overhead):
 * - Subscriptions (YouTube & RuTube channels)
 * - Watch history with playback resume position
 * - Watch later queue
 * - Search history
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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Future migrations go here without losing user data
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

    fun toggleSubscription(channel: ChannelRef): Boolean {
        if (channel.id.isBlank()) return false
        val currently = isSubscribed(channel.platform, channel.id)
        runCatching {
            if (currently) {
                writableDatabase.delete(
                    "subscriptions",
                    "platform = ? AND channel_id = ?",
                    arrayOf(channel.platform.storageValue, channel.id)
                )
            } else {
                val cv = ContentValues().apply {
                    put("platform", channel.platform.storageValue)
                    put("channel_id", channel.id)
                    put("name", channel.name.ifBlank { channel.id })
                    put("avatar_url", channel.avatarUrl)
                    put("added_at", System.currentTimeMillis())
                }
                writableDatabase.insertWithOnConflict("subscriptions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
        bump()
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

    fun getSearchHistory(platform: VideoPlatform, limit: Int = 12): List<String> = runCatching {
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

    private companion object {
        const val DB_NAME = "forktube_library.db"
        const val DB_VERSION = 1
    }
}
