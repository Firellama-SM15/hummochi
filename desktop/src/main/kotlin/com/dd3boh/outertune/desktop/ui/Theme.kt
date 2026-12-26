package com.dd3boh.outertune.desktop.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.toBitmap
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.google.material.color.hct.Hct
import com.google.material.color.quantize.QuantizerCelebi
import com.google.material.color.scheme.SchemeTonalSpot
import com.google.material.color.score.Score
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The Android app's colour when nothing is playing. */
private const val DEFAULT_SEED = 0xFFED5564.toInt()

/** Like the Android app: the whole app takes its colours from the current cover. */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val track by DesktopPlayer.currentTrack.collectAsState()
    val url = rowThumbnail(track?.thumbnail)
    // the old colour stays until the new cover is read, so songs don't flash red
    val seed by produceState(DEFAULT_SEED, url) {
        value = url?.let { withContext(Dispatchers.IO) { coverColor(it) } } ?: DEFAULT_SEED
    }
    val chosen = Appearance.colour ?: seed
    val black = Appearance.pureBlack
    MaterialTheme(colorScheme = remember(chosen, black) { schemeFor(chosen).let { if (black) it.onBlack() else it } }, content = content)
}

private fun ColorScheme.onBlack() = copy(
    background = Color.Black, surface = Color.Black, surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black, surfaceContainer = Color.Black,
)

/** The most "theme-worthy" colour of an image, chosen the way Android chooses it. */
internal suspend fun coverColor(url: String): Int? = runCatching {
    val context = PlatformContext.INSTANCE
    val image = SingletonImageLoader.get(context)
        .execute(ImageRequest.Builder(context).data(url).size(100).build())
        .image ?: return null
    val bitmap = image.toBitmap()
    val pixels = IntArray(bitmap.width * bitmap.height) { bitmap.getColor(it % bitmap.width, it / bitmap.width) }
    Score.score(QuantizerCelebi.quantize(pixels, 128)).firstOrNull()
}.getOrNull()

internal fun schemeFor(seed: Int): ColorScheme {
    val s = SchemeTonalSpot(Hct.fromInt(seed), true, 0.0)
    fun c(argb: Int) = Color(argb)
    return darkColorScheme(
        primary = c(s.primary), onPrimary = c(s.onPrimary),
        primaryContainer = c(s.primaryContainer), onPrimaryContainer = c(s.onPrimaryContainer),
        inversePrimary = c(s.inversePrimary),
        secondary = c(s.secondary), onSecondary = c(s.onSecondary),
        secondaryContainer = c(s.secondaryContainer), onSecondaryContainer = c(s.onSecondaryContainer),
        tertiary = c(s.tertiary), onTertiary = c(s.onTertiary),
        tertiaryContainer = c(s.tertiaryContainer), onTertiaryContainer = c(s.onTertiaryContainer),
        background = c(s.background), onBackground = c(s.onBackground),
        surface = c(s.surface), onSurface = c(s.onSurface),
        surfaceVariant = c(s.surfaceVariant), onSurfaceVariant = c(s.onSurfaceVariant),
        surfaceTint = c(s.primary),
        inverseSurface = c(s.inverseSurface), inverseOnSurface = c(s.inverseOnSurface),
        error = c(s.error), onError = c(s.onError),
        errorContainer = c(s.errorContainer), onErrorContainer = c(s.onErrorContainer),
        outline = c(s.outline), outlineVariant = c(s.outlineVariant), scrim = c(s.scrim),
        surfaceBright = c(s.surfaceBright), surfaceDim = c(s.surfaceDim),
        surfaceContainer = c(s.surfaceContainer), surfaceContainerHigh = c(s.surfaceContainerHigh),
        surfaceContainerHighest = c(s.surfaceContainerHighest),
        surfaceContainerLow = c(s.surfaceContainerLow), surfaceContainerLowest = c(s.surfaceContainerLowest),
    )
}
