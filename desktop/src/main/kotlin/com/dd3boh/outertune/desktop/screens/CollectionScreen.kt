package com.dd3boh.outertune.desktop.screens

import com.dd3boh.outertune.desktop.local.LocalLibrary
import com.dd3boh.outertune.desktop.playback.moved
import com.dd3boh.outertune.desktop.ui.DragHandle
import com.dd3boh.outertune.desktop.ui.ReorderableList
import com.dd3boh.outertune.desktop.ui.MediaRow
import com.dd3boh.outertune.desktop.ui.isCurrentSong
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.dd3boh.outertune.desktop.db.AppDb
import com.dd3boh.outertune.desktop.download.DownloadManager
import com.dd3boh.outertune.desktop.download.cancelDownloads
import com.dd3boh.outertune.desktop.download.collectionProgress
import com.dd3boh.outertune.desktop.download.downloadAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.ui.TrackMenuButton
import com.dd3boh.outertune.desktop.ui.cardThumbnail
import com.dd3boh.outertune.desktop.ui.toTrack
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.AlbumItem
import com.zionhuang.innertube.models.PlaylistItem
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.models.WatchEndpoint
import com.zionhuang.innertube.models.YTItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Collection detail — opened from the Library screen.
 * Shows one of: a user's custom playlist, the permanent "Liked Songs" /
 * "Downloaded Songs" entries, or an album saved from an artist on YouTube Music.
 */
sealed class CollectionSource {
    data class UserPlaylist(val id: Long, val name: String) : CollectionSource()
    object LikedSongs : CollectionSource()
    object Downloaded : CollectionSource()
    object LocalFiles : CollectionSource()
    data class SavedAlbum(
        val browseId: String,
        val title: String,
        val subtitle: String?,
        val thumbnail: String?,
    ) : CollectionSource()
    data class OnlinePlaylist(
        val id: String,
        val title: String,
        val subtitle: String?,
        val thumbnail: String?,
    ) : CollectionSource()
}

/** The page an album or playlist opens; null for things that don't have one. */
fun YTItem.asCollection(): CollectionSource? = when (this) {
    is AlbumItem -> CollectionSource.SavedAlbum(
        browseId, title,
        listOfNotNull("Album", artists?.joinToString(", ") { it.name }?.ifBlank { null }, year?.toString())
            .joinToString(" \u00B7 "),
        thumbnail,
    )
    is PlaylistItem -> CollectionSource.OnlinePlaylist(
        id, title,
        listOfNotNull("Playlist", author?.name, songCountText).joinToString(" \u00B7 "),
        thumbnail,
    )
    else -> null
}

@Composable
fun CollectionScreen(source: CollectionSource, onBack: () -> Unit) {
    var tracks by remember { mutableStateOf<List<DesktopPlayer.Track>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var length by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var folder by remember { mutableStateOf(if (source == CollectionSource.LocalFiles) LocalLibrary.folder else null) }

    val title = when (source) {
        is CollectionSource.UserPlaylist -> source.name
        CollectionSource.LikedSongs -> "Liked Songs"
        CollectionSource.Downloaded -> "Downloaded Songs"
        CollectionSource.LocalFiles -> "Music on this Mac"
        is CollectionSource.SavedAlbum -> source.title
        is CollectionSource.OnlinePlaylist -> source.title
    }
    val cover = when (source) {
        is CollectionSource.SavedAlbum -> source.thumbnail
        is CollectionSource.OnlinePlaylist -> source.thumbnail
        else -> null
    }
    val subtitle = when (source) {
        is CollectionSource.UserPlaylist -> "Your playlist \u00B7 this Mac"
        CollectionSource.LikedSongs -> "Everything you've liked on YouTube Music"
        CollectionSource.Downloaded -> "On this Mac \u2014 plays without internet"
        CollectionSource.LocalFiles -> folder?.path?.replace(System.getProperty("user.home"), "~") ?: "No folder chosen yet"
        is CollectionSource.SavedAlbum -> source.subtitle ?: "Album"
        is CollectionSource.OnlinePlaylist -> source.subtitle ?: "Playlist"
    }

    LaunchedEffect(source, reload) {
        loading = true
        errorText = null
        val result = withContext(Dispatchers.IO) {
            runCatching {
                when (source) {
                    is CollectionSource.UserPlaylist -> {
                        runCatching { AppDb.init() }
                        AppDb.playlistTracks(source.id).map {
                            DesktopPlayer.Track(it.videoId, it.title, it.artist, it.thumbnail)
                        }
                    }
                    CollectionSource.LikedSongs -> playlistTracksOnline("LM")
                    is CollectionSource.OnlinePlaylist -> playlistTracksOnline(source.id)
                    CollectionSource.Downloaded -> {
                        runCatching { AppDb.init() }
                        AppDb.allDownloads().map {
                            DesktopPlayer.Track(it.videoId, it.title, it.artist, it.thumbnail)
                        }
                    }
                    CollectionSource.LocalFiles -> {
                        val root = LocalLibrary.folder
                        if (root == null) emptyList() else {
                            require(root.isDirectory) { "That folder isn't there any more. Choose it again." }
                            LocalLibrary.scan(root)
                        }
                    }
                    is CollectionSource.SavedAlbum ->
                        YouTube.album(source.browseId).getOrThrow().songs.map { it.toTrack() }
                }
            }
        }
        result.fold(
            onSuccess = {
                tracks = it
                loading = false
            },
            onFailure = {
                errorText = it.message ?: "Couldn't load this"
                loading = false
            }
        )
    }

    // the whole playlist's running time; shown once the lengths are known
    LaunchedEffect(tracks) {
        length = null
        if (tracks.isNotEmpty() && source != CollectionSource.LocalFiles) {
            length = runCatching { PlaylistTime.text(PlaylistTime.total(tracks)) }.getOrNull()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            if (cover != null) {
                AsyncImage(
                    model = cardThumbnail(cover),
                    contentDescription = null,
                    modifier = Modifier.padding(start = 4.dp).size(140.dp).clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Crop,
                    error = ColorPainter(Color(0xFF2A2A2E)),
                    fallback = ColorPainter(Color(0xFF2A2A2E))
                )
            }
            Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    subtitle + if (tracks.isEmpty()) "" else " \u00B7 ${tracks.size} " + (if (tracks.size == 1) "song" else "songs") +
                        (length?.let { " \u00B7 $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (tracks.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { DesktopPlayer.play(tracks, 0) }) { Text("Play") }
                        OutlinedButton(onClick = { DesktopPlayer.play(tracks.shuffled(), 0) }) { Text("Shuffle") }
                        if (source != CollectionSource.LocalFiles && source != CollectionSource.Downloaded) {
                            DownloadAllButton(tracks)
                        }
                    }
                }
            }
            if (source == CollectionSource.LocalFiles) {
                OutlinedButton(onClick = {
                    chooseFolder()?.let {
                        LocalLibrary.folder = it
                        folder = it
                        reload++
                    }
                }) { Text("Choose folder") }
            }
        }

        when {
            loading -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Loading\u2026",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            errorText != null -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        errorText ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = { reload++ }) { Text("Retry") }
                }
            }
            tracks.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        when (source) {
                            is CollectionSource.UserPlaylist ->
                                "No songs here yet.\nUse \u201CAdd to playlist\u201D on any song to fill it."
                            CollectionSource.LikedSongs ->
                                "No liked songs yet.\nLike songs in YouTube Music and they'll appear here."
                            CollectionSource.LocalFiles ->
                                if (folder == null) "Choose a folder to play the music files in it."
                                else "No music files in that folder."
                            else -> "Nothing here yet."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            else -> {
                // only your own playlists have an order you can change
                val playlist = source as? CollectionSource.UserPlaylist
                ReorderableList(
                    items = tracks,
                    id = { it.videoId },
                    onMove = { from, to -> tracks = moved(tracks, 0, from, to).queue },
                    modifier = Modifier.fillMaxSize(),
                    enabled = playlist != null,
                    onDrop = {
                        val order = tracks.map { it.videoId }
                        playlist?.let {
                            scope.launch(Dispatchers.IO) { runCatching { AppDb.setPlaylistOrder(it.id, order) } }
                        }
                    },
                ) { idx, track ->
                        MediaRow(
                            title = track.title,
                            subtitle = track.artist ?: "",
                            thumbnail = track.thumbnail,
                            current = isCurrentSong(track.videoId),
                            onClick = { DesktopPlayer.play(tracks, idx) },
                            trailing = {
                                TrackMenuButton(
                                    track = track,
                                    extraItemLabel = when (source) {
                                        is CollectionSource.UserPlaylist -> "Remove from playlist"
                                        CollectionSource.Downloaded -> "Delete download"
                                        else -> null
                                    },
                                    onExtraItem = when (source) {
                                        is CollectionSource.UserPlaylist -> {
                                            val playlistId = source.id
                                            {
                                                // reload only after the removal is saved
                                                scope.launch {
                                                    withContext(Dispatchers.IO) {
                                                        runCatching { AppDb.removeTrackFromPlaylist(playlistId, track.videoId) }
                                                    }
                                                    reload++
                                                }
                                            }
                                        }
                                        CollectionSource.Downloaded -> {
                                            {
                                                scope.launch {
                                                    DownloadManager.deleteNow(track.videoId)
                                                    reload++
                                                }
                                            }
                                        }
                                        else -> null
                                    }
                                )
                                if (source is CollectionSource.UserPlaylist) DragHandle()
                            },
                        )
                }
            }
        }
    }
}

/** The Mac's own folder picker. */
private fun chooseFolder(): java.io.File? {
    System.setProperty("apple.awt.fileDialogForDirectories", "true")
    return try {
        val dialog = java.awt.FileDialog(null as java.awt.Frame?, "Choose your music folder")
        dialog.isVisible = true
        dialog.file?.let { java.io.File(dialog.directory, it) }
    } finally {
        System.setProperty("apple.awt.fileDialogForDirectories", "false")
    }
}

/**
 * Songs of a YouTube Music playlist ("LM" is Liked Songs), up to about 500.
 * Auto-made mixes can't be browsed like playlists, so they are read as a play queue.
 */
private suspend fun playlistTracksOnline(id: String): List<DesktopPlayer.Track> {
    val page = YouTube.playlist(id).getOrElse { failure ->
        if (!id.startsWith("RD")) throw failure
        return YouTube.next(WatchEndpoint(playlistId = id)).getOrThrow().items.map { it.toTrack() }
    }
    val songs = mutableListOf<SongItem>()
    songs += page.songs
    var cont = page.songsContinuation
    while (cont != null && songs.size < 500) {
        val next = YouTube.playlistContinuation(cont).getOrNull() ?: break
        songs += next.songs
        cont = next.continuation
    }
    // YouTube gives each song's length here, so the playlist's total time costs no extra request
    runCatching {
        AppDb.init()
        AppDb.putDurations(songs.mapNotNull { s -> s.duration?.takeIf { it > 0 }?.let { s.id to it } }.toMap())
    }
    return songs.map { it.toTrack() }
}

/** Above this many songs, ask before starting: it takes a while and fills the disk. */
private const val ASK_ABOVE = 25

/** "Download all" for a playlist or album, showing how far it has got. */
@Composable
private fun DownloadAllButton(tracks: List<DesktopPlayer.Track>) {
    val tasks by DownloadManager.tasks.collectAsState()
    val progress = collectionProgress(tracks, tasks)
    var asking by remember { mutableStateOf(false) }
    if (progress.total == 0) return
    val remaining = progress.total - progress.done
    when {
        progress.finished -> OutlinedButton(onClick = {}, enabled = false) { Text("Downloaded") }
        progress.busy -> {
            OutlinedButton(onClick = {}, enabled = false) {
                Text("Downloading ${progress.done} of ${progress.total}")
            }
            TextButton(onClick = { cancelDownloads(tracks, tasks) }) { Text("Cancel") }
        }
        else -> OutlinedButton(onClick = { if (remaining > ASK_ABOVE) asking = true else downloadAll(tracks) }) {
            Text(if (progress.done == 0 && progress.failed == 0) "Download all ($remaining)" else "Download the rest ($remaining)")
        }
    }
    if (progress.failed > 0 && !progress.busy) {
        Text(
            "${progress.failed} couldn't be downloaded",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(start = 4.dp)
        )
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Download $remaining songs?") },
            text = { Text("They are saved in Music/OuterTune, one after another. It can take a while and uses disk space. You can cancel at any time.") },
            confirmButton = { TextButton(onClick = { asking = false; downloadAll(tracks) }) { Text("Download") } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text("Not now") } },
        )
    }
}
