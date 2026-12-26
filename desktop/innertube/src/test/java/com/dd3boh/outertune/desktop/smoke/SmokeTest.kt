package com.dd3boh.outertune.desktop.smoke

import com.zionhuang.innertube.YouTube
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 2 smoke test: can a plain desktop JVM talk to YouTube Music?
 * Run: ./gradlew :innertube:test --tests "*SmokeTest*"
 */
class SmokeTest {
    @Test
    fun searchYouTubeMusicFromDesktop() = runBlocking {
        println("[smoke] device locale: gl=${java.util.Locale.getDefault().country} — overriding to US to test region hypothesis")
        YouTube.locale = com.zionhuang.innertube.models.YouTubeLocale(gl = "US", hl = "en-US")
        println("[smoke] searching YouTube Music for 'Daft Punk' ...")
        val result = YouTube.search(
            query = "Daft Punk",
            filter = YouTube.SearchFilter.FILTER_SONG
        )
        result.fold(
            onSuccess = { page ->
                val songs = page.items.filterIsInstance<com.zionhuang.innertube.models.SongItem>()
                println("[smoke] OK — returned ${page.items.size} items (${songs.size} songs):")
                songs.take(5).forEach { s ->
                    println("[smoke]   - ${s.title} (${s.id})")
                }
                assertTrue("search returned zero songs", songs.isNotEmpty())
            },
            onFailure = { e ->
                println("[smoke] FAILED: ${e::class.simpleName}: ${e.message}")
                throw e
            }
        )
        println("[smoke] PHASE2_CONNECTIVITY_PASS")
    }
}
