package com.dd3boh.outertune.desktop.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.screens.Browse
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.Artist
import com.zionhuang.innertube.models.WatchEndpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The song's artists with their page ids. The player only keeps names, so this asks
 * YouTube about the song, and searches by name if that doesn't say.
 */
internal suspend fun artistsOf(track: DesktopPlayer.Track): List<Artist> {
    val exact = YouTube.next(WatchEndpoint(videoId = track.videoId)).getOrNull()
        ?.items?.firstOrNull { it.id == track.videoId }
        ?.artists?.filter { it.id != null }.orEmpty()
    if (exact.isNotEmpty()) return exact
    val name = track.artist?.substringBefore(",")?.takeIf { it.isNotBlank() } ?: return emptyList()
    return YouTube.search(name, YouTube.SearchFilter.FILTER_ARTIST).getOrNull()
        ?.items?.firstOrNull()?.let { listOf(Artist(it.title, it.id)) }.orEmpty()
}

/** The artist line on the full player; click to open their page. */
@Composable
fun ArtistLink(track: DesktopPlayer.Track, onLeavePlayer: () -> Unit) {
    val scope = rememberCoroutineScope()
    key(track.videoId) {
        var busy by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        var choices by remember { mutableStateOf<List<Artist>>(emptyList()) }
        fun go(artist: Artist) {
            choices = emptyList()
            onLeavePlayer()
            Browse.openArtist(artist.id!!)
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            Text(
                when {
                    busy -> "Opening..."
                    failed -> "Couldn't find this artist's page"
                    else -> track.artist.orEmpty()
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !busy) {
                        busy = true
                        failed = false
                        scope.launch {
                            val found = withContext(Dispatchers.IO) { artistsOf(track) }
                            busy = false
                            when (found.size) {
                                0 -> failed = true
                                1 -> go(found[0])
                                else -> choices = found
                            }
                        }
                    }
                    .padding(vertical = 2.dp)
            )
            DropdownMenu(expanded = choices.isNotEmpty(), onDismissRequest = { choices = emptyList() }) {
                choices.forEach { a -> DropdownMenuItem(text = { Text(a.name) }, onClick = { go(a) }) }
            }
        }
    }
}
