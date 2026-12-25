package com.nocturne.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

// Pasangan indeks slider dan nilainya
val PRESETS = listOf(
    "Bima Sakti" to mapOf(1 to 0.35f, 2 to -0.2f, 5 to -0.25f, 6 to -0.15f, 9 to 0.35f, SHARP to 0.25f),
    "Nebula" to mapOf(1 to 0.25f, 3 to 0.2f, 8 to 0.2f, 9 to 0.4f, STARS to 0.5f),
    "Malam berbulan" to mapOf(2 to -0.4f, 3 to 0.3f, 6 to -0.25f, 8 to -0.15f),
    "Hitam putih" to mapOf(1 to 0.4f, 8 to -1f, 9 to 0f, VIGNETTE to -0.3f),
)

// Kanvas foto: cubit untuk zoom, geser, dan histogram di pojok
@Composable
fun PhotoCanvas(bitmap: Bitmap, modifier: Modifier) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val bins by produceState(emptyList<Float>(), bitmap) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val counts = IntArray(64)
        for (y in 0 until bitmap.height step 4) for (x in 0 until bitmap.width step 4) {
            val p = bitmap.getPixel(x, y)
            counts[((p shr 16 and 255) * 54 + (p shr 8 and 255) * 183 + (p and 255) * 19) / 256 / 4]++
        }
        val max = maxOf(1, counts.max()).toFloat()
        counts.map { kotlin.math.sqrt(it / max) }
        }
    }
    Box(modifier.clipToBounds().background(Color(0xFF121212)).pointerInput(Unit) {
        detectTransformGestures { _, move, scale, _ ->
            zoom = (zoom * scale).coerceIn(1f, 8f)
            val limit = Offset(size.width * (zoom - 1) / 2, size.height * (zoom - 1) / 2)
            val next = pan + move
            pan = Offset(next.x.coerceIn(-limit.x, limit.x), next.y.coerceIn(-limit.y, limit.y))
        }
    }) {
        Image(bitmap.asImageBitmap(), "Foto", Modifier.fillMaxSize().graphicsLayer(
            scaleX = zoom, scaleY = zoom, translationX = pan.x, translationY = pan.y))
        Canvas(Modifier.align(Alignment.TopEnd).padding(8.dp).size(96.dp, 44.dp).background(Color(0x99000000))) {
            val w = size.width / bins.size
            bins.forEachIndexed { i, h ->
                drawRect(Color.White, Offset(i * w, size.height * (1 - h)), Size(w, size.height * h), alpha = 0.7f)
            }
        }
    }
}
