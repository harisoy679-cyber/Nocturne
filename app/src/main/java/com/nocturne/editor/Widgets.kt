package com.nocturne.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Slider tipis; untuk rentang -1..1 isinya mulai dari tengah. Ketuk dua kali untuk reset.
@Composable
fun ModernSlider(value: Float, onChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>) {
    val change by rememberUpdatedState(onChange)
    fun at(x: Float, width: Int, pad: Float): Float {
        val t = ((x - pad) / (width - 2 * pad)).coerceIn(0f, 1f)
        return range.start + t * (range.endInclusive - range.start)
    }
    Canvas(Modifier.fillMaxWidth().height(36.dp)
        .pointerInput(range) {
            detectHorizontalDragGestures { event, _ -> change(at(event.position.x, size.width, 10.dp.toPx())) }
        }
        .pointerInput(range) {
            detectTapGestures(onDoubleTap = { change(0f) }, onTap = { change(at(it.x, size.width, 10.dp.toPx())) })
        }
    ) {
        val pad = 10.dp.toPx()
        fun xOf(v: Float) = pad + (v - range.start) / (range.endInclusive - range.start) * (size.width - 2 * pad)
        val y = size.height / 2
        drawLine(Color(0xFF3A3A3A), Offset(pad, y), Offset(size.width - pad, y), 3.dp.toPx(), StrokeCap.Round)
        drawLine(Color(0xFFEDEDED), Offset(xOf(0f), y), Offset(xOf(value), y), 3.dp.toPx(), StrokeCap.Round)
        drawCircle(Color.White, 9.dp.toPx(), Offset(xOf(value), y))
    }
}

// Menu bawah berbentuk pil
@Composable
fun PillTabs(names: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Color(0xFF1F1F1F)).horizontalScroll(rememberScrollState())
        .padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEachIndexed { i, name ->
            val on = i == selected
            Text(name, Modifier.clip(CircleShape).background(if (on) Color.White else Color(0xFF2C2C2C))
                .clickable { onSelect(i) }.padding(horizontal = 18.dp, vertical = 9.dp),
                color = if (on) Color.Black else Color(0xFFBDBDBD), fontSize = 13.sp)
        }
    }
}
