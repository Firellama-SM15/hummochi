package com.dd3boh.outertune.desktop.screens

import com.dd3boh.outertune.desktop.ui.DragHandle
import com.dd3boh.outertune.desktop.ui.ReorderableList
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.setValue
import com.dd3boh.outertune.desktop.ui.MediaRow
import com.dd3boh.outertune.desktop.ui.SectionHeading
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.ui.TrackMenuButton

/**
 * Queue screen — makes the (already working) play queue visible:
 * position-in-queue, tap to jump anywhere in it.
 */
@Composable
fun QueueScreen() {
    val queue by DesktopPlayer.queue.collectAsState()
    val queueIndex by DesktopPlayer.queueIndex.collectAsState()
    val autoplay by DesktopPlayer.autoplay.collectAsState()

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                SectionHeading("Queue")
                if (queue.isNotEmpty()) {
                    Text(
                        "${queueIndex + 1} of ${queue.size}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text("Keep playing similar songs", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(12.dp))
            Switch(checked = autoplay, onCheckedChange = { DesktopPlayer.setAutoplay(it) })
        }

        if (queue.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    "Nothing queued yet.\nPlay a song and it shows up here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            ReorderableList(
                items = queue,
                id = { it.videoId },
                onMove = DesktopPlayer::moveInQueue,
                modifier = Modifier.fillMaxSize(),
            ) { i, track ->
                MediaRow(
                    title = track.title,
                    subtitle = track.artist ?: "",
                    thumbnail = track.thumbnail,
                    current = i == queueIndex,
                    onClick = { DesktopPlayer.jumpTo(i) },
                    trailing = {
                        TrackMenuButton(track = track, queuedAt = i)
                        DragHandle()
                    }
                )
            }
        }
    }
}
