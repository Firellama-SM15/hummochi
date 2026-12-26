package com.dd3boh.outertune.desktop.stats

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.ui.AppIcons
import com.dd3boh.outertune.desktop.ui.cardThumbnail
import com.dd3boh.outertune.desktop.ui.hqThumbnail
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The story-style look back: one big fact per page, with your own top songs playing behind it.
 * Tap or use the arrow keys to move; Esc closes it.
 */
object Recap {
    var slides by mutableStateOf<List<Slide>>(emptyList())
        private set
    var index by mutableStateOf(0)

    /** The songs this Recap started playing, so closing it knows what to stop. */
    private var soundtrack: List<DesktopPlayer.Track> = emptyList()

    val isOpen: Boolean get() = slides.isNotEmpty()

    fun open(summary: Summary, period: Period) {
        slides = slidesFor(summary, period)
        index = 0
        soundtrack = soundtrackFor(summary)
        // your own top songs, the top one first, like the Recap you'd get from YouTube Music
        if (soundtrack.isNotEmpty()) DesktopPlayer.play(soundtrack, 0)
    }

    /** [keepPlaying]: leave the music on, for "Keep listening" on the last page. */
    fun close(keepPlaying: Boolean = false) {
        slides = emptyList()
        val ours = soundtrack
        soundtrack = emptyList()
        val stillOurs = DesktopPlayer.currentTrack.value?.videoId in ours.map { it.videoId }
        if (!keepPlaying && stillOurs && DesktopPlayer.isPlaying.value) DesktopPlayer.togglePlayPause()
    }

    fun next() {
        if (index < slides.lastIndex) index++
    }

    fun back() {
        if (index > 0) index--
    }
}

/** The five most played songs, most played first. */
internal fun soundtrackFor(s: Summary): List<DesktopPlayer.Track> = s.songs.take(5).map { it.track }

/** One line of a top-five list. */
data class RankRow(val name: String, val detail: String, val art: String? = null, val round: Boolean = false)

/** The closing card that sums the Recap up. */
data class RecapCard(
    val title: String,
    val artist: String,
    val art: String?,
    val topArtist: String?,
    val minutes: Int,
    val songs: Int,
    val artists: Int,
    val period: String,
)

data class Slide(
    val lead: String,
    val big: String,
    val after: String = "",
    val art: String? = null,
    val round: Boolean = false,
    val rows: List<RankRow> = emptyList(),
    /** A number that counts up, shown instead of [big]. */
    val countTo: Int? = null,
    /** Set on the last page. */
    val card: RecapCard? = null,
)

internal fun slidesFor(s: Summary, period: Period): List<Slide> = buildList {
    val day = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
    add(Slide("Your", "Recap", period.label.lowercase() + ". Your top songs play while you look."))
    val minutes = (s.seconds / 60).toInt()
    if (minutes > 0) add(Slide("You listened for", "", "minutes", countTo = minutes))
    add(Slide("You played", "", "different songs by ${s.artistCount} artists", countTo = s.songCount))
    s.songs.firstOrNull()?.let {
        add(Slide("Your top song", it.track.title, "${it.track.artist.orEmpty()}\nPlayed ${if (it.plays == 1) "once" else "${it.plays} times"}", art = it.track.thumbnail))
    }
    s.artists.firstOrNull()?.let {
        add(Slide("Your top artist", it.name, plays(it.plays), art = it.thumbnail, round = true))
    }
    if (s.songs.size > 1) add(
        Slide("Your top songs", "", rows = s.songs.take(5).map { RankRow(it.track.title, plays(it.plays), it.track.thumbnail) })
    )
    if (s.artists.size > 1) add(
        Slide("Your top artists", "", rows = s.artists.take(5).map { RankRow(it.name, plays(it.plays), it.thumbnail, round = true) })
    )
    s.favouriteTime?.let { add(Slide("You mostly listen", it)) }
    s.busiestDay?.let {
        val m = (s.busiestDaySeconds / 60).toInt()
        add(Slide("Your biggest day was", it.format(day), if (m > 0) "$m minutes of music" else ""))
    }
    if (s.streakDays > 1) add(Slide("Your longest streak", "", "days of music in a row", countTo = s.streakDays))
    val top = s.songs.firstOrNull()
    add(
        Slide(
            "That was your", "Recap", "It keeps counting. Come back any time.",
            card = RecapCard(
                title = top?.track?.title.orEmpty(),
                artist = top?.track?.artist.orEmpty(),
                art = top?.track?.thumbnail,
                topArtist = s.artists.firstOrNull()?.name,
                minutes = minutes,
                songs = s.songCount,
                artists = s.artistCount,
                period = period.label,
            )
        )
    )
}

private const val SLIDE_MS = 7000

@Composable
fun RecapOverlay(modifier: Modifier = Modifier) {
    val slides = Recap.slides
    if (slides.isEmpty()) return
    val index = Recap.index.coerceIn(0, slides.lastIndex)
    val progress = remember { Animatable(0f) }
    LaunchedEffect(index, slides) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(SLIDE_MS, easing = LinearEasing))
        Recap.next()
    }
    RecapStage(slides, index, progress.value, modifier)
}

/** The Recap's look, separate from its state so it can be drawn on its own. */
@Composable
internal fun RecapStage(slides: List<Slide>, index: Int, progress: Float, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    // text and icons on this page always read against the dark backdrop
    CompositionLocalProvider(LocalContentColor provides c.onSurface) {
    Box(
        modifier
            .background(c.surface)
            // left third goes back, the rest goes on
            .pointerInput(Unit) { detectTapGestures { if (it.x < size.width / 3) Recap.back() else Recap.next() } }
    ) {
        Backdrop(slides.getOrNull(index)?.art, index)
        AnimatedContent(
            targetState = index,
            transitionSpec = {
                (fadeIn(tween(450)) + slideInVertically(tween(450)) { it / 10 } + scaleIn(tween(450), initialScale = 0.97f)) togetherWith
                    fadeOut(tween(180))
            },
            modifier = Modifier.fillMaxSize(),
        ) { i -> slides.getOrNull(i)?.let { SlidePage(it) } }

        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            slides.indices.forEach { i ->
                val filled = when {
                    i < index -> 1f
                    i == index -> progress
                    else -> 0f
                }
                Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(c.onSurface.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxWidth(filled).height(4.dp).background(c.onSurface))
                }
            }
        }
        NowPlayingChip(Modifier.align(Alignment.TopStart).padding(top = 32.dp, start = 16.dp))
        IconButton(onClick = { Recap.close() }, modifier = Modifier.align(Alignment.TopEnd).padding(top = 28.dp, end = 12.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Close recap")
        }
        Text(
            "HUMMOCHI RECAP",
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 3.sp, fontWeight = FontWeight.Bold),
            color = c.onSurface.copy(alpha = 0.4f),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
        )
    }
    }
}

/** The song playing behind the Recap; click it to pause or resume the music. */
@Composable
private fun NowPlayingChip(modifier: Modifier) {
    val track by DesktopPlayer.currentTrack.collectAsState()
    val playing by DesktopPlayer.isPlaying.collectAsState()
    val title = track?.title ?: return
    val c = MaterialTheme.colorScheme
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(c.surface.copy(alpha = 0.55f))
            .clickable { DesktopPlayer.togglePlayPause() }
            .padding(start = 8.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (playing) AppIcons.Pause else Icons.Default.PlayArrow,
            contentDescription = if (playing) "Pause the music" else "Play the music",
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 280.dp))
    }
}

/** A slowly drifting glow, tinted by the app's colours (which follow the song that is playing), over the page's own cover. */
@Composable
private fun Backdrop(art: String?, page: Int) {
    val c = MaterialTheme.colorScheme
    val drift = rememberInfiniteTransition(label = "drift")
    val a by drift.animateFloat(0f, 1f, infiniteRepeatable(tween(15000, easing = LinearEasing), RepeatMode.Reverse), label = "a")
    val b by drift.animateFloat(0f, 1f, infiniteRepeatable(tween(21000, easing = LinearEasing), RepeatMode.Reverse), label = "b")
    val tints = listOf(c.primary, c.tertiary, c.secondary)
    Box(Modifier.fillMaxSize()) {
        Crossfade(art, animationSpec = tween(600), modifier = Modifier.fillMaxSize()) { url ->
            if (url != null) AsyncImage(
                model = cardThumbnail(url),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(60.dp).alpha(0.45f),
            )
        }
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension * 0.7f
            fun glow(color: Color, x: Float, y: Float, alpha: Float) = drawCircle(
                Brush.radialGradient(listOf(color.copy(alpha = alpha), Color.Transparent), center = Offset(x, y), radius = r),
                radius = r,
                center = Offset(x, y),
            )
            glow(tints[page % 3], size.width * (0.15f + 0.45f * a), size.height * (0.2f + 0.3f * b), 0.55f)
            glow(tints[(page + 1) % 3], size.width * (0.85f - 0.4f * b), size.height * (0.8f - 0.3f * a), 0.45f)
            // keeps the text readable over a busy cover
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, c.surface.copy(alpha = 0.7f))))
        }
    }
}

@Composable
private fun SlidePage(slide: Slide) {
    val c = MaterialTheme.colorScheme
    val counted = remember(slide) { Animatable(0f) }
    LaunchedEffect(slide) { slide.countTo?.let { counted.animateTo(it.toFloat(), tween(1600)) } }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 72.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            slide.lead.uppercase(),
            style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 4.sp, fontWeight = FontWeight.Bold),
            color = c.onSurface.copy(alpha = 0.8f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        if (slide.art != null) {
            Art(slide.art, 250.dp, slide.round)
            Spacer(Modifier.height(24.dp))
        }
        val big = if (slide.countTo != null) counted.value.toInt().toString() else slide.big
        if (big.isNotEmpty()) Text(
            big,
            style = (
                when {
                    slide.countTo != null -> MaterialTheme.typography.displayLarge.copy(fontSize = 128.sp, lineHeight = 132.sp)
                    slide.art == null -> MaterialTheme.typography.displayLarge.copy(fontSize = 84.sp, lineHeight = 90.sp)
                    else -> MaterialTheme.typography.headlineLarge
                }
                ).copy(fontWeight = FontWeight.Black),
            color = c.primary,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        slide.rows.forEachIndexed { i, row -> RankLine(i, row) }
        if (slide.after.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text(slide.after, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, color = c.onSurface.copy(alpha = 0.9f))
        }
        slide.card?.let {
            Spacer(Modifier.height(24.dp))
            SummaryCard(it)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { Recap.close(keepPlaying = true) }) { Text("Keep listening") }
                TextButton(onClick = { Recap.close() }) { Text("Close") }
            }
        }
    }
}

/** One place of a top-five list; each slides in a moment after the one above. */
@Composable
private fun RankLine(i: Int, row: RankRow) {
    val c = MaterialTheme.colorScheme
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(150L + 130L * i); shown = true }
    AnimatedVisibility(shown, enter = fadeIn(tween(400)) + slideInHorizontally(tween(400)) { it / 8 }) {
        Row(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(vertical = 5.dp)
                .clip(RoundedCornerShape(18.dp)).background(c.surface.copy(alpha = 0.6f)).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${i + 1}",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Black),
                color = c.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(40.dp),
            )
            Cover(row.art, 48.dp, row.round)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(row.name, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(row.detail, style = MaterialTheme.typography.bodySmall, color = c.onSurface.copy(alpha = 0.7f))
            }
        }
    }
}

/** The page you'd screenshot: your top song, top artist and totals on one card. */
@Composable
private fun SummaryCard(card: RecapCard) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.widthIn(max = 460.dp).fillMaxWidth()
            .shadow(20.dp, RoundedCornerShape(28.dp))
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(c.primaryContainer, c.secondaryContainer)))
            .padding(22.dp)
    ) {
        if (card.title.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(card.art, 92.dp, false)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("TOP SONG", style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp, fontWeight = FontWeight.Bold), color = c.onPrimaryContainer.copy(alpha = 0.7f))
                Text(card.title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black), color = c.onPrimaryContainer, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(card.artist, style = MaterialTheme.typography.bodyMedium, color = c.onPrimaryContainer.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        card.topArtist?.let {
            Spacer(Modifier.height(14.dp))
            Text("TOP ARTIST", style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp, fontWeight = FontWeight.Bold), color = c.onPrimaryContainer.copy(alpha = 0.7f))
            Text(it, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = c.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Total("${card.minutes}", "minutes")
            Total("${card.songs}", "songs")
            Total("${card.artists}", "artists")
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "Hummochi Recap  \u00B7  ${card.period}",
            style = MaterialTheme.typography.labelMedium,
            color = c.onPrimaryContainer.copy(alpha = 0.6f),
        )
    }
}

@Composable
private fun Total(value: String, label: String) {
    val c = MaterialTheme.colorScheme
    Column {
        Text(value, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Black), color = c.onPrimaryContainer)
        Text(label, style = MaterialTheme.typography.bodySmall, color = c.onPrimaryContainer.copy(alpha = 0.75f))
    }
}

@Composable
private fun Art(url: String, size: Dp, round: Boolean) {
    val shape = if (round) CircleShape else RoundedCornerShape(22.dp)
    Box(Modifier.size(size).shadow(28.dp, shape).clip(shape)) { Cover(url, size, round, hq = true) }
}

@Composable
private fun Cover(url: String?, size: Dp, round: Boolean, hq: Boolean = false) {
    val placeholder = ColorPainter(MaterialTheme.colorScheme.surfaceVariant)
    AsyncImage(
        model = if (hq) hqThumbnail(url) else cardThumbnail(url),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        error = placeholder,
        fallback = placeholder,
        modifier = Modifier.size(size).clip(if (round) CircleShape else RoundedCornerShape(if (hq) 22.dp else 12.dp)),
    )
}
