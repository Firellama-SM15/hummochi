package com.dd3boh.outertune.desktop.search

import com.zionhuang.innertube.models.AlbumItem
import com.zionhuang.innertube.models.ArtistItem
import com.zionhuang.innertube.models.PlaylistItem
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.models.YTItem
import java.text.Normalizer

/**
 * How well a result matches what was typed, so the best match comes first.
 *
 * YouTube orders results its own way, and for a signed-in account that can put the
 * song you typed 9th, behind songs that only share the artist. This looks at the words
 * you typed and where they appear (title, artist, album), nothing else.
 */
object Relevance {
    private val marks = Regex("\\p{M}+")
    private val breaks = Regex("[^\\p{L}\\p{N}]+")

    /** Lower case, no accents, split at anything that isn't a letter or digit. */
    internal fun words(text: String): List<String> =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(marks, "")
            .split(breaks)
            .filter { it.isNotEmpty() }

    private class Fields(val title: List<String>, val others: List<String>, val artistNames: List<List<String>> = emptyList())

    private fun fields(item: YTItem) = when (item) {
        is SongItem -> Fields(words(item.title), item.artists.flatMap { words(it.name) } + words(item.album?.name.orEmpty()), item.artists.map { words(it.name) })
        is AlbumItem -> Fields(words(item.title), item.artists.orEmpty().flatMap { words(it.name) }, item.artists.orEmpty().map { words(it.name) })
        is ArtistItem -> Fields(words(item.title), emptyList())
        is PlaylistItem -> Fields(words(item.title), words(item.author?.name.orEmpty()))
    }

    /** A word counts as a match when it starts with what was typed (half-typed words too). */
    private fun hit(word: String, typed: String) =
        word.startsWith(typed) || (typed.length >= 2 && word.contains(typed))

    /** Is every word you typed somewhere in this result? */
    fun complete(item: YTItem, query: String): Boolean {
        val typed = words(query)
        if (typed.isEmpty()) return false
        val f = fields(item)
        return typed.all { t -> f.title.any { hit(it, t) } || f.others.any { hit(it, t) } }
    }

    fun score(item: YTItem, query: String): Double {
        val typed = words(query)
        if (typed.isEmpty()) return 0.0
        val f = fields(item)
        var s = 0.0
        var inTitle = 0
        var inOthers = 0
        var found = 0
        for (t in typed) {
            val a = f.title.any { hit(it, t) }
            val b = f.others.any { hit(it, t) }
            if (a || b) {
                s += 2
                found++
                if (a) inTitle++ else inOthers++
            }
        }
        if (found == typed.size) s += 3 // everything you typed is in there
        if (inTitle > 0 && inOthers > 0) s += 5 // the usual "song artist" way of typing
        // an artist whose whole name you typed: "dynamite bts" means BTS the artist, not a title with BTS in it
        if (f.artistNames.any { n -> n.isNotEmpty() && n.all { w -> typed.any { hit(w, it) } } }) s += 2
        if (f.title == typed) s += 4 // the title is exactly what you typed
        // among results that have everything you typed, a longer title with words you didn't
        // type (covers, remixes, live versions) comes after the plain one
        if (found == typed.size) s -= 0.5 * minOf(6, f.title.count { w -> typed.none { hit(w, it) } })
        return s
    }

    /** Best matches first; results that score the same keep YouTube's order. */
    fun <T : YTItem> rank(items: List<T>, query: String): List<T> =
        items.withIndex()
            .sortedWith(compareByDescending<IndexedValue<T>> { score(it.value, query) }.thenBy { it.index })
            .map { it.value }

    /**
     * The one result to show first, like YouTube's "Top result": the best match across
     * everything found, as long as it contains every word you typed. [bias] lets a kind
     * of result win or lose ties, such as an artist over a song with the same name.
     */
    fun topResult(candidates: List<Pair<YTItem, Double>>, query: String): YTItem? =
        candidates
            .filter { complete(it.first, query) }
            .maxByOrNull { score(it.first, query) + it.second }
            ?.first
}
