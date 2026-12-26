package com.dd3boh.outertune.desktop.screens

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import com.dd3boh.outertune.desktop.ui.AppIcons
import com.dd3boh.outertune.desktop.ui.hqThumbnail
import com.dd3boh.outertune.desktop.ui.MediaRow
import com.dd3boh.outertune.desktop.ui.isCurrentSong
import com.dd3boh.outertune.desktop.ui.SectionHeading
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.dd3boh.outertune.desktop.home.HomeCard
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.ui.TrackMenuButton
import com.dd3boh.outertune.desktop.ui.toTrack
import com.dd3boh.outertune.desktop.ui.toTracks
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.AlbumItem
import com.zionhuang.innertube.models.ArtistItem
import com.zionhuang.innertube.models.BrowseEndpoint
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.models.YTItem
import com.zionhuang.innertube.pages.ArtistPage
import com.zionhuang.innertube.pages.ArtistSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Artist pages and whatever is opened from them, stacked over the current screen
 * so that screen (search results, home scroll) is still there on the way back.
 */
object Browse {
    sealed class Page {
        class Artist(val id: String) : Page() {
            var loaded by mutableStateOf<ArtistPage?>(null)
            val list = LazyListState()
        }
        class Collection(val source: CollectionSource) : Page()
        class All(val title: String, val endpoint: BrowseEndpoint) : Page() {
            var loaded by mutableStateOf<List<YTItem>?>(null)
        }
    }

    val stack = mutableStateListOf<Page>()

    fun openArtist(id: String) {
        stack.add(Page.Artist(id))
    }

    fun back() {
        stack.removeLastOrNull()
    }

    fun open(item: YTItem) {
        when (item) {
            is ArtistItem -> openArtist(item.id)
            is SongItem -> DesktopPlayer.play(item.toTrack())
            else -> item.asCollection()?.let { stack.add(Page.Collection(it)) }
        }
    }
}

@Composable
fun BrowseOverlay(modifier: Modifier = Modifier) {
    val page = Browse.stack.lastOrNull() ?: return
    // a search box underneath must not keep swallowing the space bar
    val focus: FocusManager = LocalFocusManager.current
    LaunchedEffect(page) { focus.clearFocus() }
    Surface(modifier) {
        Box(Modifier.fillMaxSize().padding(24.dp)) {
            key(page) {
                when (page) {
                    is Browse.Page.Artist -> ArtistScreen(page)
                    is Browse.Page.Collection -> CollectionScreen(page.source, onBack = Browse::back)
                    is Browse.Page.All -> AllScreen(page)
                }
            }
        }
    }
}

@Composable
private fun ArtistScreen(page: Browse.Page.Artist) {
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(attempt) {
        if (page.loaded != null) return@LaunchedEffect
        error = null
        withContext(Dispatchers.IO) { YouTube.artist(page.id) }
            .onSuccess { page.loaded = it }
            .onFailure { error = it.message?.take(160) ?: "Couldn't load this artist" }
    }
    val artist = page.loaded ?: return Waiting(error) { attempt++ }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(state = page.list, modifier = Modifier.fillMaxSize()) {
        item { ArtistHeader(artist) }
        artist.sections.forEach { section ->
            item { SectionTitle(section) }
            val songs = section.items.filterIsInstance<SongItem>()
            // the songs shelf reads as a list; videos, albums and the rest as cards
            if (section === artist.songSection()) {
                items(songs) { song -> SongRow(song, songs) }
            } else {
                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        items(section.items) { item -> HomeCard(item, onItemClick = { Browse.open(item) }) }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
    // stays put while the page scrolls, so going back never means scrolling up first
    IconButton(
        onClick = Browse::back,
        modifier = Modifier.align(Alignment.TopStart).padding(8.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f))
    ) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
    }
    }
}

/** The "Songs" shelf: the first one made only of songs that have an album. */
internal fun ArtistPage.songSection(): ArtistSection? =
    sections.firstOrNull { s -> s.items.isNotEmpty() && s.items.all { it is SongItem && it.album != null } }

/** Every song when YouTube offers the full list, otherwise the ones on the page. */
internal suspend fun allSongs(artist: ArtistPage): List<DesktopPlayer.Track> {
    val section = artist.songSection() ?: return emptyList()
    val full = section.moreEndpoint?.browseId?.removePrefix("VL")
        ?.let { YouTube.playlist(it).getOrNull()?.songs }
        .orEmpty()
    return full.ifEmpty { section.items.filterIsInstance<SongItem>() }.toTracks()
}

@Composable
private fun ArtistHeader(artist: ArtistPage) {
    val scope = rememberCoroutineScope()
    var starting by remember { mutableStateOf(false) }
    fun play(load: suspend () -> List<DesktopPlayer.Track>) {
        starting = true
        scope.launch {
            val tracks = withContext(Dispatchers.IO) { load() }
            starting = false
            if (tracks.isNotEmpty()) DesktopPlayer.play(tracks, 0)
        }
    }
    val surface = MaterialTheme.colorScheme.surface
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(16.dp))) {
            AsyncImage(
                model = bannerThumbnail(artist.artist.thumbnail),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter
            )
            // the photo fades into the page so the name stays readable
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to surface)))
            Text(
                artist.artist.title,
                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp, vertical = 8.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (artist.songSection() != null) {
                Button(enabled = !starting, onClick = { play { allSongs(artist).shuffled() } }, modifier = Modifier.width(200.dp)) {
                    Icon(AppIcons.ShuffleArrows, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Shuffle")
                }
            }
            artist.artist.radioEndpoint?.let { radio ->
                OutlinedButton(
                    enabled = !starting,
                    onClick = { play { YouTube.next(radio).getOrNull()?.items?.toTracks().orEmpty() } },
                    modifier = Modifier.width(200.dp)
                ) { Text("Radio") }
            }
            if (starting) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
    }
}

/** Artist photos are wide banners; ask for one in the header's shape ("-p" crops). */
private fun bannerThumbnail(url: String?) = hqThumbnail(url)?.replace("=w640-h640-l90", "=w1280-h600-p-l90")

@Composable
private fun SectionTitle(section: ArtistSection) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp)
    ) {
        SectionHeading(section.title, Modifier.weight(1f))
        // YouTube's other "more" pages (live, playlists) are a shape we can't read
        val readable = section.moreEndpoint?.takeIf {
            it.browseId.startsWith("VL") || section.items.firstOrNull() is AlbumItem
        }
        readable?.let { more ->
            TextButton(onClick = {
                // full song lists are playlists; albums and singles come as a grid
                if (more.browseId.startsWith("VL")) {
                    Browse.stack.add(
                        Browse.Page.Collection(
                            CollectionSource.OnlinePlaylist(more.browseId.removePrefix("VL"), section.title, null, null)
                        )
                    )
                } else {
                    Browse.stack.add(Browse.Page.All(section.title, more))
                }
            }) { Text("See all") }
        }
    }
}

@Composable
private fun SongRow(song: SongItem, songs: List<SongItem>) {
    MediaRow(
        title = song.title,
        subtitle = song.album?.name ?: song.artists.joinToString(", ") { it.name },
        thumbnail = song.thumbnail,
        current = isCurrentSong(song.id),
        onClick = { DesktopPlayer.play(songs.toTracks(), songs.indexOf(song)) },
        trailing = { TrackMenuButton(track = song.toTrack()) }
    )
}

@Composable
private fun AllScreen(page: Browse.Page.All) {
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(attempt) {
        if (page.loaded != null) return@LaunchedEffect
        error = null
        withContext(Dispatchers.IO) { YouTube.artistItems(page.endpoint) }
            .onSuccess { page.loaded = it.items }
            .onFailure { error = it.message?.take(160) ?: "Couldn't load this" }
    }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = Browse::back) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            SectionHeading(page.title)
        }
        Spacer(Modifier.width(8.dp))
        val all = page.loaded
        if (all == null) {
            Waiting(error) { attempt++ }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(140.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(12.dp)
            ) {
                items(all) { item -> HomeCard(item, onItemClick = { Browse.open(item) }) }
            }
        }
    }
}

@Composable
private fun Waiting(error: String?, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (error == null) {
            CircularProgressIndicator()
        } else {
            Text(error, color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = Browse::back) { Text("Back") }
                OutlinedButton(onClick = onRetry) { Text("Retry") }
            }
        }
    }
}
