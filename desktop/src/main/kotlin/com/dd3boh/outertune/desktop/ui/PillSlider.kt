package com.dd3boh.outertune.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The Android app's slider: a thick rounded bar with no handle.
 *
 * [onChange] fires while dragging, [onDone] once on release with the final value.
 * The bar shows the dragged position until then, so playback can't pull it back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PillSlider(
    fraction: Float,
    onDone: (Float) -> Unit,
    modifier: Modifier = Modifier,
    trackHeight: Dp = 10.dp,
    onChange: (Float) -> Unit = {},
) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    val active = MaterialTheme.colorScheme.primary
    val inactive = MaterialTheme.colorScheme.secondaryContainer
    Slider(
        value = (dragged ?: fraction).coerceIn(0f, 1f),
        onValueChange = { dragged = it; onChange(it) },
        onValueChangeFinished = { dragged?.let(onDone); dragged = null },
        modifier = modifier,
        thumb = { Spacer(Modifier.size(0.dp)) },
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(trackHeight)) {
                val stroke = size.height
                // inset by the round ends so they stay inside the width
                val start = Offset(stroke / 2, center.y)
                val length = size.width - stroke
                drawLine(inactive, start, Offset(start.x + length, center.y), stroke, StrokeCap.Round)
                if (state.value > 0f) {
                    drawLine(active, start, Offset(start.x + length * state.value, center.y), stroke, StrokeCap.Round)
                }
            }
        }
    )
}
