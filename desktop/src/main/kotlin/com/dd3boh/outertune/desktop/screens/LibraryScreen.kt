package com.dd3boh.outertune.desktop.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.FilterChip
import com.dd3boh.outertune.desktop.ui.MediaRow
import com.dd3boh.outertune.desktop.ui.isCurrentSong
import com.dd3boh.outertune.desktop.ui.SectionHeading
import com.dd3boh.outertune.desktop.ui.typingField
import com.dd3boh.outertune.desktop.ui.AppIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.dd3boh.outertune.desktop.account.Account
import com.dd3boh.outertune.desktop.db.AppDb
import com.dd3boh.outertune.desktop.download.DownloadManager
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.ui.TrackMenuButton
import com.dd3boh.outertune.desktop.ui.cardThumbnail
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.AlbumItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings keys for the two permanent playlists' visibility (hide ≠ delete). */
internal const val SETTING_HIDE_LIKED = "hide_liked_songs"
internal const val SETTING_HIDE_DOWNLOADED = "hide_downloaded_songs"

/**
 * Library screen:
 *  - two permanent playlists: "Liked Songs" (YouTube Music likes) and
 *    "Downloaded Songs" (offline copies on this Mac), each hideable via a toggle
 *    switch (hidden ≠ deleted; restore in Settings)
 *  - "Your playlists": custom playlists the user creates here (these are
 *    LOCAL to this Mac; remote_id reserved for a future "sync to YouTube" if wanted)
 *  - "Saved playlists": playlists saved on YouTube Music (account-synced)
 *  - "Recently played" stays at the bottom (it predates the redesign)
 */
@Composable
fun LibraryScreen() {
    var openCollection by remember { mutableStateOf<CollectionSource?>(null) }
    val target = openCollection
    if (target != null) {
        CollectionScreen(source = target, onBack = { openCollection = null })
        return
    }

    var playlists by remember { mutableStateOf<List<AppDb.UserPlaylist>>(emptyList()) }
    var albumArt by remember { mutableStateOf<Map<Long, String?>>(emptyMap()) }
    var savedAlbums by remember { mutableStateOf<List<AlbumItem>>(emptyList()) }
    var savedLoading by remember { mutableStateOf(true) }
    var savedError by remember { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf<List<AppDb.HistoryEntry>>(emptyList()) }
    var hideLiked by remember { mutableStateOf(false) }
    var hideDownloaded by remember { mutableStateOf(false) }
    var createOpen by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }
    var savedRetry by remember { mutableStateOf(0) }
    val downloads by DownloadManager.tasks.collectAsState()
    val session by Account.session.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(refresh) {
        withContext(Dispatchers.IO) {
            runCatching { AppDb.init() }
            val list = runCatching { AppDb.listPlaylists() }.getOrDefault(emptyList())
            playlists = list
            albumArt = list.associate { a ->
                a.id to runCatching { AppDb.playlistTracks(a.id).firstOrNull()?.thumbnail }.getOrNull()
            }
            history = runCatching { AppDb.recentPlays(50) }.getOrDefault(emptyList())
            hideLiked = runCatching { AppDb.getSetting(SETTING_HIDE_LIKED) }.getOrNull() == "true"
            hideDownloaded = runCatching { AppDb.getSetting(SETTING_HIDE_DOWNLOADED) }.getOrNull() == "true"
        }
    }

    // reloads after signing in, and on Retry (Retry used to do nothing)
    LaunchedEffect(session?.name, savedRetry) {
        savedLoading = true
        savedError = null
        withContext(Dispatchers.IO) {
            runCatching {
                YouTube.library("FEmusic_liked_albums").getOrThrow().items.filterIsInstance<AlbumItem>()
            }.fold(
                onSuccess = {
                    savedAlbums = it
                    savedLoading = false
                },
                onFailure = {
                    savedError = it.message
                    savedLoading = false
                }
            )
        }
    }

    val downloadedCount = downloads.values.count { it.state == DownloadManager.State.DONE }
    val active = downloads.values.filter {
        it.state == DownloadManager.State.DOWNLOADING || it.state == DownloadManager.State.FAILED
    }

    // null = everything; clicking the chosen chip again clears it
    var filter by remember { mutableStateOf<LibraryFilter?>(null) }
    val showPlaylists = filter != LibraryFilter.ALBUMS
    val showAlbums = filter != LibraryFilter.PLAYLISTS

    LazyVerticalGrid(
        columns = GridCells.Adaptive(160.dp),
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
    ) {
        item(span = fullWidth) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LibraryFilter.entries.forEach { f ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = if (filter == f) null else f },
                        label = { Text(f.label) }
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { createOpen = true }) {
                    Icon(Icons.Default.Add, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New playlist")
                }
            }
        }

        if (active.isNotEmpty()) {
            items(active, span = { GridItemSpan(maxLineSpan) }) { t ->
                MediaRow(
                    title = t.title,
                    subtitle = if (t.state == DownloadManager.State.FAILED) "Failed: ${t.error ?: "unknown"}"
                    else "Downloading\u2026",
                    thumbnail = t.thumbnail,
                    onClick = {}
                )
            }
        }

        if (showPlaylists) {
            if (!hideLiked) item {
                Tile("Liked Songs", "Auto playlist", null, Icons.Default.Favorite) {
                    openCollection = CollectionSource.LikedSongs
                }
            }
            if (!hideDownloaded) item {
                Tile(
                    "Downloaded Songs",
                    if (downloadedCount > 0) "$downloadedCount songs" else "Auto playlist",
                    null, AppIcons.Download
                ) { openCollection = CollectionSource.Downloaded }
            }
            item {
                Tile("Music on this Mac", "Your own files", null, AppIcons.MusicNote) {
                    openCollection = CollectionSource.LocalFiles
                }
            }
            items(playlists) { p ->
                Tile(
                    p.name, "${p.trackCount} " + if (p.trackCount == 1) "song" else "songs", albumArt[p.id], AppIcons.MusicNote,
                    onDelete = {
                        // refresh only after the delete is saved
                        scope.launch {
                            withContext(Dispatchers.IO) { runCatching { AppDb.deletePlaylist(p.id) } }
                            refresh++
                        }
                    }
                ) { openCollection = CollectionSource.UserPlaylist(p.id, p.name) }
            }
        }

        if (showAlbums) {
            items(savedAlbums) { a ->
                val artists = a.artists.orEmpty().joinToString(", ") { it.name }
                Tile(a.title, artists, a.thumbnail, AppIcons.LibraryMusic) {
                    openCollection = CollectionSource.SavedAlbum(a.browseId, a.title, artists, a.thumbnail)
                }
            }
            if (savedLoading) item(span = fullWidth) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Note("Looking for your saved albums\u2026")
                }
            } else if (savedError != null) item(span = fullWidth) {
                Column {
                    Note(
                        if (session == null) "Sign in to see the albums you've saved on YouTube Music."
                        else "Couldn't load saved albums: $savedError"
                    )
                    if (session != null) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { savedRetry++ }) { Text("Retry") }
                    }
                }
            } else if (savedAlbums.isEmpty()) item(span = fullWidth) {
                Note("Albums you save on YouTube Music appear here.")
            }
        }

        if (filter == null && history.isNotEmpty()) {
            item(span = fullWidth) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionHeading("Recently played", Modifier.weight(1f))
                    IconButton(onClick = { DesktopPlayer.play(history.map { it.toTrack() }, 0) }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Play all")
                    }
                }
            }
            itemsIndexed(history, span = { _, _ -> GridItemSpan(maxLineSpan) }) { idx, entry ->
                MediaRow(
                    title = entry.title,
                    subtitle = entry.artist ?: "",
                    thumbnail = entry.thumbnail,
                    current = isCurrentSong(entry.videoId),
                    onClick = { DesktopPlayer.play(history.map { it.toTrack() }, idx) },
                    trailing = { TrackMenuButton(track = entry.toTrack()) }
                )
            }
        }
    }

    if (createOpen) {
        CreatePlaylistDialog(
            onDismiss = { createOpen = false },
            onCreate = { name ->
                createOpen = false
                scope.launch(Dispatchers.IO) {
                    runCatching { AppDb.init() }
                    val id = runCatching { AppDb.createPlaylist(name) }.getOrDefault(-1L)
                    if (id >= 0) {
                        refresh++
                        openCollection = CollectionSource.UserPlaylist(id, name)
                    }
                }
            }
        )
    }
}

private enum class LibraryFilter(val label: String) { PLAYLISTS("Playlists"), ALBUMS("Albums") }

private val fullWidth: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

@Composable
private fun Note(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** The phone's library tile: a square cover (or a big icon), name and a second line. */
@Composable
private fun Tile(
    title: String,
    subtitle: String,
    thumbnail: String?,
    icon: ImageVector,
    onDelete: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(Modifier.clickable(onClick = onClick)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            Icon(
                icon, contentDescription = null,
                modifier = Modifier.fillMaxSize(0.5f),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (thumbnail != null) {
                AsyncImage(
                    model = cardThumbnail(thumbnail),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
            if (onDelete != null) {
                Box(Modifier.align(Alignment.TopEnd)) {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Playlist options")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Delete playlist") },
                            onClick = {
                                menuOpen = false
                                confirmDelete = true
                            }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete \"$title\"?") },
            text = {
                Text("The playlist is removed from this Mac. The songs themselves are untouched.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CreatePlaylistDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New playlist") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Playlist name") },
                singleLine = true,
                modifier = Modifier.typingField().fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onCreate(name.trim()) }
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun DownloadManager.Task.toTrack() = DesktopPlayer.Track(
    videoId = videoId,
    title = title,
    artist = artist,
    thumbnail = thumbnail,
)

private fun AppDb.HistoryEntry.toTrack() = DesktopPlayer.Track(
    videoId = videoId,
    title = title,
    artist = artist,
    thumbnail = thumbnail,
)
