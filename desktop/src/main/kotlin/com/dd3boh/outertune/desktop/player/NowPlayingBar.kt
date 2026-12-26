package com.dd3boh.outertune.desktop.player

import com.dd3boh.outertune.desktop.ui.LikeButton
import com.dd3boh.outertune.desktop.ui.TrackMenuButton
import com.dd3boh.outertune.desktop.ui.AppIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import coil3.compose.AsyncImage
import com.dd3boh.outertune.desktop.ui.PillSlider
import com.dd3boh.outertune.desktop.ui.rowThumbnail
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.desktop.playback.DesktopPlayer

/**
 * Bottom mini-player bar — always visible while a track is loaded.
 * Tapping the bar (not the buttons) expands the full player screen.
 */
@Composable
fun NowPlayingBar(onExpand: () -> Unit = {}) {
    val track by DesktopPlayer.currentTrack.collectAsState()
    val isPlaying by DesktopPlayer.isPlaying.collectAsState()
    val loading by DesktopPlayer.loading.collectAsState()
    val error by DesktopPlayer.error.collectAsState()
    val position by DesktopPlayer.positionSec.collectAsState()
    val duration by DesktopPlayer.durationSec.collectAsState()

    val current = track ?: return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable { onExpand() }
    ) {
        // the thin progress line of the Android mini player, here also seekable
        PillSlider(
            fraction = if (duration > 0) (position / duration).toFloat() else 0f,
            onDone = { DesktopPlayer.seekToFraction(it) },
            trackHeight = 4.dp,
            modifier = Modifier.fillMaxWidth().height(12.dp)
        )
        if (error != null) {
            Text(
                error ?: "",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, bottom = 8.dp)
        ) {
            // both sides get equal weight so the buttons sit in the middle
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = rowThumbnail(current.thumbnail),
                    contentDescription = null,
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)),
                    contentScale = ContentScale.Crop
                )
                Column(Modifier.weight(1f, fill = false).padding(horizontal = 12.dp)) {
                    Text(
                        current.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        current.artist ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                LikeButton(current.videoId)
                // add to playlist, play next, add to queue: the same menu the song rows have
                TrackMenuButton(current)
            }

            ShuffleButton()
            IconButton(onClick = { DesktopPlayer.previous() }) {
                Icon(AppIcons.PreviousTrack, contentDescription = "Previous")
            }
            IconButton(onClick = { DesktopPlayer.togglePlayPause() }) {
                when {
                    loading -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    isPlaying -> Icon(AppIcons.PauseRounded, contentDescription = "Pause", Modifier.size(32.dp))
                    else -> Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", Modifier.size(32.dp))
                }
            }
            IconButton(onClick = { DesktopPlayer.next() }) {
                Icon(AppIcons.NextTrack, contentDescription = "Next")
            }
            RepeatButton()

            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End
            ) {
                if (duration > 0) {
                    Text(
                        "${fmtTime(position)} / ${fmtTime(duration)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    Spacer(Modifier.width(16.dp))
                }
                VolumeControl(width = 110.dp)
            }
        }
    }
}

private fun fmtTime(sec: Double): String {
    val s = sec.toInt()
    return "%d:%02d".format(s / 60, s % 60)
}
