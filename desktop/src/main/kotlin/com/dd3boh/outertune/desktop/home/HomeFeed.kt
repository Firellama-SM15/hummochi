package com.dd3boh.outertune.desktop.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dd3boh.outertune.desktop.db.AppDb
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.PlaylistItem
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.models.WatchEndpoint
import com.zionhuang.innertube.models.YTItem
import com.zionhuang.innertube.pages.ExplorePage
import com.zionhuang.innertube.pages.HomePage
import com.zionhuang.innertube.pages.MoodAndGenres
import com.zionhuang.innertube.utils.completed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** One titled row on the home page. */
data class Shelf(val title: String, val items: List<YTItem>)

/**
 * What the home page shows, mirroring the Android HomeViewModel. Kept outside the
 * screen so switching tabs doesn't download everything again.
 */
object HomeFeed {

    var chips by mutableStateOf<List<HomePage.Chip>>(emptyList())
        private set
    var chip by mutableStateOf<HomePage.Chip?>(null)
    var mood by mutableStateOf<MoodAndGenres.Item?>(null)
    var local by mutableStateOf<List<Shelf>>(emptyList())
        private set
    var account by mutableStateOf<Shelf?>(null)
        private set
    var online by mutableStateOf<List<Shelf>>(emptyList())
        private set
    var similar by mutableStateOf<List<Shelf>>(emptyList())
        private set
    var explore by mutableStateOf<ExplorePage?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var attempt by mutableStateOf(0)
    var hasMore by mutableStateOf(false)
        private set

    private var next: String? = null
    private var generation = 0

    private var loadedKey: Any? = null

    /** YouTube's calls swallow cancellation, so check after each one. */
    private suspend fun alive() = currentCoroutineContext().ensureActive()

    suspend fun load(signedInAs: String?) {
        val key = listOf(signedInAs, chip?.title, mood?.title, attempt)
        if (key == loadedKey) {
            refreshLocal()
            return
        }
        loadedKey = null
        val gen = ++generation
        next = null
        hasMore = false
        loading = true
        error = null
        online = emptyList()
        similar = emptyList()
        account = null
        refreshLocal()

        val selectedMood = mood
        if (selectedMood != null) {
            val result = YouTube.browse(selectedMood.endpoint.browseId, selectedMood.endpoint.params)
            alive()
            result.onSuccess { page ->
                online = page.items.filter { it.items.isNotEmpty() }
                    .map { Shelf(it.title ?: selectedMood.title, it.items) }
            }.onFailure { error = it.message ?: "unknown error" }
        } else {
            val result = YouTube.home(params = chip?.endpoint?.params)
            alive()
            val first = result.getOrElse {
                error = it.message ?: "unknown error"
                loading = false
                return
            }
            first.chips?.let { chips = it }
            online = first.sections.map { Shelf(it.title, it.items) }
            next = first.continuation
            hasMore = next != null
            if (chip == null) {
                explore = YouTube.explore().getOrNull() ?: explore
                alive()
                if (signedInAs != null) {
                    val playlists = YouTube.library("FEmusic_liked_playlists").completed().getOrNull()
                        ?.items?.filterIsInstance<PlaylistItem>().orEmpty()
                    alive()
                    if (playlists.isNotEmpty()) account = Shelf("Your YouTube playlists", playlists)
                }
                loadSimilar()
            }
        }
        if (gen == generation) loading = false
        if (error == null) loadedKey = key
    }

    /** Next page of YouTube's home feed — called when the list reaches the bottom. */
    suspend fun loadMore() {
        val c = next ?: return
        if (loading) return
        val gen = generation
        loading = true
        try {
            val more = YouTube.home(continuation = c).getOrNull()
            alive()
            if (gen != generation) return
            online = online + more?.sections.orEmpty().map { Shelf(it.title, it.items) }
            next = more?.continuation
            hasMore = next != null
        } finally {
            if (gen == generation) loading = false
        }
    }

    private suspend fun refreshLocal() {
        local = withContext(Dispatchers.IO) {
            listOf(
                "Listen again" to AppDb.recentPlays(20),
                "Your favourites" to AppDb.mostPlayed(20),
            ).filter { it.second.isNotEmpty() }.map { (title, entries) ->
                Shelf(title, entries.map {
                    SongItem(id = it.videoId, title = it.title,
                        artists = listOfNotNull(it.artist?.let { n -> com.zionhuang.innertube.models.Artist(n, null) }),
                        thumbnail = it.thumbnail.orEmpty())
                })
            }
        }
    }

    /** "Similar to <song>" rows, seeded from what was played recently. */
    private suspend fun loadSimilar() {
        val seeds = withContext(Dispatchers.IO) { AppDb.recentPlays(10) }.shuffled().take(2)
        for (seed in seeds) {
            val endpoint = YouTube.next(WatchEndpoint(videoId = seed.videoId)).getOrNull()?.relatedEndpoint
            alive()
            if (endpoint == null) continue
            val page = YouTube.related(endpoint).getOrNull()
            alive()
            if (page == null) continue
            val items = page.songs.take(8) + page.albums.take(4) + page.artists.take(4) + page.playlists.take(4)
            if (items.isNotEmpty()) similar = similar + Shelf("Similar to ${seed.title}", items)
        }
    }
}
