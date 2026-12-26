package com.dd3boh.outertune.desktop.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val HANDLE = 48.dp

/**
 * A list whose rows can be dragged by their [DragHandle] (at the right edge).
 * The held row follows the pointer while the others slide out of its way.
 * [onMove] must reorder [items]; [onDrop] is called once when the row is let go.
 */
@Composable
fun <T> ReorderableList(
    items: List<T>,
    id: (T) -> String,
    onMove: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onDrop: () -> Unit = {},
    row: @Composable (index: Int, item: T) -> Unit,
) {
    // a song can be in the list twice, so its key also says which copy it is
    val keys = remember(items) {
        val seen = HashMap<String, Int>()
        items.map { val n = seen.merge(id(it), 1, Int::plus); "${id(it)}#$n" }
    }
    val latestKeys by rememberUpdatedState(keys)
    val move by rememberUpdatedState(onMove)
    val drop by rememberUpdatedState(onDrop)

    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var held by remember { mutableStateOf<String?>(null) }
    var pointer by remember { mutableFloatStateOf(0f) }
    var grab by remember { mutableFloatStateOf(0f) } // where inside the row it was picked up
    var dropped by remember { mutableStateOf<String?>(null) }
    val settle = remember { Animatable(0f) }
    var movedFrom by remember { mutableStateOf<List<String>?>(null) }

    fun infoOf(key: String?) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
    fun lift() = infoOf(held)?.let { pointer - grab - it.offset } ?: 0f

    fun follow() {
        val key = held ?: return
        val me = infoOf(key) ?: return
        val now = latestKeys
        val from = now.indexOf(key)
        // wait until the screen has caught up with the last move
        if (now === movedFrom || me.index != from) return
        val middle = (pointer - grab + me.size / 2f)
        val to = list.layoutInfo.visibleItemsInfo
            .firstOrNull { middle >= it.offset && middle < it.offset + it.size }
            ?.index?.takeIf { it < now.size } ?: return
        if (to == from) return
        // moving the first visible row would drag the scroll position with it
        val top = list.firstVisibleItemIndex
        val offset = list.firstVisibleItemScrollOffset
        movedFrom = now
        move(from, to)
        list.requestScrollToItem(top, offset)
    }

    fun release() {
        val key = held ?: return
        val from = lift()
        dropped = key
        held = null
        scope.launch {
            settle.snapTo(from)
            settle.animateTo(0f)
            dropped = null
        }
        drop()
    }

    // catches up after each move, and scrolls along near the top or bottom edge
    LaunchedEffect(held) {
        while (held != null) {
            val height = list.layoutInfo.viewportSize.height
            val step = when {
                pointer < 48f -> -12f
                pointer > height - 48f -> 12f
                else -> 0f
            }
            if (step != 0f) list.scrollBy(step)
            follow()
            delay(16)
        }
    }

    LazyColumn(
        state = list,
        // the gesture sits on the whole list, so it survives the rows moving under it
        modifier = modifier.pointerInput(enabled) {
            if (!enabled) return@pointerInput
            // picked up where the button went down, so a quick flick can't grab a neighbour
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val y = down.position.y
                if (down.position.x < size.width - HANDLE.toPx()) return@awaitEachGesture
                val row = list.layoutInfo.visibleItemsInfo
                    .firstOrNull { y >= it.offset && y < it.offset + it.size }
                    ?.takeIf { it.index < latestKeys.size } ?: return@awaitEachGesture
                pointer = y
                grab = y - row.offset
                movedFrom = null
                held = row.key as String
                try {
                    drag(down.id) { change ->
                        change.consume()
                        pointer = change.position.y
                        follow()
                    }
                } finally {
                    release()
                }
            }
        }
    ) {
        itemsIndexed(items, key = { i, _ -> keys[i] }) { i, item ->
            val key = keys[i]
            val raised = key == held || key == dropped
            Box(
                (if (raised) Modifier.zIndex(1f) else Modifier.animateItem(
                    fadeInSpec = null,
                    fadeOutSpec = null,
                    placementSpec = spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset(1, 1)),
                ))
                    .graphicsLayer {
                        translationY = when (key) {
                            held -> lift()
                            dropped -> settle.value
                            else -> 0f
                        }
                    }
                    .shadow(if (raised) 8.dp else 0.dp)
                    .background(if (raised) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surface)
            ) {
                row(i, item)
            }
        }
        item(key = "end") { Spacer(Modifier.height(24.dp)) }
    }
}

/** The phone's "=" grip. */
@Composable
fun DragHandle() {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    // the empty click keeps a press on the grip from playing the song
    Canvas(
        Modifier.padding(start = 8.dp).size(width = 24.dp, height = 24.dp)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = null, indication = null) {}
    ) {
        for (y in listOf(0.4f, 0.6f)) {
            drawLine(color, Offset(4.dp.toPx(), size.height * y), Offset(size.width - 4.dp.toPx(), size.height * y), 2.dp.toPx())
        }
    }
}
