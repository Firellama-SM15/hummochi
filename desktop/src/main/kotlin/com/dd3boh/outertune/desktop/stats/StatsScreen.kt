package com.dd3boh.outertune.desktop.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.desktop.db.AppDb
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.ui.MediaRow
import com.dd3boh.outertune.desktop.ui.SectionHeading
import com.dd3boh.outertune.desktop.ui.TrackMenuButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private var chosenPeriod by mutableStateOf(Period.MONTH)

@Composable
fun StatsScreen() {
    var listens by remember { mutableStateOf<List<Listen>>(emptyList()) }
    LaunchedEffect(Unit) {
        listens = withContext(Dispatchers.IO) {
            Listens.flush()
            runCatching { AppDb.init(); AppDb.allListens() }.getOrDefault(emptyList())
        }
    }
    val period = chosenPeriod
    val summary = remember(listens, period) { summarize(listens, period) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Period.entries.forEach { p ->
                        FilterChip(selected = period == p, onClick = { chosenPeriod = p }, label = { Text(p.label) })
                        Spacer(Modifier.width(8.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    Button(enabled = summary.plays > 0, onClick = { Recap.open(summary, period) }) { Text("Play your Recap") }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Figure("${(summary.seconds / 60).toInt()}", "minutes", Modifier.weight(1f))
                    Figure("${summary.plays}", "plays", Modifier.weight(1f))
                    Figure("${summary.songCount}", "songs", Modifier.weight(1f))
                    Figure("${summary.artistCount}", "artists", Modifier.weight(1f))
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Counts what you play on this Mac. A song counts after 30 seconds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
            }
        }
        if (summary.plays == 0) {
            item { Text("Nothing played in this period yet.", Modifier.padding(16.dp)) }
        } else {
            item { SectionHeading("Top songs", Modifier.padding(horizontal = 16.dp)) }
            val top = summary.songs.take(20)
            itemsIndexed(top) { i, s ->
                MediaRow(
                    title = "${i + 1}.  ${s.track.title}",
                    subtitle = "${s.track.artist.orEmpty()} · ${plays(s.plays)}",
                    thumbnail = s.track.thumbnail,
                    onClick = { DesktopPlayer.play(top.map { it.track }, i) },
                    trailing = { TrackMenuButton(track = s.track) }
                )
            }
            item { Spacer(Modifier.height(16.dp)); SectionHeading("Top artists", Modifier.padding(horizontal = 16.dp)) }
            itemsIndexed(summary.artists.take(10)) { i, a ->
                MediaRow(
                    title = "${i + 1}.  ${a.name}",
                    subtitle = plays(a.plays) + if (a.seconds >= 60) " · ${(a.seconds / 60).toInt()} min" else "",
                    thumbnail = a.thumbnail,
                    round = true,
                    onClick = {}
                )
            }
        }
    }
}

internal fun plays(n: Int) = if (n == 1) "1 play" else "$n plays"

@Composable
private fun Figure(value: String, label: String, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(16.dp)
    ) {
        Text(
            value,
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.primary
        )
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}
