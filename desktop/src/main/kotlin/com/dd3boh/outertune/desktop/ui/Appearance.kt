package com.dd3boh.outertune.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dd3boh.outertune.desktop.db.AppDb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** How the app looks, as chosen in Settings. */
object Appearance {
    private const val COLOUR = "theme_colour"
    private const val BLACK = "pure_black"
    private val scope = CoroutineScope(Dispatchers.IO)

    /** A fixed theme colour, or null to follow the album cover. */
    var colour by mutableStateOf<Int?>(null)
        private set
    var pureBlack by mutableStateOf(false)
        private set

    fun load() {
        runCatching {
            AppDb.init()
            colour = AppDb.getSetting(COLOUR)?.toIntOrNull()
            pureBlack = AppDb.getSetting(BLACK) == "true"
        }
    }

    fun chooseColour(value: Int?) {
        colour = value
        scope.launch { runCatching { AppDb.putSetting(COLOUR, value?.toString() ?: "") } }
    }

    fun choosePureBlack(on: Boolean) {
        pureBlack = on
        scope.launch { runCatching { AppDb.putSetting(BLACK, on.toString()) } }
    }
}
