package com.nocturne.editor

import ai.onnxruntime.OrtEnvironment
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val Bg = Color(0xFF121212)
private val Panel = Color(0xFF1F1F1F)
private val Accent = Color(0xFF3D8BE8)
private val Muted = Color(0xFF9A9A9A)

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = Panel)) {
            Surface(Modifier.fillMaxSize(), color = Bg) { Editor() }
        } }
    }

    @Composable
    private fun Editor() {
        val scope = rememberCoroutineScope()
        var photo by remember { mutableStateOf<Bitmap?>(null) }
        var base by remember { mutableStateOf<Bitmap?>(null) }
        var shown by remember { mutableStateOf<Bitmap?>(null) }
        var status by remember { mutableStateOf("") }
        var tab by remember { mutableIntStateOf(0) }
        var slot by remember { mutableIntStateOf(0) }
        var compare by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        val values = remember { mutableStateListOf(*Array(COUNT) { 0f }) }
        val chosen = remember { mutableStateListOf(true, true, false) }
        var source by remember { mutableStateOf<Uri?>(null) }

        LaunchedEffect(base, values.toList()) {
            val b = base ?: return@LaunchedEffect
            delay(60)
            shown = withContext(Dispatchers.Default) { develop(b, values.toList()) }
        }
        fun work(block: suspend () -> Unit) = scope.launch {
            status = "Memproses..."
            try { block() } catch (e: Throwable) { status = "Gagal: ${e.message}" }
        }
        val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                source = uri
                work {
                    val b = withContext(Dispatchers.IO) { loadPreview(uri) }
                    photo = b; base = b; shown = b
                    values.indices.forEach { values[it] = 0f }
                    status = ""
                }
            }
        }
        val model = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) work {
                val temp = File(filesDir, "model$slot.tmp")
                withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)!!.use { input -> temp.outputStream().use { input.copyTo(it) } }
                    OrtEnvironment.getEnvironment().createSession(temp.absolutePath).close()
                    check(temp.renameTo(File(filesDir, "model$slot.onnx"))) { "Model gagal disimpan" }
                }
                status = "${MODELS[slot]} siap"
            }
        }
        val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
            val from = source
            if (uri != null && from != null) work {
                busy = true
                try {
                    status = "Mengekspor..."
                    val full = withContext(Dispatchers.IO) { loadPreview(from, Int.MAX_VALUE) }
                    val result = withContext(Dispatchers.Default) { develop(full, values.toList()) }
                    withContext(Dispatchers.IO) {
                        contentResolver.openOutputStream(uri)!!.use { result.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                    }
                    status = "Tersimpan"
                } finally { busy = false }
            }
        }
        BackHandler(photo != null) { photo = null; status = "" }

        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            val image = photo
            if (image == null) {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                    Text("Nocturne", fontSize = 28.sp, color = Accent)
                    Text("Editor foto dan astrofotografi", color = Muted)
                    Spacer(Modifier.height(24.dp))
                    Button({ open.launch(arrayOf("image/*")) }, Modifier.fillMaxWidth()) { Text("Buka foto") }
                    Text(status, color = Muted)
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({ photo = null }) { Text("Galeri") }
                    TextButton({ compare = !compare }) { Text(if (compare) "Hasil" else "Asli") }
                    TextButton({ values.indices.forEach { values[it] = 0f }; base = photo }) { Text("Reset") }
                    TextButton({ export.launch("nocturne.jpg") }, enabled = !busy) { Text("Ekspor") }
                }
                if (status.isNotEmpty()) Text(status, Modifier.padding(horizontal = 12.dp), fontSize = 12.sp)
                Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black), Alignment.Center) {
                    Image((if (compare) image else shown ?: image).asImageBitmap(), "Foto", Modifier.fillMaxSize())
                }
                Column(Modifier.fillMaxWidth().background(Panel).height(250.dp).verticalScroll(rememberScrollState()).padding(16.dp)) {
                    when (tab) {
                        0 -> {
                            (0..5).forEach { Adjust(SLIDERS[it], values, it) }
                            Text("Kurva", color = Muted)
                            listOf("Kurva bayangan", "Kurva tengah", "Kurva terang").forEachIndexed { i, n -> Adjust(n, values, 10 + i) }
                        }
                        1 -> {
                            (6..9).forEach { Adjust(SLIDERS[it], values, it) }
                            Chips(HUES, 0) {}
                            listOf("Hue", "Saturation", "Luminance").forEachIndexed { i, n -> Adjust(n, values, HSL + i) }
                        }
                        2 -> {
                            Adjust("Penajaman", values, SHARP, 0f..1f)
                            Text("Rasio potong", color = Muted)
                            Chips(RATIOS.map { it.first }, values[CROP].toInt()) { values[CROP] = it.toFloat() }
                        }
                        else -> {
                            MODELS.forEachIndexed { i, name ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(chosen[i], { chosen[i] = it })
                                    Text(name, Modifier.weight(1f))
                                    TextButton({ slot = i; model.launch(arrayOf("*/*")) }) { Text("Impor") }
                                }
                            }
                            Button({
                                val input = base ?: return@Button
                                work {
                                    busy = true
                                    try {
                                        base = withContext(Dispatchers.Default) {
                                            runModels(filesDir, chosen.toList(), input) { status = it }
                                        }
                                        status = "Selesai"
                                    } finally { busy = false }
                                }
                            }, enabled = !busy && chosen.any { it }, modifier = Modifier.fillMaxWidth()) { Text("Jalankan model") }
                        }
                    }
                }
                TabRow(tab, containerColor = Panel) {
                    listOf("Cahaya", "Warna", "Detail", "AI").forEachIndexed { i, n -> Tab(tab == i, { tab = i }, text = { Text(n) }) }
                }
            }
        }
    }

    @Composable
    private fun Adjust(label: String, values: MutableList<Float>, i: Int, range: ClosedFloatingPointRange<Float> = -1f..1f) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 13.sp)
            Text("${(values[i] * 100).toInt()}", color = Accent, fontSize = 13.sp)
        }
        Slider(values[i], { values[i] = it }, valueRange = range)
    }

    @Composable
    private fun Chips(names: List<String>, selected: Int, onSelect: (Int) -> Unit) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            names.forEachIndexed { i, n -> FilterChip(selected == i, { onSelect(i) }, { Text(n) }) }
        }
    }

    private fun loadPreview(uri: Uri, size: Int = 1600): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, header, _ ->
            val scale = minOf(1f, size.toFloat() / maxOf(header.size.width, header.size.height))
            decoder.setTargetSize((header.size.width * scale).toInt(), (header.size.height * scale).toInt())
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
}