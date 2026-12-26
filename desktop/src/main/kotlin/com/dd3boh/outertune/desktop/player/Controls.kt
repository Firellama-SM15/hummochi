package com.dd3boh.outertune.desktop.player

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.playback.RepeatMode
import com.dd3boh.outertune.desktop.ui.AppIcons
import com.dd3boh.outertune.desktop.ui.PillSlider

/** Bright when on, faded when off, as in the Android app. */
@Composable
fun ShuffleButton() {
    val on by DesktopPlayer.shuffle.collectAsState()
    IconButton(onClick = { DesktopPlayer.toggleShuffle() }) {
        Icon(
            AppIcons.ShuffleArrows,
            contentDescription = if (on) "Shuffle on" else "Shuffle off",
            tint = toggleTint(on)
        )
    }
}

/** Cycles off, whole queue, one song. */
@Composable
fun RepeatButton() {
    val mode by DesktopPlayer.repeat.collectAsState()
    IconButton(onClick = { DesktopPlayer.cycleRepeat() }) {
        Icon(
            if (mode == RepeatMode.ONE) AppIcons.RepeatArrowsOne else AppIcons.RepeatArrows,
            contentDescription = when (mode) {
                RepeatMode.OFF -> "Repeat off"
                RepeatMode.ALL -> "Repeating the queue"
                RepeatMode.ONE -> "Repeating this song"
            },
            tint = toggleTint(mode != RepeatMode.OFF)
        )
    }
}

@Composable
private fun toggleTint(on: Boolean) = MaterialTheme.colorScheme.onSurface.copy(alpha = if (on) 1f else 0.35f)

/** The app's own volume, on top of the Mac's. */
@Composable
fun VolumeControl(width: Dp) {
    val volume by DesktopPlayer.volume.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            AppIcons.VolumeUp,
            contentDescription = "Volume",
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(8.dp))
        PillSlider(
            fraction = volume / 100f,
            onChange = { DesktopPlayer.setVolume(it * 100f) },
            onDone = { DesktopPlayer.saveVolume() },
            trackHeight = 6.dp,
            modifier = Modifier.width(width)
        )
    }
}
