package com.dd3boh.outertune.desktop.download

import com.dd3boh.outertune.desktop.local.isLocalId
import com.dd3boh.outertune.desktop.playback.DesktopPlayer

/** How far "download all" has got for one playlist or album. */
data class CollectionProgress(
    /** Songs that can be downloaded at all (files already on this Mac are left out). */
    val total: Int,
    val done: Int,
    val downloading: Int,
    val failed: Int,
) {
    val untouched: Int get() = total - done - downloading - failed
    val finished: Boolean get() = total > 0 && done == total
    val busy: Boolean get() = downloading > 0
}

fun collectionProgress(tracks: List<DesktopPlayer.Track>, tasks: Map<String, DownloadManager.Task>): CollectionProgress {
    val ids = tracks.filterNot { it.videoId.isLocalId }.map { it.videoId }.distinct()
    var done = 0
    var downloading = 0
    var failed = 0
    for (id in ids) when (tasks[id]?.state) {
        DownloadManager.State.DONE -> done++
        DownloadManager.State.DOWNLOADING -> downloading++
        DownloadManager.State.FAILED -> failed++
        null -> {}
    }
    return CollectionProgress(ids.size, done, downloading, failed)
}

/** Queue every song of the list that is not downloaded or on its way yet (failed ones are tried again). */
fun downloadAll(tracks: List<DesktopPlayer.Track>) {
    tracks.filterNot { it.videoId.isLocalId }.distinctBy { it.videoId }.forEach {
        DownloadManager.download(it.videoId, it.title, it.artist, it.thumbnail)
    }
}

/** Stop the songs of this list that are still waiting or running; finished downloads stay. */
fun cancelDownloads(tracks: List<DesktopPlayer.Track>, tasks: Map<String, DownloadManager.Task>) {
    tracks.map { it.videoId }.distinct()
        .filter { tasks[it]?.state == DownloadManager.State.DOWNLOADING }
        .forEach { DownloadManager.delete(it) }
}
