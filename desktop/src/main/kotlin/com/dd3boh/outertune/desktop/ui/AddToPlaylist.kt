package com.dd3boh.outertune.desktop.ui

import com.dd3boh.outertune.desktop.local.isLocalId
import com.dd3boh.outertune.desktop.account.Account
import com.dd3boh.outertune.desktop.account.Likes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.desktop.db.AppDb
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Add to playlist" — companion of the create-playlist flow.
 * Per-song menu + picker dialog over the user's custom playlists (AppDb).
 *
 * TERMINOLOGY: the user creates PLAYLISTS; ALBUMS are releases
 * saved from original artists (those live on YouTube Music). Playlists are LOCAL to
 * this Mac — if "sync to YouTube" is ever wanted, only this dialog's storage calls
 * change; the menu and screens stay identical.
 */

@Composable
fun TrackMenuButton(
    track: DesktopPlayer.Track,
    extraItemLabel: String? = null,
    onExtraItem: (() -> Unit)? = null,
    /** Set on the Queue screen: the song is already queued at this position. */
    queuedAt: Int? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menuOpen = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = "Song options")
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            @Composable
            fun Entry(label: String, action: () -> Unit) {
                DropdownMenuItem(text = { Text(label) }, onClick = { menuOpen = false; action() })
            }
            if (queuedAt == null) {
                Entry("Play next") { DesktopPlayer.playNext(track) }
                Entry("Add to queue") { DesktopPlayer.addToQueue(track) }
            } else {
                val queue by DesktopPlayer.queue.collectAsState()
                val current by DesktopPlayer.queueIndex.collectAsState()
                if (queuedAt != current) Entry("Play next") { DesktopPlayer.moveToNext(queuedAt) }
                if (queue.size > 1) Entry("Remove from queue") { DesktopPlayer.removeFromQueue(queuedAt) }
            }
            val session by Account.session.collectAsState()
            if (session != null && !track.videoId.isLocalId) {
                val liked by Likes.liked.collectAsState()
                Entry(if (track.videoId in liked) "Remove like" else "Like") { Likes.toggle(track.videoId) }
            }
            DropdownMenuItem(
                text = { Text("Add to playlist\u2026") },
                onClick = {
                    menuOpen = false
                    pickerOpen = true
                }
            )
            if (extraItemLabel != null && onExtraItem != null) {
                DropdownMenuItem(
                    text = { Text(extraItemLabel) },
                    onClick = {
                        menuOpen = false
                        onExtraItem()
                    }
                )
            }
        }
    }
    if (pickerOpen) {
        AddToPlaylistDialog(track = track, onDismiss = { pickerOpen = false })
    }
}

@Composable
fun AddToPlaylistDialog(track: DesktopPlayer.Track, onDismiss: () -> Unit) {
    var playlists by remember { mutableStateOf<List<AppDb.UserPlaylist>>(emptyList()) }
    var newName by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching { AppDb.init() }
            playlists = runCatching { AppDb.listPlaylists() }.getOrDefault(emptyList())
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            Column {
                Text(
                    "\u201C${track.title}\u201D",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                if (playlists.isEmpty()) {
                    Text(
                        "No playlists yet \u2014 create one below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                }
                LazyColumn(modifier = Modifier.heightIn(max = 240.dp)) {
                    items(playlists) { a ->
                        ListItem(
                            headlineContent = {
                                Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            supportingContent = {
                                Text(
                                    "${a.trackCount} songs",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            modifier = Modifier.clickable {
                                scope.launch(Dispatchers.IO) {
                                    runCatching { AppDb.init() }
                                    runCatching {
                                        AppDb.addTrackToPlaylist(
                                            a.id, track.videoId, track.title,
                                            track.artist, track.thumbnail
                                        )
                                    }
                                }
                                onDismiss()
                            }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("New playlist name") },
                        singleLine = true,
                        modifier = Modifier.typingField().weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = newName.isNotBlank(),
                        onClick = {
                            val name = newName.trim()
                            scope.launch(Dispatchers.IO) {
                                runCatching { AppDb.init() }
                                val id = runCatching { AppDb.createPlaylist(name) }.getOrDefault(-1L)
                                if (id >= 0) {
                                    runCatching {
                                        AppDb.addTrackToPlaylist(
                                            id, track.videoId, track.title,
                                            track.artist, track.thumbnail
                                        )
                                    }
                                }
                            }
                            onDismiss()
                        }
                    ) { Text("Create") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}
