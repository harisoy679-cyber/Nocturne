package com.nocturne.editor

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.pow

val SLIDERS = listOf("Eksposur", "Kontras", "Highlight", "Bayangan", "Putih", "Hitam", "Suhu", "Tint", "Saturasi", "Vibrance")

val HUES = listOf("Merah", "Kuning", "Hijau", "Cyan", "Biru", "Magenta")
val RATIOS = listOf("Asli" to 0f, "1:1" to 1f, "4:3" to 4f / 3, "16:9" to 16f / 9)
const val SHARP = 13
const val HSL = 14
const val CROP = 32
const val VIGNETTE = 33
const val STARS = 34
const val GROUND = 35
const val GROUND_LIGHT = 36
const val COUNT = 37

// Meredupkan titik terang kecil (bintang) memakai piksel tergelap di sekitarnya
private fun shrinkStars(px: IntArray, w: Int, h: Int, amount: Float): IntArray {
    fun luma(p: Int) = ((p shr 16 and 255) * 54 + (p shr 8 and 255) * 183 + (p and 255) * 19) / 256
    val out = px.copyOf()
    for (y in 2 until h - 2) for (x in 2 until w - 2) {
        val i = y * w + x
        var low = px[i]
        for (dy in -2..2) for (dx in -2..2) {
            val p = px[i + dy * w + dx]
            if (luma(p) < luma(low)) low = p
        }
        if (luma(px[i]) - luma(low) < 40) continue
        var rgb = 255 shl 24
        for (s in 0..16 step 8) {
            val a = px[i] shr s and 255
            rgb = rgb or ((a + ((low shr s and 255) - a) * amount).toInt() shl s)
        }
        out[i] = rgb
    }
    return out
}

private fun crop(b: Bitmap, ratio: Float): Bitmap {
    if (ratio == 0f) return b
    val r = if (b.width >= b.height) ratio else 1 / ratio
    val w = minOf(b.width, (b.height * r).toInt()); val h = minOf(b.height, (w / r).toInt())
    return Bitmap.createBitmap(b, (b.width - w) / 2, (b.height - h) / 2, w, h)
}

private fun mix(p: Int, v: List<Float>): Int {
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(p, it) }
    val pos = hsv[0] / 60; val i = pos.toInt() % 6; val j = (i + 1) % 6; val t = pos - pos.toInt()
    fun at(k: Int) = v[HSL + i * 3 + k] * (1 - t) + v[HSL + j * 3 + k] * t
    val light = at(2) * 0.3f * hsv[1]
    hsv[0] = (hsv[0] + at(0) * 30 + 360) % 360
    hsv[1] = (hsv[1] * (1 + at(1))).coerceIn(0f, 1f)
    hsv[2] = (hsv[2] + light).coerceIn(0f, 1f)
    return android.graphics.Color.HSVToColor(hsv)
}

private fun sharpen(px: IntArray, w: Int, h: Int, amount: Float): IntArray {
    val out = px.copyOf()
    for (y in 1 until h - 1) for (x in 1 until w - 1) {
        val i = y * w + x
        var rgb = 255 shl 24
        for (s in 0..16 step 8) {
            fun c(k: Int) = px[k] shr s and 255
            val edge = 4 * c(i) - c(i - 1) - c(i + 1) - c(i - w) - c(i + w)
            rgb = rgb or ((c(i) + amount * edge).toInt().coerceIn(0, 255) shl s)
        }
        out[i] = rgb
    }
    return out
}

fun develop(input: Bitmap, v: List<Float>): Bitmap {
    val src = crop(input, RATIOS[v[CROP].toInt()].second)
    val w = src.width; val h = src.height
    val px = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
    val original = if (v[GROUND] > 0f) px.copyOf() else px
    val gain = 2f.pow(v[0] * 2)
    fun tone(input: Float): Float {
        var x = input * gain
        x = (x - 0.5f) * (1 + v[1] * 0.6f) + 0.5f
        val t = x.coerceIn(0f, 1f)
        x += v[2] * 0.8f * t * t * t * (1 - t) + v[3] * 0.8f * t * (1 - t).pow(3)
        x += v[4] * 0.2f * t * t + v[5] * 0.2f * (1 - t) * (1 - t)
        // Kurva tiga titik: bayangan, tengah, terang
        val y = floatArrayOf(0f, 0.25f + v[10] * 0.15f, 0.5f + v[11] * 0.2f, 0.75f + v[12] * 0.15f, 1f)
        val pos = x.coerceIn(0f, 1f) * 4
        val k = minOf(pos.toInt(), 3)
        return y[k] + (y[k + 1] - y[k]) * (pos - k)
    }
    val lut = FloatArray(256) { tone(it / 255f) }
    for (i in px.indices) {
        val p = px[i]
        var r = lut[p shr 16 and 255] * (1 + v[6] * 0.2f)
        var g = lut[p shr 8 and 255] * (1 - v[7] * 0.15f)
        var b = lut[p and 255] * (1 - v[6] * 0.2f)
        val l = 0.213f * r + 0.715f * g + 0.072f * b
        val s = 1 + v[8] + v[9] * (1 - (maxOf(r, g, b) - minOf(r, g, b)).coerceIn(0f, 1f))
        r = l + (r - l) * s; g = l + (g - l) * s; b = l + (b - l) * s
        px[i] = argb(r, g, b)
    }
    if ((HSL until CROP).any { v[it] != 0f }) for (i in px.indices) px[i] = mix(px[i], v)
    if (v[VIGNETTE] != 0f) for (i in px.indices) {
        val dx = (i % w) * 2f / w - 1; val dy = (i / w) * 2f / h - 1
        val f = 1 + v[VIGNETTE] * (dx * dx + dy * dy) / 2
        px[i] = argb((px[i] shr 16 and 255) / 255f * f, (px[i] shr 8 and 255) / 255f * f, (px[i] and 255) / 255f * f)
    }
    val small = if (v[STARS] > 0f) shrinkStars(px, w, h, v[STARS]) else px
    val result = if (v[SHARP] > 0f) sharpen(small, w, h, v[SHARP]) else small
    // Masking: di bawah garis cakrawala memakai foto asli dengan eksposur sendiri
    if (v[GROUND] > 0f) {
        val horizon = h * (1 - v[GROUND])
        val soft = maxOf(1f, h * 0.04f)
        val light = 2f.pow(v[GROUND_LIGHT] * 2)
        for (i in result.indices) {
            val a = ((i / w - horizon) / soft + 0.5f).coerceIn(0f, 1f)
            if (a == 0f) continue
            fun c(s: Int) = ((result[i] shr s and 255) * (1 - a) + (original[i] shr s and 255) * light * a) / 255f
            result[i] = argb(c(16), c(8), c(0))
        }
    }
    return Bitmap.createBitmap(result, w, h, Bitmap.Config.ARGB_8888)
}

private fun argb(r: Float, g: Float, b: Float): Int {
    fun c(x: Float) = (x.coerceIn(0f, 1f) * 255 + 0.5f).toInt()
    return (255 shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
}

private class Img(val w: Int, val h: Int, val d: FloatArray) {
    fun bitmap() = Bitmap.createBitmap(IntArray(w * h) { argb(d[it * 3], d[it * 3 + 1], d[it * 3 + 2]) }, w, h, Bitmap.Config.ARGB_8888)
}

private fun Bitmap.img(): Img {
    val px = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
    return Img(width, height, FloatArray(px.size * 3) { (px[it / 3] shr (16 - 8 * (it % 3)) and 255) / 255f })
}

// Median dan MAD per kanal, dari sampel piksel
private fun stats(m: Img): Pair<FloatArray, FloatArray> {
    val med = FloatArray(3); val mad = FloatArray(3)
    for (c in 0..2) {
        val a = FloatArray((m.w * m.h + 15) / 16) { m.d[it * 16 * 3 + c] }
        a.sort(); med[c] = a[a.size / 2]
        for (i in a.indices) a[i] = abs(a[i] - med[c])
        a.sort(); mad[c] = maxOf(a[a.size / 2], 1e-4f)
    }
    return med to mad
}

// Menjalankan satu tile persegi; mendukung layout NHWC maupun NCHW
private class Net(val s: OrtSession, fallback: Int, val report: (Int) -> Unit) {
    private val name = s.inputNames.first()
    private val shape = (s.inputInfo.getValue(name).info as TensorInfo).shape
    private val nchw = shape[1] == 3L
    val size = shape[2].toInt().takeIf { it > 0 } ?: fallback
    fun index(x: Int, y: Int, c: Int) = if (nchw) (c * size + y) * size + x else (y * size + x) * 3 + c
    fun run(input: FloatArray): FloatArray {
        val dims = if (nchw) longArrayOf(1, 3, size.toLong(), size.toLong()) else longArrayOf(1, size.toLong(), size.toLong(), 3)
        OnnxTensor.createTensor(OrtEnvironment.getEnvironment(), FloatBuffer.wrap(input), dims).use { t ->
            s.run(mapOf(name to t)).use { r ->
                val out = (r[0] as OnnxTensor).floatBuffer
                return FloatArray(out.remaining()).also { out.get(it) }
            }
        }
    }
}

private fun tiled(net: Net, m: Img, pre: (Float, Int) -> Float, post: (Float, Int) -> Float, margin: Int = net.size / 8): Img {
    // Tumpang tindih diperkecil agar jumlah potongan sekitar separuhnya
    val off = margin; val step = net.size - 2 * off
    val total = ((m.w + step - 1) / step) * ((m.h + step - 1) / step)
    var done = 0
    val out = FloatArray(m.d.size)
    val input = FloatArray(net.size * net.size * 3)
    for (ty in 0 until m.h step step) for (tx in 0 until m.w step step) {
        for (y in 0 until net.size) for (x in 0 until net.size) {
            val sx = (tx - off + x).coerceIn(0, m.w - 1); val sy = (ty - off + y).coerceIn(0, m.h - 1)
            for (c in 0..2) input[net.index(x, y, c)] = pre(m.d[(sy * m.w + sx) * 3 + c], c)
        }
        val r = net.run(input)
        net.report(++done * 100 / total)
        for (y in 0 until minOf(step, m.h - ty)) for (x in 0 until minOf(step, m.w - tx))
            for (c in 0..2) out[((ty + y) * m.w + tx + x) * 3 + c] = post(r[net.index(x + off, y + off, c)], c).coerceIn(0f, 1f)
    }
    return Img(m.w, m.h, out)
}

private fun denoise(net: Net, m: Img): Img {
    val (med, mad) = stats(m)
    val out = tiled(net, m, { v, c -> ((v - med[c]) / mad[c] * 0.04f).coerceIn(-10f, 10f) }, { v, c -> v / 0.04f * mad[c] + med[c] }, net.size / 16)
    // Seperti GraXpert: bagian sangat terang (bintang) tetap memakai piksel asli
    for (i in out.d.indices) if (m.d[i] >= 10f / 0.04f * mad[i % 3] + med[i % 3]) out.d[i] = m.d[i]
    return out
}

private fun blur(d: FloatArray, size: Int, sigma: Float): FloatArray {
    val r = (4 * sigma + 0.5f).toInt()
    val k = FloatArray(2 * r + 1) { kotlin.math.exp(-0.5f * ((it - r) / sigma).pow(2)) }
    val sum = k.sum()
    fun pass(a: FloatArray, dx: Int, dy: Int) = FloatArray(a.size) {
        val c = it % 3; val x = it / 3 % size; val y = it / 3 / size
        var t = 0f
        for (n in -r..r) t += k[n + r] * a[((y + n * dy).coerceIn(0, size - 1) * size + (x + n * dx).coerceIn(0, size - 1)) * 3 + c]
        t / sum
    }
    return pass(pass(d, 1, 0), 0, 1)
}

var starInfo = ""

// Rentang nilai model StarNet berbeda-beda: coba pada satu potongan di tengah,
// lalu pilih yang hasilnya paling mirip foto asli (bintang hanya sebagian kecil piksel)
private fun starless(net: Net, m: Img): Img {
    val n = net.size
    val patch = FloatArray(n * n * 3)
    for (y in 0 until n) for (x in 0 until n) for (c in 0..2) {
        val sx = (m.w / 2 - n / 2 + x).coerceIn(0, m.w - 1); val sy = (m.h / 2 - n / 2 + y).coerceIn(0, m.h - 1)
        patch[net.index(x, y, c)] = m.d[(sy * m.w + sx) * 3 + c]
    }
    val inputs = listOf<Pair<String, (Float) -> Float>>("-1..1" to { v -> v * 2 - 1 }, "0..1" to { v -> v }, "0..255" to { v -> v * 255 })
    val outputs = listOf<Pair<String, (Float) -> Float>>("-1..1" to { v -> (v + 1) / 2 }, "0..1" to { v -> v }, "0..255" to { v -> v / 255 })
    var best = Float.MAX_VALUE; var pre = 0; var post = 0; var range = ""
    for (i in inputs.indices) {
        val r = net.run(FloatArray(patch.size) { inputs[i].second(patch[it]) })
        for (o in outputs.indices) {
            var sum = 0f
            for (k in patch.indices) sum += abs(outputs[o].second(r[k]).coerceIn(0f, 1f) - patch[k])
            val error = sum / patch.size
            if (error < best) { best = error; pre = i; post = o; range = "${r.min()} s.d. ${r.max()}" }
        }
    }
    starInfo = "StarNet: input ${inputs[pre].first}, output ${outputs[post].first}, selisih $best, nilai $range"
    check(best < 0.25f) { "Output model tidak dikenali. $starInfo" }
    return tiled(net, m, { v, _ -> inputs[pre].second(v) }, { v, _ -> outputs[post].second(v) })
}

private fun gradient(net: Net, m: Img): Img {
    val pad = 8; val inner = net.size - 2 * pad
    val small = Bitmap.createScaledBitmap(m.bitmap(), inner, inner, true).img()
    val (med, mad) = stats(small)
    val input = FloatArray(net.size * net.size * 3)
    for (y in 0 until net.size) for (x in 0 until net.size) for (c in 0..2) {
        val v = small.d[((y - pad).coerceIn(0, inner - 1) * inner + (x - pad).coerceIn(0, inner - 1)) * 3 + c]
        input[net.index(x, y, c)] = ((v - med[c]) / mad[c] * 0.04f).coerceIn(-1f, 1f)
    }
    val r = net.run(input)
    val raw = FloatArray(inner * inner * 3) {
        val c = it % 3; val x = it / 3 % inner; val y = it / 3 / inner
        r[net.index(x + pad, y + pad, c)] / 0.04f * mad[c] + med[c]
    }
    val bg = blur(raw, inner, 3f)
    val mean = bg.average().toFloat()
    val out = FloatArray(m.d.size)
    for (y in 0 until m.h) for (x in 0 until m.w) {
        val fx = x * (inner - 1f) / maxOf(1, m.w - 1); val fy = y * (inner - 1f) / maxOf(1, m.h - 1)
        val x0 = fx.toInt(); val y0 = fy.toInt(); val x1 = minOf(x0 + 1, inner - 1); val y1 = minOf(y0 + 1, inner - 1)
        val ax = fx - x0; val ay = fy - y0
        for (c in 0..2) {
            fun at(i: Int, j: Int) = bg[(j * inner + i) * 3 + c]
            val b = (at(x0, y0) * (1 - ax) + at(x1, y0) * ax) * (1 - ay) + (at(x0, y1) * (1 - ax) + at(x1, y1) * ax) * ay
            out[(y * m.w + x) * 3 + c] = (m.d[(y * m.w + x) * 3 + c] - b + mean).coerceIn(0f, 1f)
        }
    }
    return Img(m.w, m.h, out)
}

// Pengaturan hemat memori untuk model besar
fun sessionOptions() = OrtSession.SessionOptions().apply {
    setIntraOpNumThreads(4)
    setCPUArenaAllocator(false)
    setMemoryPatternOptimization(false)
    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
}

val MODELS = listOf("Gradient removal", "Denoise", "Starless")

// Urutan: gradient, denoise, starless. Satu model dimuat per tahap agar hemat RAM.
fun runModels(dir: File, chosen: List<Boolean>, src: Bitmap, onStage: (String) -> Unit): Bitmap {
    var m = src.img()
    for (i in MODELS.indices) {
        if (!chosen[i]) continue
        onStage("Menjalankan ${MODELS[i]}...")
        val file = File(dir, "model$i.onnx")
        require(file.exists()) { "Model ${MODELS[i]} belum diimpor" }
        val options = sessionOptions()
        OrtEnvironment.getEnvironment().createSession(file.absolutePath, options).use { s ->
            val net = Net(s, if (i == 2) 512 else 256) { onStage("${MODELS[i]}: $it%") }
            m = when (i) { 0 -> gradient(net, m); 1 -> denoise(net, m); else -> starless(net, m) }
        }
    }
    return m.bitmap()
}
