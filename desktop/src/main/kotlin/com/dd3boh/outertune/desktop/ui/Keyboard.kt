package com.dd3boh.outertune.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

/** Which text fields hold the keyboard, so Space can type there instead of pausing. */
object TypingFocus {
    private val focused = mutableSetOf<Any>()
    val active: Boolean get() = focused.isNotEmpty()
    fun set(field: Any, hasFocus: Boolean) {
        if (hasFocus) focused.add(field) else focused.remove(field)
    }
}

/** Every text field needs this. */
@Composable
fun Modifier.typingField(): Modifier {
    val field = remember { Any() }
    // a field that disappears while focused never reports losing it
    DisposableEffect(field) { onDispose { TypingFocus.set(field, false) } }
    return onFocusChanged { TypingFocus.set(field, it.hasFocus) }
}

/**
 * Space = play/pause everywhere, whichever button was clicked last.
 * Takes both key-down and key-up: a focused button "clicks" on key-up.
 */
class SpaceBar(private val toggle: () -> Unit) {
    private var held = false

    fun handle(event: KeyEvent): Boolean {
        if (event.key != Key.Spacebar || TypingFocus.active) return false
        if (event.isMetaPressed || event.isCtrlPressed || event.isAltPressed) return false
        when (event.type) {
            KeyEventType.KeyDown -> if (!held) { held = true; toggle() } // holding it toggles once
            KeyEventType.KeyUp -> held = false
        }
        return true
    }
}
