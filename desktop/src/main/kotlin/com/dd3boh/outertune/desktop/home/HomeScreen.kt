package com.dd3boh.outertune.desktop.home

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import com.dd3boh.outertune.desktop.ui.MediaRow
import com.dd3boh.outertune.desktop.ui.isCurrentSong
import com.dd3boh.outertune.desktop.ui.SectionHeading
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.dd3boh.outertune.desktop.account.Account
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.screens.Browse
import com.dd3boh.outertune.desktop.screens.CollectionScreen
import com.dd3boh.outertune.desktop.screens.CollectionSource
import com.dd3boh.outertune.desktop.screens.asCollection
import com.dd3boh.outertune.desktop.ui.TrackMenuButton
import com.dd3boh.outertune.desktop.ui.cardThumbnail
import com.dd3boh.outertune.desktop.ui.toTrack
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.models.YTItem

@Composable
fun HomeScreen() {
    val session by Account.session.collectAsState()

    // any change here cancels the running load and starts the right one
    LaunchedEffect(session?.name, HomeFeed.chip, HomeFeed.mood, HomeFeed.attempt) {
        HomeFeed.load(session?.name)
    }

    val mood = HomeFeed.mood
    val chip = HomeFeed.chip
    // albums and playlists open their own page; the rest play straight away
    var openCollection by remember { mutableStateOf<CollectionSource?>(null) }
    val listState = rememberLazyListState() // survives opening a page and going back
    val onPlay: (YTItem) -> Unit = { item ->
        val page = item.asCollection()
        when {
            page != null -> openCollection = page
            item is SongItem -> DesktopPlayer.play(item.toTrack())
            item is com.zionhuang.innertube.models.ArtistItem -> Browse.openArtist(item.id)
        }
    }
    openCollection?.let {
        CollectionScreen(source = it, onBack = { openCollection = null })
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            if (mood != null) {
                item {
                    Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { HomeFeed.mood = null }) { Text("Back") }
                        Spacer(Modifier.width(16.dp))
                        Text(mood.title, style = MaterialTheme.typography.titleLarge)
                    }
                }
            } else if (HomeFeed.chips.isNotEmpty()) {
                item {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(HomeFeed.chips) { c ->
                            val isSelected = chip?.title == c.title
                            FilterChip(
                                selected = isSelected,
                                // clicking the active chip returns to the default feed
                                onClick = { HomeFeed.chip = if (isSelected) null else c },
                                label = { Text(c.title) }
                            )
                        }
                    }
                }
            }
            val plain = mood == null && chip == null
            if (plain) {
                items(HomeFeed.local) { SectionRow(it, onPlay) }
                HomeFeed.account?.let { shelf -> item { SectionRow(shelf, onPlay) } }
                items(HomeFeed.similar) { SectionRow(it, onPlay) }
            }
            items(HomeFeed.online) { SectionRow(it, onPlay) }
            if (HomeFeed.hasMore && HomeFeed.error == null) {
                // shown only when scrolled near the bottom: fetch the next page then
                item { LaunchedEffect(HomeFeed.online.size) { HomeFeed.loadMore() } }
            }
            HomeFeed.error?.let { e ->
                item {
                    Column(Modifier.padding(24.dp)) {
                        Text("Couldn't load from YouTube: ${e.take(160)}", color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { HomeFeed.attempt++ }) { Text("Retry") }
                    }
                }
            }
            if (HomeFeed.loading) {
                item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
            HomeFeed.explore?.takeIf { plain }?.let { explore ->
                if (explore.newReleaseAlbums.isNotEmpty()) {
                    item { SectionRow(Shelf("New releases", explore.newReleaseAlbums), onPlay) }
                }
                if (explore.moodAndGenres.isNotEmpty()) {
                    item {
                        SectionHeading("Moods and genres", Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(horizontal = 24.dp)
                        ) {
                            items(explore.moodAndGenres) { m ->
                                OutlinedButton(onClick = { HomeFeed.mood = m }) { Text(m.title) }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SectionRow(section: Shelf, onPlayItem: (YTItem) -> Unit) {
    Column(modifier = Modifier.padding(vertical = 8.dp)) {
        SectionHeading(section.title, Modifier.padding(horizontal = 24.dp))
        Spacer(Modifier.height(8.dp))
        val songs = section.items.filterIsInstance<SongItem>()
        if (songs.size == section.items.size && songs.size >= 4) {
            SongColumns(songs, onPlayItem)
        } else {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(horizontal = 24.dp)
            ) {
                items(section.items) { item -> HomeCard(item, onItemClick = { onPlayItem(item) }) }
            }
        }
    }
}

/** Rows stacked four high, scrolled sideways: the phone's "Quick picks". */
@Composable
private fun SongColumns(songs: List<SongItem>, onPlayItem: (YTItem) -> Unit) {
    LazyHorizontalGrid(
        rows = GridCells.Fixed(4),
        modifier = Modifier.fillMaxWidth().height(256.dp),
        contentPadding = PaddingValues(horizontal = 12.dp)
    ) {
        gridItems(songs) { song ->
            Box(Modifier.width(340.dp)) {
                MediaRow(
                    title = song.title,
                    subtitle = song.artists.joinToString(", ") { it.name },
                    thumbnail = song.thumbnail,
                    current = isCurrentSong(song.id),
                    onClick = { onPlayItem(song) },
                    trailing = { TrackMenuButton(track = song.toTrack()) }
                )
            }
        }
    }
}

@Composable
internal fun HomeCard(item: YTItem, onItemClick: () -> Unit) {
    val placeholder = ColorPainter(Color(0xFF2A2A2E))
    Column(
        modifier = Modifier
            .width(140.dp)
            .clickable(onClick = onItemClick)
    ) {
        Box {
            AsyncImage(
                model = cardThumbnail(item.thumbnail),
                contentDescription = item.title,
                modifier = Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop,
                error = placeholder,
                fallback = placeholder
            )
            if (item is SongItem) {
                // per-song menu: "Add to album"
                Box(modifier = Modifier.align(Alignment.TopEnd)) {
                    TrackMenuButton(track = item.toTrack())
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            item.title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        val subtitle = when (item) {
            is SongItem -> item.artists.joinToString(", ") { it.name }
            is com.zionhuang.innertube.models.AlbumItem ->
                item.artists.orEmpty().joinToString(", ") { it.name }.ifBlank { null }
            is com.zionhuang.innertube.models.PlaylistItem -> item.author?.name ?: item.songCountText
            else -> null
        }
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
