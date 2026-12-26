package com.dd3boh.outertune.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import kotlinx.coroutines.delay

/** A section title, large and in the cover's colour, as on the phone. */
@Composable
fun SectionHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

/** Is this the song that is loaded in the player? */
@Composable
fun isCurrentSong(videoId: String): Boolean {
    val current by DesktopPlayer.currentTrack.collectAsState()
    return current?.videoId == videoId
}

/**
 * The Android app's list row: cover, bold title, small second line.
 * The [current] one sits in a filled box with moving bars over its cover.
 */
@Composable
fun MediaRow(
    title: String,
    subtitle: String,
    thumbnail: String?,
    onClick: () -> Unit,
    current: Boolean = false,
    round: Boolean = false,
    trailing: @Composable () -> Unit = {},
) {
    val shape = if (round) CircleShape else RoundedCornerShape(6.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .height(64.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (current) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp)
    ) {
        Box(Modifier.size(48.dp).clip(shape)) {
            val placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceContainerHighest)
            AsyncImage(
                model = rowThumbnail(thumbnail),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                placeholder = placeholder,
                error = placeholder,
                fallback = placeholder
            )
            if (current) PlayingBars()
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        trailing()
    }
}

/** Three bars that jump while music plays. A few steps a second, to stay light on the CPU. */
@Composable
private fun PlayingBars() {
    val playing by DesktopPlayer.isPlaying.collectAsState()
    var step by remember { mutableIntStateOf(0) }
    LaunchedEffect(playing) {
        while (playing) {
            delay(200)
            step++
        }
    }
    Canvas(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f))) {
        val width = 4.dp.toPx()
        val gap = 7.dp.toPx()
        val bottom = size.height * 0.7f
        for (bar in 0..2) {
            val level = if (playing) LEVELS[(step + bar * 3) % LEVELS.size] else 0.1f
            val x = center.x + (bar - 1) * gap
            drawLine(
                Color.White, Offset(x, bottom), Offset(x, bottom - size.height * 0.4f * level),
                width, StrokeCap.Round
            )
        }
    }
}

private val LEVELS = floatArrayOf(0.3f, 0.8f, 0.5f, 1f, 0.4f, 0.7f, 0.2f, 0.9f)
