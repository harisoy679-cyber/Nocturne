package com.nocturne.editor

import android.graphics.Bitmap
import kotlin.math.abs

val PROCESSES = listOf("Auto Stretch (STF)", "Netralisasi latar", "SCNR (buang hijau)", "Kontras lokal", "Inversi")

fun process(src: Bitmap, id: Int): Bitmap {
    val w = src.width; val h = src.height
    val px = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
    fun ch(p: Int, s: Int) = (p shr s and 255) / 255f
    fun rgb(r: Float, g: Float, b: Float): Int {
        fun c(x: Float) = (x.coerceIn(0f, 1f) * 255 + 0.5f).toInt()
        return (255 shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
    }
    fun median(f: (Int) -> Float): Float {
        val a = FloatArray((px.size + 15) / 16) { f(px[it * 16]) }
        a.sort()
        return a[a.size / 2]
    }
    val luma = { p: Int -> 0.213f * ch(p, 16) + 0.715f * ch(p, 8) + 0.072f * ch(p, 0) }
    when (id) {
        0 -> {
            val med = median(luma)
            val mad = median { abs(luma(it) - med) }
            val black = (med - 2.8f * 1.4826f * mad).coerceIn(0f, 0.99f)
            fun mtf(m: Float, x: Float) = if (x <= 0f) 0f else if (x >= 1f) 1f else (m - 1) * x / ((2 * m - 1) * x - m)
            val mid = mtf(0.25f, ((med - black) / (1 - black)).coerceIn(0.0001f, 0.9999f))
            val lut = FloatArray(256) { mtf(mid, (it / 255f - black) / (1 - black)) }
            for (i in px.indices) px[i] = rgb(lut[px[i] shr 16 and 255], lut[px[i] shr 8 and 255], lut[px[i] and 255])
        }
        1 -> {
            val r = median { ch(it, 16) }; val g = median { ch(it, 8) }; val b = median { ch(it, 0) }
            val m = (r + g + b) / 3
            for (i in px.indices) px[i] = rgb(ch(px[i], 16) - r + m, ch(px[i], 8) - g + m, ch(px[i], 0) - b + m)
        }
        2 -> for (i in px.indices) {
            val r = ch(px[i], 16); val b = ch(px[i], 0)
            px[i] = rgb(r, minOf(ch(px[i], 8), (r + b) / 2), b)
        }
        3 -> {
            val tiny = Bitmap.createScaledBitmap(src, maxOf(1, w / 24), maxOf(1, h / 24), true)
            val soft = Bitmap.createScaledBitmap(tiny, w, h, true)
            val low = IntArray(w * h).also { soft.getPixels(it, 0, w, 0, 0, w, h) }
            for (i in px.indices) {
                val d = (luma(px[i]) - luma(low[i])) * 0.5f
                px[i] = rgb(ch(px[i], 16) + d, ch(px[i], 8) + d, ch(px[i], 0) + d)
            }
        }
        else -> for (i in px.indices) px[i] = px[i] xor 0x00FFFFFF
    }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
}
