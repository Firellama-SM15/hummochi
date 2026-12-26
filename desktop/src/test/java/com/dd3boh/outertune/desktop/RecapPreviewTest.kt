package com.dd3boh.outertune.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.dd3boh.outertune.desktop.playback.DesktopPlayer.Track
import com.dd3boh.outertune.desktop.stats.ArtistStat
import com.dd3boh.outertune.desktop.stats.Period
import com.dd3boh.outertune.desktop.stats.RecapStage
import com.dd3boh.outertune.desktop.stats.SongStat
import com.dd3boh.outertune.desktop.stats.Summary
import com.dd3boh.outertune.desktop.stats.slidesFor
import com.dd3boh.outertune.desktop.stats.soundtrackFor
import com.dd3boh.outertune.desktop.ui.schemeFor
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** Draws every Recap page to a picture (build/recap-preview) so the look can be checked without opening the app. */
class RecapPreviewTest {
    /** A plain gradient picture standing in for a cover, so the pages with art can be drawn. */
    private val cover: String by lazy {
        val file = File(SignInRetryTest.testHome, "cover.png")
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(600, 600)
        val canvas = surface.canvas
        listOf(0xFF2E7D9A.toInt() to 0f, 0xFFF2B5D4.toInt() to 200f, 0xFFFFE08A.toInt() to 400f).forEach { (color, y) ->
            canvas.drawRect(org.jetbrains.skia.Rect.makeXYWH(0f, y, 600f, 200f), org.jetbrains.skia.Paint().apply { this.color = color })
        }
        file.writeBytes(surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes)
        file.toURI().toString()
    }

    private val songs = listOf(
        "Midnight Drive" to "The Lanterns", "Paper Moons" to "Ada Reyes", "Salt and Honey" to "The Lanterns",
        "Glasshouse" to "Noor", "Slow Tide" to "Ada Reyes", "Kite Season" to "Noor"
    ).mapIndexed { i, (t, a) -> SongStat(Track("id$i", t, a, cover), 42 - i * 6, 9000.0 - i * 900) }

    private val summary = Summary(
        plays = 412, seconds = 9 * 3600.0 + 1500, songCount = 87, artistCount = 34,
        songs = songs,
        artists = listOf("The Lanterns", "Ada Reyes", "Noor", "Kofi Bell", "Miro").mapIndexed { i, n -> ArtistStat(n, 90 - i * 14, 20000.0 - i * 2500, cover) },
        streakDays = 9, busiestDay = LocalDate.of(2026, 12, 6), busiestDaySeconds = 3.1 * 3600,
        favouriteTime = "in the evening", firstDay = LocalDate.of(2026, 1, 3),
    )

    @Test
    fun theSoundtrackIsTheFiveMostPlayedSongsInOrder() {
        val ids = soundtrackFor(summary).map { it.videoId }
        assertEquals(listOf("id0", "id1", "id2", "id3", "id4"), ids)
    }

    @Test
    fun everyPageDrawsAndEndsWithTheSummaryCard() {
        val slides = slidesFor(summary, Period.YEAR)
        assertTrue(slides.last().card != null)
        assertEquals(slides.size, slides.map { it.lead + it.big + it.after }.size)
        val out = File("build/recap-preview").apply { mkdirs() }
        val realHome = System.getProperty("user.home")
        System.setProperty("user.home", SignInRetryTest.testHome)
        try {
            slides.indices.forEach { i ->
                @OptIn(ExperimentalComposeUiApi::class)
                val scene = ImageComposeScene(1200, 800, Density(1f)) {
                    MaterialTheme(colorScheme = schemeFor(0xFFED5564.toInt())) { RecapStage(slides, i, 0.4f) }
                }
                var t = 0L
                var image = scene.render(t)
                repeat(30) {
                    t += 60_000_000L
                    Thread.sleep(60)
                    image = scene.render(t)
                }
                val bytes = image.encodeToData(EncodedImageFormat.PNG)!!.bytes
                File(out, "recap-%02d.png".format(i + 1)).writeBytes(bytes)
                assertTrue("page ${i + 1} drew nothing", bytes.size > 5_000)
                scene.close()
            }
        } finally {
            System.setProperty("user.home", realHome)
        }
    }
}
