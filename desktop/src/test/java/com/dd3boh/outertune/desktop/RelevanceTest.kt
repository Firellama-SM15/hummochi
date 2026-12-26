package com.dd3boh.outertune.desktop

import com.dd3boh.outertune.desktop.search.Relevance
import com.zionhuang.innertube.models.Album
import com.zionhuang.innertube.models.Artist
import com.zionhuang.innertube.models.ArtistItem
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.models.YTItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RelevanceTest {
    private fun song(id: String, title: String, vararg artists: String, album: String? = null) = SongItem(
        id = id, title = title, artists = artists.map { Artist(it, null) },
        album = album?.let { Album(it, "x") }, thumbnail = ""
    )

    private fun artist(name: String) = ArtistItem(
        id = name, title = name, thumbnail = null, shuffleEndpoint = null, radioEndpoint = null
    )

    @Test
    fun theSongYouTypedBeatsOtherSongsByTheSameArtist() {
        // the order YouTube gave a signed-in account for "dynamite bts"
        val results = listOf(
            song("1", "Your eyes tell", "BTS"),
            song("2", "We On", "BTS"),
            song("3", "Stay", "BTS"),
            song("4", "Dynamite (BTS Cover)", "Karaoke Band"),
            song("5", "Dynamite", "BTS"),
            song("6", "Butter", "BTS"),
        )
        val ranked = Relevance.rank(results, "dynamite bts").map { it.id }
        assertEquals("5", ranked[0]) // the real one
        assertEquals("4", ranked[1]) // the cover has both words, but in a longer title
        // everything else keeps YouTube's order
        assertEquals(listOf("1", "2", "3", "6"), ranked.drop(2))
    }

    @Test
    fun aCoverWithTheArtistInItsTitleDoesNotBeatTheRealSong() {
        val results = listOf(
            song("m", "Dynamite (BTS)", "Alpha Wave Music Box"),
            song("r", "Dynamite", "BTS"),
        )
        assertEquals("r", Relevance.rank(results, "dynamite bts").first().id)
        assertEquals("r", (Relevance.topResult(results.map { it to 0.0 }, "dynamite bts") as SongItem).id)
    }

    @Test
    fun theTopResultHasEveryWordYouTyped() {
        val songs = listOf(song("1", "Your eyes tell", "BTS"), song("5", "Dynamite", "BTS"))
        val artists = listOf(artist("BTS"))
        val top = Relevance.topResult(
            songs.map { it to 0.0 } + artists.map { it to 0.5 }, "dynamite bts"
        )
        assertEquals("5", (top as SongItem).id) // the artist has only one of the two words
    }

    @Test
    fun anArtistNameGivesTheArtist() {
        val candidates: List<Pair<YTItem, Double>> = listOf(
            song("1", "BTS Cypher Pt. 1", "BTS") to 0.0,
            song("2", "Butter", "BTS") to 0.0,
            artist("BTS") to 0.5,
        )
        assertEquals("BTS", (Relevance.topResult(candidates, "bts") as ArtistItem).title)
    }

    @Test
    fun noTopResultWhenNothingContainsEverythingYouTyped() {
        val candidates: List<Pair<YTItem, Double>> = listOf(song("1", "Stay", "BTS") to 0.0)
        assertNull(Relevance.topResult(candidates, "dynamite bts"))
    }

    @Test
    fun halfTypedWordsAccentsAndOtherScriptsMatch() {
        assertTrue(Relevance.complete(song("1", "Dynamite", "BTS"), "dynam"))
        assertTrue(Relevance.complete(song("1", "Halo", "Beyonc\u00e9"), "beyonce halo"))
        assertTrue(Relevance.complete(artist("\ubc29\ud0c4\uc18c\ub144\ub2e8"), "\ubc29\ud0c4\uc18c\ub144\ub2e8"))
        assertTrue(!Relevance.complete(song("1", "Stay", "BTS"), "dynamite"))
    }

    @Test
    fun anEmptyQueryChangesNothing() {
        val items = listOf(song("a", "x", "y"), song("b", "z", "w"))
        assertEquals(listOf("a", "b"), Relevance.rank(items, "  ").map { it.id })
    }
}
