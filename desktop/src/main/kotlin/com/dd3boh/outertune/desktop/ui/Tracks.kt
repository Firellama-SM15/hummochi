package com.dd3boh.outertune.desktop.ui

import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.zionhuang.innertube.models.SongItem

/** Convert innertube songs to player tracks. */
fun SongItem.toTrack() = DesktopPlayer.Track(
    videoId = id,
    title = title,
    artist = artists.orEmpty().joinToString(", ") { it.name },
    thumbnail = thumbnail,
)

fun List<SongItem>.toTracks() = map { it.toTrack() }
