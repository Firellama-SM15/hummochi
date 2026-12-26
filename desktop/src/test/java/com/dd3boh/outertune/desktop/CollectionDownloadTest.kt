package com.dd3boh.outertune.desktop

import com.dd3boh.outertune.desktop.download.DownloadManager
import com.dd3boh.outertune.desktop.download.DownloadManager.State
import com.dd3boh.outertune.desktop.download.collectionProgress
import com.dd3boh.outertune.desktop.playback.DesktopPlayer.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectionDownloadTest {
    private fun track(id: String) = Track(id, "t$id", "a", null)
    private fun task(id: String, s: State) = DownloadManager.Task(id, "t$id", "a", null, s)

    @Test
    fun countsEachKindOfSong() {
        val tracks = listOf("a", "b", "c", "d", "e").map(::track)
        val tasks = mapOf("a" to task("a", State.DONE), "b" to task("b", State.DONE), "c" to task("c", State.DOWNLOADING), "d" to task("d", State.FAILED))
        val p = collectionProgress(tracks, tasks)
        assertEquals(5, p.total)
        assertEquals(2, p.done)
        assertEquals(1, p.downloading)
        assertEquals(1, p.failed)
        assertEquals(1, p.untouched)
        assertTrue(p.busy)
        assertFalse(p.finished)
    }

    @Test
    fun filesAlreadyOnThisMacAndRepeatsAreLeftOut() {
        val tracks = listOf(track("a"), track("a"), track("local:/Music/x.mp3"))
        val p = collectionProgress(tracks, mapOf("a" to task("a", State.DONE)))
        assertEquals(1, p.total)
        assertTrue(p.finished)
    }

    @Test
    fun anEmptyListIsNeverFinished() {
        assertFalse(collectionProgress(emptyList(), emptyMap()).finished)
    }
}
