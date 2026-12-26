package com.dd3boh.outertune.desktop.player

import com.dd3boh.outertune.desktop.local.isLocalId
import com.dd3boh.outertune.desktop.ui.Appearance
import com.dd3boh.outertune.desktop.ui.LikeButton
import com.dd3boh.outertune.desktop.ui.TrackMenuButton
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import com.dd3boh.outertune.desktop.ui.PillSlider
import com.dd3boh.outertune.desktop.ui.rowThumbnail
import com.dd3boh.outertune.desktop.ui.AppIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.dd3boh.outertune.desktop.download.DownloadManager
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.ui.hqThumbnail

/**
 * Full-screen player — OuterTune-style: big album art, title/artist,
 * seek bar with times, and the transport controls. Expanded from the mini bar.
 */
/** Remembered while the app runs, so reopening the player keeps lyrics on. */
internal var showLyrics by mutableStateOf(false)

@Composable
fun PlayerScreen(onCollapse: () -> Unit) {
    val track by DesktopPlayer.currentTrack.collectAsState()
    val isPlaying by DesktopPlayer.isPlaying.collectAsState()
    val loading by DesktopPlayer.loading.collectAsState()
    val position by DesktopPlayer.positionSec.collectAsState()
    val duration by DesktopPlayer.durationSec.collectAsState()

    val current = track ?: run {
        LaunchedEffect(Unit) { onCollapse() }
        return
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        // the Android app's default backdrop: the cover, hugely blurred (not on pure black)
        if (!Appearance.pureBlack) AsyncImage(
            model = rowThumbnail(current.thumbnail),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(100.dp).alpha(0.5f)
        )
        // keeps the text readable over white covers
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (showLyrics) 0.55f else 0.4f)))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth()) {
                IconButton(onClick = onCollapse) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Collapse player")
                }
            }

            // cover or lyrics take whatever height is left
            if (showLyrics) {
                LyricsView(current, Modifier.weight(1f).widthIn(max = 640.dp))
            } else {
                Box(Modifier.weight(1f).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    AsyncImage(
                        model = hqThumbnail(current.thumbnail),
                        contentDescription = current.title,
                        modifier = Modifier
                            .sizeIn(maxWidth = 440.dp, maxHeight = 440.dp)
                            .aspectRatio(1f, matchHeightConstraintsFirst = true)
                            .clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop,
                        error = artPlaceholder(),
                        fallback = artPlaceholder()
                    )
                }
            }

            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            current.title,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (current.artist != null) ArtistLink(current, onLeavePlayer = onCollapse)
                    }
                    Spacer(Modifier.width(12.dp))
                    LikeButton(current.videoId)
                    Spacer(Modifier.width(4.dp))
                    FilledTonalButton(onClick = { showLyrics = !showLyrics }) {
                        Text(if (showLyrics) "Hide lyrics" else "Lyrics")
                    }
                    Spacer(Modifier.width(8.dp))
                    if (!current.videoId.isLocalId) DownloadButton(current)
                    // add to playlist, play next, add to queue: the same menu the song rows have
                    TrackMenuButton(current)
                }

                Spacer(Modifier.height(12.dp))

                var dragged by remember(current.videoId) { mutableStateOf<Float?>(null) }
                PillSlider(
                    fraction = if (duration > 0) (position / duration).toFloat() else 0f,
                    onChange = { dragged = it },
                    onDone = { dragged = null; DesktopPlayer.seekToFraction(it) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        fmtTime(dragged?.let { it * duration } ?: position),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Text(
                        if (duration > 0) fmtTime(duration) else "--:--",
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                Spacer(Modifier.height(12.dp))
                Transport(isPlaying, loading)
                Spacer(Modifier.height(16.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    VolumeControl(width = 240.dp)
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    SleepTimerButton()
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/** Shuffle, previous, the big squircle, next, repeat; evenly spread like on the phone. */
@Composable
private fun Transport(isPlaying: Boolean, loading: Boolean) {
    // the button turns from a circle into a rounded square while music plays
    val corner by animateDpAsState(if (isPlaying) 24.dp else 36.dp, tween(100, easing = LinearEasing))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
        modifier = Modifier.fillMaxWidth()
    ) {
        ShuffleButton()
        IconButton(onClick = { DesktopPlayer.previous() }, modifier = Modifier.size(48.dp)) {
            Icon(AppIcons.PreviousTrack, contentDescription = "Previous", modifier = Modifier.size(32.dp))
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(corner))
                .background(MaterialTheme.colorScheme.primary)
                .clickable { DesktopPlayer.togglePlayPause() }
        ) {
            val tint = MaterialTheme.colorScheme.onPrimary
            when {
                loading -> CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp, color = tint)
                isPlaying -> Icon(AppIcons.PauseRounded, "Pause", Modifier.size(36.dp), tint)
                else -> Icon(Icons.Rounded.PlayArrow, "Play", Modifier.size(36.dp), tint)
            }
        }
        IconButton(onClick = { DesktopPlayer.next() }, modifier = Modifier.size(48.dp)) {
            Icon(AppIcons.NextTrack, contentDescription = "Next", modifier = Modifier.size(32.dp))
        }
        RepeatButton()
    }
}

@Composable
private fun artPlaceholder() = androidx.compose.ui.graphics.painter.ColorPainter(Color(0xFF2A2A2E))

/**
 * Download button — one tap saves the song for offline/instant playback.
 * Shows progress while downloading, a check when done.
 */
@Composable
private fun DownloadButton(track: DesktopPlayer.Track) {
    val tasks by DownloadManager.tasks.collectAsState()
    val state = tasks[track.videoId]?.state

    when (state) {
        DownloadManager.State.DONE -> IconButton(onClick = { DownloadManager.delete(track.videoId) }) {
            Icon(Icons.Default.Done, contentDescription = "Downloaded (tap to delete)",
                tint = MaterialTheme.colorScheme.primary)
        }
        DownloadManager.State.DOWNLOADING -> IconButton(onClick = {}) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        DownloadManager.State.FAILED -> IconButton(onClick = {
            DownloadManager.download(track.videoId, track.title, track.artist, track.thumbnail)
        }) {
            Icon(Icons.Default.Refresh, contentDescription = "Retry download",
                tint = MaterialTheme.colorScheme.error)
        }
        null -> IconButton(onClick = {
            DownloadManager.download(track.videoId, track.title, track.artist, track.thumbnail)
        }) {
            Icon(AppIcons.Download, contentDescription = "Download")
        }
    }
}

private fun fmtTime(sec: Double): String {
    val s = sec.toInt()
    return "%d:%02d".format(s / 60, s % 60)
}
