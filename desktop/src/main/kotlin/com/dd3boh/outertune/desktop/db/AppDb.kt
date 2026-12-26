package com.dd3boh.outertune.desktop.db

import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Phase 4 persistence — plain SQLite via JDBC (identical on macOS/Windows/Linux).
 * Stores: play history, search history, and the last queue+position for session resume.
 *
 * All access is @Synchronized — sqlite-jdbc connections don't tolerate concurrent use.
 */
object AppDb {
    private var conn: Connection? = null

    data class HistoryEntry(
        val videoId: String,
        val title: String,
        val artist: String?,
        val thumbnail: String?,
        val playedAt: Long,
    )

    data class SavedQueue(
        val queueJson: String,
        val index: Int,
        val positionSec: Double,
        val durationSec: Double,
    )

    @Synchronized
    fun init() {
        if (conn != null) return
        val dir = File(System.getProperty("user.home"), ".outertune")
        DataFolder.lock(dir)
        val c = DriverManager.getConnection("jdbc:sqlite:${File(dir, "outertune.db").absolutePath}")
        DataFolder.wipeOldData(c)
        c.createStatement().use { st ->
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS play_history(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    video_id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    artist TEXT,
                    thumbnail TEXT,
                    played_at INTEGER NOT NULL
                )"""
            )
            st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_play_time ON play_history(played_at)")
            // the first time, start the log off with what the short history remembers (no lengths)
            var hadListens = false
            st.executeQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='listens'").use { hadListens = it.next() }
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS listens(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    video_id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    artist TEXT,
                    thumbnail TEXT,
                    started_at INTEGER NOT NULL,
                    seconds REAL NOT NULL
                )"""
            )
            if (!hadListens) st.executeUpdate(
                "INSERT INTO listens(video_id, title, artist, thumbnail, started_at, seconds) " +
                    "SELECT video_id, title, artist, thumbnail, played_at, 0 FROM play_history"
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS search_history(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    query TEXT NOT NULL UNIQUE,
                    searched_at INTEGER NOT NULL
                )"""
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS queue_state(
                    id INTEGER PRIMARY KEY CHECK (id = 1),
                    queue_json TEXT NOT NULL,
                    track_index INTEGER NOT NULL,
                    position_sec REAL NOT NULL,
                    duration_sec REAL NOT NULL,
                    updated_at INTEGER NOT NULL
                )"""
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS settings(
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                )"""
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS downloads(
                    video_id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    artist TEXT,
                    thumbnail TEXT,
                    file_path TEXT NOT NULL,
                    downloaded_at INTEGER NOT NULL
                )"""
            )
            // One-time rename: user-created collections are PLAYLISTS, not
            // albums. Keeps any data from the brief "user_albums" era.
            var legacyNames = false
            st.executeQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='user_albums'").use { rs ->
                legacyNames = rs.next()
            }
            if (legacyNames) runCatching {
                st.executeUpdate("ALTER TABLE user_albums RENAME TO user_playlists")
                st.executeUpdate("ALTER TABLE user_album_tracks RENAME TO user_playlist_tracks")
                st.executeUpdate("ALTER TABLE user_playlist_tracks RENAME COLUMN album_id TO playlist_id")
            }
            // song lengths, so a playlist's total time needs YouTube only once per song
            st.executeUpdate(
                "CREATE TABLE IF NOT EXISTS song_duration(video_id TEXT PRIMARY KEY, seconds INTEGER NOT NULL)"
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS user_playlists(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    remote_id TEXT,
                    created_at INTEGER NOT NULL
                )"""
            )
            st.executeUpdate(
                """CREATE TABLE IF NOT EXISTS user_playlist_tracks(
                    playlist_id INTEGER NOT NULL,
                    video_id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    artist TEXT,
                    thumbnail TEXT,
                    position INTEGER NOT NULL,
                    added_at INTEGER NOT NULL,
                    PRIMARY KEY (playlist_id, video_id)
                )"""
            )
        }
        conn = c
    }

    // ---- listening log (for stats and Recap; never trimmed) ----
    @Synchronized
    fun addListen(track: com.dd3boh.outertune.desktop.playback.DesktopPlayer.Track, seconds: Double): Long {
        val c = conn ?: error("database not open")
        c.prepareStatement(
            "INSERT INTO listens(video_id, title, artist, thumbnail, started_at, seconds) VALUES(?,?,?,?,?,?)"
        ).use { st ->
            st.setString(1, track.videoId)
            st.setString(2, track.title)
            st.setString(3, track.artist)
            st.setString(4, track.thumbnail)
            st.setLong(5, System.currentTimeMillis() - (seconds * 1000).toLong())
            st.setDouble(6, seconds)
            st.executeUpdate()
        }
        return c.createStatement().use { st -> st.executeQuery("SELECT last_insert_rowid()").use { it.next(); it.getLong(1) } }
    }

    @Synchronized
    fun updateListen(id: Long, seconds: Double) {
        val c = conn ?: return
        c.prepareStatement("UPDATE listens SET seconds = ? WHERE id = ?").use { st ->
            st.setDouble(1, seconds)
            st.setLong(2, id)
            st.executeUpdate()
        }
    }

    @Synchronized
    fun allListens(): List<com.dd3boh.outertune.desktop.stats.Listen> {
        val c = conn ?: return emptyList()
        val out = mutableListOf<com.dd3boh.outertune.desktop.stats.Listen>()
        c.createStatement().use { st ->
            st.executeQuery("SELECT video_id, title, artist, thumbnail, started_at, seconds FROM listens").use { rs ->
                while (rs.next()) {
                    out += com.dd3boh.outertune.desktop.stats.Listen(
                        com.dd3boh.outertune.desktop.playback.DesktopPlayer.Track(
                            rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)
                        ),
                        rs.getLong(5), rs.getDouble(6),
                    )
                }
            }
        }
        return out
    }

    @Synchronized
    fun addPlayHistory(videoId: String, title: String, artist: String?, thumbnail: String?) {
        val c = conn ?: return
        c.prepareStatement("INSERT INTO play_history(video_id, title, artist, thumbnail, played_at) VALUES(?,?,?,?,?)").use { st ->
            st.setString(1, videoId)
            st.setString(2, title)
            st.setString(3, artist)
            st.setString(4, thumbnail)
            st.setLong(5, System.currentTimeMillis())
            st.executeUpdate()
        }
        // keep the table bounded
        c.createStatement().use { st ->
            st.executeUpdate("DELETE FROM play_history WHERE id NOT IN (SELECT id FROM play_history ORDER BY played_at DESC LIMIT 300)")
        }
    }

    /** Recently played, newest first, deduped by video. */
    @Synchronized
    fun recentPlays(limit: Int = 12): List<HistoryEntry> {
        val c = conn ?: return emptyList()
        val out = mutableListOf<HistoryEntry>()
        c.prepareStatement(
            "SELECT video_id, title, artist, thumbnail, MAX(played_at) FROM play_history " +
                "GROUP BY video_id ORDER BY MAX(played_at) DESC LIMIT ?"
        ).use { st ->
            st.setInt(1, limit)
            st.executeQuery().use { rs ->
                while (rs.next()) {
                    out += HistoryEntry(
                        videoId = rs.getString(1),
                        title = rs.getString(2),
                        artist = rs.getString(3),
                        thumbnail = rs.getString(4),
                        playedAt = rs.getLong(5),
                    )
                }
            }
        }
        return out
    }

    /** Most played first (needs at least two plays). */
    @Synchronized
    fun mostPlayed(limit: Int = 20): List<HistoryEntry> {
        val c = conn ?: return emptyList()
        val out = mutableListOf<HistoryEntry>()
        c.prepareStatement(
            "SELECT video_id, title, artist, thumbnail, MAX(played_at) FROM play_history " +
                "GROUP BY video_id HAVING COUNT(*) > 1 ORDER BY COUNT(*) DESC, MAX(played_at) DESC LIMIT ?"
        ).use { st ->
            st.setInt(1, limit)
            st.executeQuery().use { rs ->
                while (rs.next()) {
                    out += HistoryEntry(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5))
                }
            }
        }
        return out
    }

    @Synchronized
    fun addSearch(query: String) {
        val c = conn ?: return
        c.prepareStatement("INSERT OR REPLACE INTO search_history(query, searched_at) VALUES(?,?)").use { st ->
            st.setString(1, query)
            st.setLong(2, System.currentTimeMillis())
            st.executeUpdate()
        }
        c.createStatement().use { st ->
            st.executeUpdate("DELETE FROM search_history WHERE query NOT IN (SELECT query FROM search_history ORDER BY searched_at DESC LIMIT 50)")
        }
    }

    @Synchronized
    fun recentSearches(limit: Int = 12): List<String> {
        val c = conn ?: return emptyList()
        val out = mutableListOf<String>()
        c.prepareStatement("SELECT query FROM search_history ORDER BY searched_at DESC LIMIT ?").use { st ->
            st.setInt(1, limit)
            st.executeQuery().use { rs -> while (rs.next()) out += rs.getString(1) }
        }
        return out
    }

    @Synchronized
    fun saveQueueState(queueJson: String, index: Int, positionSec: Double, durationSec: Double) {
        val c = conn ?: return
        c.prepareStatement(
            "INSERT OR REPLACE INTO queue_state(id, queue_json, track_index, position_sec, duration_sec, updated_at) " +
                "VALUES(1,?,?,?,?,?)"
        ).use { st ->
            st.setString(1, queueJson)
            st.setInt(2, index)
            st.setDouble(3, positionSec)
            st.setDouble(4, durationSec)
            st.setLong(5, System.currentTimeMillis())
            st.executeUpdate()
        }
    }

    @Synchronized
    fun loadQueueState(): SavedQueue? {
        val c = conn ?: return null
        c.createStatement().use { st ->
            st.executeQuery("SELECT queue_json, track_index, position_sec, duration_sec FROM queue_state WHERE id = 1").use { rs ->
                if (rs.next()) {
                    return SavedQueue(
                        queueJson = rs.getString(1),
                        index = rs.getInt(2),
                        positionSec = rs.getDouble(3),
                        durationSec = rs.getDouble(4),
                    )
                }
            }
        }
        return null
    }

    // ---- song lengths ----

    @Synchronized
    fun durations(ids: Collection<String>): Map<String, Int> {
        val c = conn ?: return emptyMap()
        val found = HashMap<String, Int>()
        ids.chunked(500).forEach { chunk ->
            c.prepareStatement(
                "SELECT video_id, seconds FROM song_duration WHERE video_id IN (${chunk.joinToString(",") { "?" }})"
            ).use { st ->
                chunk.forEachIndexed { i, id -> st.setString(i + 1, id) }
                st.executeQuery().use { rs -> while (rs.next()) found[rs.getString(1)] = rs.getInt(2) }
            }
        }
        return found
    }

    @Synchronized
    fun putDurations(lengths: Map<String, Int>) {
        val c = conn ?: return
        c.prepareStatement("INSERT OR REPLACE INTO song_duration(video_id, seconds) VALUES(?,?)").use { st ->
            lengths.forEach { (id, seconds) ->
                st.setString(1, id)
                st.setInt(2, seconds)
                st.addBatch()
            }
            st.executeBatch()
        }
    }

    // ---- settings (key/value) — Phase: login + personalization ----

    @Synchronized
    fun putSetting(key: String, value: String) {
        val c = conn ?: return
        c.prepareStatement("INSERT OR REPLACE INTO settings(key, value) VALUES(?,?)").use { st ->
            st.setString(1, key)
            st.setString(2, value)
            st.executeUpdate()
        }
    }

    @Synchronized
    fun getSetting(key: String): String? {
        val c = conn ?: return null
        c.prepareStatement("SELECT value FROM settings WHERE key = ?").use { st ->
            st.setString(1, key)
            st.executeQuery().use { rs -> if (rs.next()) return rs.getString(1) }
        }
        return null
    }

    // ---- downloads ----

    data class DownloadEntry(
        val videoId: String,
        val title: String,
        val artist: String?,
        val thumbnail: String?,
        val filePath: String,
        val downloadedAt: Long,
    )

    @Synchronized
    fun upsertDownload(e: DownloadEntry) {
        val c = conn ?: return
        c.prepareStatement(
            "INSERT OR REPLACE INTO downloads(video_id, title, artist, thumbnail, file_path, downloaded_at) VALUES(?,?,?,?,?,?)"
        ).use { st ->
            st.setString(1, e.videoId)
            st.setString(2, e.title)
            st.setString(3, e.artist)
            st.setString(4, e.thumbnail)
            st.setString(5, e.filePath)
            st.setLong(6, e.downloadedAt)
            st.executeUpdate()
        }
    }

    @Synchronized
    fun deleteDownload(videoId: String) {
        val c = conn ?: return
        c.prepareStatement("DELETE FROM downloads WHERE video_id = ?").use { st ->
            st.setString(1, videoId)
            st.executeUpdate()
        }
    }

    @Synchronized
    fun allDownloads(): List<DownloadEntry> {
        val c = conn ?: return emptyList()
        val out = mutableListOf<DownloadEntry>()
        c.createStatement().use { st ->
            st.executeQuery("SELECT video_id, title, artist, thumbnail, file_path, downloaded_at FROM downloads ORDER BY downloaded_at DESC").use { rs ->
                while (rs.next()) {
                    out += DownloadEntry(
                        videoId = rs.getString(1),
                        title = rs.getString(2),
                        artist = rs.getString(3),
                        thumbnail = rs.getString(4),
                        filePath = rs.getString(5),
                        downloadedAt = rs.getLong(6),
                    )
                }
            }
        }
        return out
    }

    // ---- user playlists (Library redesign) ----

    data class UserPlaylist(
        val id: Long,
        val name: String,
        val remoteId: String?,
        val createdAt: Long,
        val trackCount: Int,
    )

    data class PlaylistTrack(
        val videoId: String,
        val title: String,
        val artist: String?,
        val thumbnail: String?,
        val position: Int,
        val addedAt: Long,
    )

    @Synchronized
    fun createPlaylist(name: String): Long {
        val c = conn ?: return -1L
        c.prepareStatement("INSERT INTO user_playlists(name, remote_id, created_at) VALUES(?, NULL, ?)").use { st ->
            st.setString(1, name)
            st.setLong(2, System.currentTimeMillis())
            st.executeUpdate()
        }
        c.createStatement().use { st ->
            st.executeQuery("SELECT last_insert_rowid()").use { rs -> if (rs.next()) return rs.getLong(1) }
        }
        return -1L
    }

    @Synchronized
    fun deletePlaylist(playlistId: Long) {
        val c = conn ?: return
        c.prepareStatement("DELETE FROM user_playlist_tracks WHERE playlist_id = ?").use { st ->
            st.setLong(1, playlistId)
            st.executeUpdate()
        }
        c.prepareStatement("DELETE FROM user_playlists WHERE id = ?").use { st ->
            st.setLong(1, playlistId)
            st.executeUpdate()
        }
    }

    @Synchronized
    fun listPlaylists(): List<UserPlaylist> {
        val c = conn ?: return emptyList()
        val out = mutableListOf<UserPlaylist>()
        c.createStatement().use { st ->
            st.executeQuery(
                "SELECT a.id, a.name, a.remote_id, a.created_at, COUNT(t.video_id) FROM user_playlists a " +
                    "LEFT JOIN user_playlist_tracks t ON t.playlist_id = a.id GROUP BY a.id ORDER BY a.created_at DESC"
            ).use { rs ->
                while (rs.next()) {
                    out += UserPlaylist(
                        id = rs.getLong(1),
                        name = rs.getString(2),
                        remoteId = rs.getString(3),
                        createdAt = rs.getLong(4),
                        trackCount = rs.getInt(5),
                    )
                }
            }
        }
        return out
    }

    @Synchronized
    fun addTrackToPlaylist(playlistId: Long, videoId: String, title: String, artist: String?, thumbnail: String?) {
        val c = conn ?: return
        c.prepareStatement(
            "INSERT OR IGNORE INTO user_playlist_tracks(playlist_id, video_id, title, artist, thumbnail, position, added_at) " +
                "VALUES(?,?,?,?,?, (SELECT COALESCE(MAX(position), 0) + 1 FROM user_playlist_tracks WHERE playlist_id = ?), ?)"
        ).use { st ->
            st.setLong(1, playlistId)
            st.setString(2, videoId)
            st.setString(3, title)
            st.setString(4, artist)
            st.setString(5, thumbnail)
            st.setLong(6, playlistId)
            st.setLong(7, System.currentTimeMillis())
            st.executeUpdate()
        }
    }

    /** Saves the songs' new order (as dragged in the app). */
    @Synchronized
    fun setPlaylistOrder(playlistId: Long, videoIds: List<String>) {
        val c = conn ?: return
        // one save for the whole list instead of one per song
        c.autoCommit = false
        try {
            c.prepareStatement("UPDATE user_playlist_tracks SET position = ? WHERE playlist_id = ? AND video_id = ?").use { st ->
                videoIds.forEachIndexed { i, videoId ->
                    st.setInt(1, i + 1)
                    st.setLong(2, playlistId)
                    st.setString(3, videoId)
                    st.addBatch()
                }
                st.executeBatch()
            }
            c.commit()
        } catch (t: Throwable) {
            runCatching { c.rollback() }
            throw t
        } finally {
            c.autoCommit = true
        }
    }

    @Synchronized
    fun removeTrackFromPlaylist(playlistId: Long, videoId: String) {
        val c = conn ?: return
        c.prepareStatement("DELETE FROM user_playlist_tracks WHERE playlist_id = ? AND video_id = ?").use { st ->
            st.setLong(1, playlistId)
            st.setString(2, videoId)
            st.executeUpdate()
        }
    }

    @Synchronized
    fun playlistTracks(playlistId: Long): List<PlaylistTrack> {
        val c = conn ?: return emptyList()
        val out = mutableListOf<PlaylistTrack>()
        c.prepareStatement("SELECT video_id, title, artist, thumbnail, position, added_at FROM user_playlist_tracks WHERE playlist_id = ? ORDER BY position ASC").use { st ->
            st.setLong(1, playlistId)
            st.executeQuery().use { rs ->
                while (rs.next()) {
                    out += PlaylistTrack(
                        videoId = rs.getString(1),
                        title = rs.getString(2),
                        artist = rs.getString(3),
                        thumbnail = rs.getString(4),
                        position = rs.getInt(5),
                        addedAt = rs.getLong(6),
                    )
                }
            }
        }
        return out
    }
}
