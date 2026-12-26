package com.dd3boh.outertune.desktop

import com.dd3boh.outertune.desktop.download.DownloadManager
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.playback.MpvEngine
import com.dd3boh.outertune.desktop.playback.insertedNext
import com.dd3boh.outertune.desktop.playback.moved
import com.dd3boh.outertune.desktop.playback.removed
import com.dd3boh.outertune.desktop.stats.ListenRecorder
import org.junit.Assert.assertEquals
import org.junit.Test

/** The app's own rules. Offline: no account, no network, no player, no files. */
class LogicTest {
    private fun track(id: String) = DesktopPlayer.Track(id, id, "Artist", null)

    @Test
    fun queueEditingKeepsTheCurrentSong() {
        val q = listOf("a", "b", "c", "d")
        assertEquals("c", moved(q, 2, 0, 3).let { it.queue[it.index] })
        assertEquals("c", removed(q, 2, 0).let { it.queue[it.index] })
        assertEquals(listOf("a", "b", "c", "x", "d"), insertedNext(q, 2, "x").queue)
    }

    @Test
    fun aListenCountsAfterThirtySecondsAndSeekingAddsNothing() {
        val added = mutableListOf<String>()
        val recorder = ListenRecorder({ t, _ -> added += t.videoId; 1L }, { _, _ -> })
        for (second in 0..29) recorder.onPosition(track("a"), second.toDouble(), 200.0, true)
        recorder.onPosition(track("a"), 150.0, 200.0, true)
        assertEquals(emptyList<String>(), added)
        recorder.onPosition(track("a"), 151.0, 200.0, true)
        assertEquals(listOf("a"), added)
    }

    @Test
    fun helperProgramsAreFoundWhenOpenedFromTheDock() {
        assertEquals("/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin", MpvEngine.toolPath("/usr/bin:/bin"))
    }

    @Test
    fun downloadsNeverShareAFile() {
        assertEquals("A - Love", DownloadManager.downloadName("A", "Love", "id1", listOf("A - Love Story")))
        assertEquals("A - Love [id2]", DownloadManager.downloadName("A", "Love", "id2", listOf("a - love")))
        assertEquals("Unknown - A_B", DownloadManager.downloadName(null, "A/B", "id3", emptyList()))
    }
}
