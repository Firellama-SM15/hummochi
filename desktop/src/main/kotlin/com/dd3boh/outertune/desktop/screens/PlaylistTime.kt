package com.dd3boh.outertune.desktop.screens

import com.dd3boh.outertune.desktop.db.AppDb
import com.dd3boh.outertune.desktop.local.isLocalId
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.zionhuang.innertube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * How long a playlist is, all songs added together. Song lengths are remembered in the
 * database, so a playlist is only looked up on YouTube the first time (and for new songs).
 */
object PlaylistTime {
    class Total(val seconds: Long, val unknown: Int)

    suspend fun total(tracks: List<DesktopPlayer.Track>): Total = withContext(Dispatchers.IO) {
        runCatching { AppDb.init() }
        val ids = tracks.map { it.videoId }.filter { !it.isLocalId }.distinct()
        val known = AppDb.durations(ids).toMutableMap()
        val fresh = mutableMapOf<String, Int>()
        ids.filter { it !in known }.chunked(50).forEach { chunk ->
            YouTube.queue(videoIds = chunk).getOrNull()?.forEach { song ->
                song.duration?.takeIf { it > 0 }?.let { fresh[song.id] = it }
            }
        }
        if (fresh.isNotEmpty()) AppDb.putDurations(fresh)
        known += fresh
        Total(
            seconds = tracks.sumOf { (known[it.videoId] ?: 0).toLong() },
            unknown = tracks.count { known[it.videoId] == null }
        )
    }

    /** "47 min", "2 hr 5 min"; a "+" means some songs' lengths couldn't be found. */
    fun text(total: Total): String? {
        if (total.seconds <= 0) return null
        val minutes = ((total.seconds + 30) / 60).toInt()
        val plus = if (total.unknown > 0) "+" else ""
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "$m$plus min"
            m == 0 -> "$h$plus hr"
            else -> "$h hr $m$plus min"
        }
    }
}
