package com.dd3boh.outertune.desktop.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.playback.PlaybackLog
import kotlinx.coroutines.CancellationException

private sealed interface LyricsState {
    object Loading : LyricsState
    object None : LyricsState
    object Failed : LyricsState
    data class Ready(val lyrics: Lyrics) : LyricsState
}

/** Lyrics for [track]; timed lyrics follow the song and a clicked line seeks to it. */
@Composable
fun LyricsView(track: DesktopPlayer.Track, modifier: Modifier = Modifier) {
    val duration by DesktopPlayer.durationSec.collectAsState()
    val loading by DesktopPlayer.loading.collectAsState()
    var attempt by remember { mutableStateOf(0) }
    // a new song must never show the previous song's words, not even for a frame
    key(track.videoId) {
        var state by remember { mutableStateOf<LyricsState>(LyricsState.Loading) }
        // the length is needed to pick the right recording, so wait until it is known
        LaunchedEffect(duration > 0, attempt) {
            if (duration <= 0 || state is LyricsState.Ready) return@LaunchedEffect
            state = LyricsState.Loading
            state = try {
                LyricsFetcher.fetch(track.videoId, track.title, track.artist, duration)
                    ?.let { LyricsState.Ready(it) } ?: LyricsState.None
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                PlaybackLog.log("lyrics failed: ${e::class.simpleName}: ${e.message?.take(120)}")
                LyricsState.Failed
            }
        }
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (val s = state) {
                LyricsState.Loading ->
                    if (duration > 0 || loading) CircularProgressIndicator()
                    else Hint("Press play to load the lyrics.")
                LyricsState.None -> Hint("No lyrics found for this song.")
                LyricsState.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Hint("Couldn't load lyrics. Check your connection.")
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { attempt++ }) { Text("Retry") }
                }
                is LyricsState.Ready -> LyricsList(s.lyrics)
            }
        }
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)

@Composable
private fun LyricsList(lyrics: Lyrics) {
    val position by DesktopPlayer.positionSec.collectAsState()
    val current = if (lyrics.synced) {
        lyrics.lines.indexOfLast { it.timeSec != null && it.timeSec <= position + 0.25 }
    } else -1
    val list = rememberLazyListState()

    // keep the current line about a third of the way down
    // (the height is 0 until the first layout, so it is part of the key)
    val height by remember { derivedStateOf { list.layoutInfo.viewportSize.height } }
    LaunchedEffect(current, height) {
        if (current >= 0 && height > 0) list.animateScrollToItem(current, -height / 3)
    }

    LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 16.dp)) {
        itemsIndexed(lyrics.lines) { i, line ->
            val active = i == current
            Text(
                line.text,
                style = if (lyrics.synced) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                // the sung line is bright, the rest faded, as in the Android app
                color = MaterialTheme.colorScheme.onSurface
                    .copy(alpha = if (active || !lyrics.synced) 1f else 0.45f),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(line.timeSec?.let { t -> Modifier.clickable { DesktopPlayer.seekToSeconds(t) } } ?: Modifier)
                    .padding(vertical = 6.dp)
            )
        }
        item {
            Text(
                "Lyrics from ${lyrics.source}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
            )
        }
    }
}
