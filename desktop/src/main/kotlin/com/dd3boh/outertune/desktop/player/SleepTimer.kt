package com.dd3boh.outertune.desktop.player

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.dd3boh.outertune.desktop.playback.DesktopPlayer
import kotlinx.coroutines.delay

@Composable
fun SleepTimerButton() {
    val at by DesktopPlayer.sleepAt.collectAsState()
    val afterSong by DesktopPlayer.sleepAfterSong.collectAsState()
    var open by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(at) {
        while (at != null) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val label = at?.let { "Stops in ${((it - now).coerceAtLeast(0) + 59_999) / 60_000} min" }
        ?: if (afterSong) "Stops after this song" else "Sleep timer"

    Box {
        TextButton(onClick = { open = true }) { Text(label) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun Entry(text: String, action: () -> Unit) {
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; action() })
            }
            if (at != null || afterSong) Entry("Turn off") { DesktopPlayer.cancelSleep() }
            for (minutes in listOf(15, 30, 45, 60, 90)) Entry("$minutes minutes") { DesktopPlayer.sleepIn(minutes.toDouble()) }
            Entry("End of this song") { DesktopPlayer.sleepAfterThisSong() }
        }
    }
}
