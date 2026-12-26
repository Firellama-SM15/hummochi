package com.dd3boh.outertune.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.dd3boh.outertune.desktop.Dest
import com.dd3boh.outertune.desktop.Nav
import com.dd3boh.outertune.desktop.account.Account
import com.dd3boh.outertune.desktop.account.Likes
import com.dd3boh.outertune.desktop.local.isLocalId
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import com.dd3boh.outertune.desktop.screens.Browse
import com.dd3boh.outertune.desktop.stats.Recap

/** What the keys do, as listed in Settings. */
val SHORTCUT_HELP = listOf(
    "Space" to "Play or pause",
    "\u2318 \u2192  /  \u2318 \u2190" to "Next or previous song",
    "\u2318 \u2191  /  \u2318 \u2193" to "Volume up or down",
    "\u2318 F" to "Search",
    "\u2318 L" to "Like the current song",
    "\u2318 1 to \u2318 6" to "Home, Search, Library, Queue, Stats, Settings",
    "Esc" to "Close the player, Recap or page",
)

class Shortcuts {
    fun handle(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        if (Recap.isOpen) {
            when (event.key) {
                Key.Escape -> Recap.close()
                Key.DirectionRight -> Recap.next()
                Key.DirectionLeft -> Recap.back()
                else -> return false
            }
            return true
        }
        if (event.key == Key.Escape) {
            return when {
                Nav.playerExpanded -> { Nav.playerExpanded = false; true }
                Browse.stack.isNotEmpty() -> { Browse.back(); true }
                else -> false
            }
        }
        if (!event.isMetaPressed) return false
        val typing = TypingFocus.active // there the arrows move the cursor
        val tabs = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six)
        when (event.key) {
            Key.DirectionRight -> if (typing) return false else DesktopPlayer.next()
            Key.DirectionLeft -> if (typing) return false else DesktopPlayer.previous()
            Key.DirectionUp -> if (typing) return false else volume(10f)
            Key.DirectionDown -> if (typing) return false else volume(-10f)
            Key.F -> { Nav.go(Dest.SEARCH); Nav.focusSearch++ }
            Key.L -> {
                val id = DesktopPlayer.currentTrack.value?.videoId
                if (id != null && !id.isLocalId && Account.session.value != null) Likes.toggle(id)
            }
            in tabs -> Nav.go(Dest.entries[tabs.indexOf(event.key)])
            else -> return false
        }
        return true
    }

    private fun volume(change: Float) {
        DesktopPlayer.setVolume(DesktopPlayer.volume.value + change)
        DesktopPlayer.saveVolume()
    }
}
