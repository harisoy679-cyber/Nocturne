package com.nocturne.editor

import ai.onnxruntime.OrtEnvironment
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.pow
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Bg = Color(0xFF101114)
private val Panel = Color(0xFF1B1D22)
private val Accent = Color(0xFF6EA8FF)

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        val colors = darkColorScheme(primary = Accent, onPrimary = Color.Black, background = Bg, surface = Panel)
        setContent { MaterialTheme(colors) { Surface(Modifier.fillMaxSize(), color = Bg) { App() } } }
    }

    @Composable
    private fun App() {
        val scope = rememberCoroutineScope()
        var photo by remember { mutableStateOf<Bitmap?>(null) }
        var status by remember { mutableStateOf("") }
        var tab by remember { mutableIntStateOf(0) }
        val values = remember { mutableStateListOf(0f, 0f, 0f, 0f) }

        fun work(block: suspend () -> Unit) = scope.launch {
            status = "Memproses..."
            try { block() } catch (e: Throwable) { status = "Gagal: ${e.message}" }
        }
        val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) work {
                photo = withContext(Dispatchers.IO) { loadPreview(uri) }
                values.indices.forEach { values[it] = 0f }
                status = ""
            }
        }
        val model = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) work { status = withContext(Dispatchers.IO) { importModel(uri) } }
        }
        BackHandler(photo != null) { photo = null; status = "" }

        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            val image = photo
            if (image == null) {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                    Text("NOCTURNE", color = Accent, fontSize = 34.sp, fontWeight = FontWeight.Light, letterSpacing = 8.sp)
                    Text("Ruang gelap untuk langit malam", color = Color.Gray)
                    Spacer(Modifier.height(40.dp))
                    HomeCard("Buka foto", "JPEG, PNG, DNG") { open.launch(arrayOf("image/*")) }
                    HomeCard("Model AI", "Impor file .onnx") { model.launch(arrayOf("*/*")) }
                    Text(status, color = Color.Gray, fontSize = 12.sp)
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.SpaceBetween) {
                    TextButton({ photo = null; status = "" }) { Text("‹ Galeri") }
                    TextButton({ values.indices.forEach { values[it] = 0f } }) { Text("Reset") }
                }
                Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black), Alignment.Center) {
                    Image(image.asImageBitmap(), "Foto", Modifier.fillMaxSize(),
                        colorFilter = ColorFilter.colorMatrix(adjust(values)))
                }
                Column(Modifier.fillMaxWidth().background(Panel).height(240.dp)
                    .verticalScroll(rememberScrollState()).padding(16.dp)) {
                    when (tab) {
                        0 -> { Adjust("Eksposur", values, 0); Adjust("Kontras", values, 1) }
                        1 -> { Adjust("Suhu warna", values, 2); Adjust("Saturasi", values, 3) }
                        else -> {
                            listOf("Gradient removal", "Denoise", "Starless").forEach {
                                Text("$it  ·  segera", Modifier.padding(vertical = 8.dp), color = Color.Gray)
                            }
                            OutlinedButton({ model.launch(arrayOf("*/*")) }) { Text("Impor model ONNX") }
                            Text(status, fontSize = 12.sp)
                        }
                    }
                }
                TabRow(tab, containerColor = Panel) {
                    listOf("Cahaya", "Warna", "AI").forEachIndexed { i, name ->
                        Tab(tab == i, { tab = i }, text = { Text(name) })
                    }
                }
            }
        }
    }

    @Composable
    private fun HomeCard(title: String, sub: String, onClick: () -> Unit) {
        Card(onClick, Modifier.fillMaxWidth().padding(bottom = 12.dp),
            colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(20.dp)) {
                Text(title, fontSize = 18.sp)
                Text(sub, color = Color.Gray, fontSize = 13.sp)
            }
        }
    }

    @Composable
    private fun Adjust(label: String, values: MutableList<Float>, i: Int) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(label, fontSize = 13.sp)
            Text("${(values[i] * 100).toInt()}", color = Accent, fontSize = 13.sp)
        }
        Slider(values[i], { values[i] = it }, valueRange = -1f..1f)
    }

    // Eksposur, kontras, suhu, dan saturasi digabung dalam satu matriks warna
    private fun adjust(v: List<Float>): ColorMatrix {
        val gain = 2f.pow(v[0])
        val c = 1f + v[1] * 0.5f
        val offset = 128f * (1f - c)
        val s = 1f + v[3]
        val weights = floatArrayOf(0.213f, 0.715f, 0.072f)
        val temp = floatArrayOf(1f + v[2] * 0.2f, 1f, 1f - v[2] * 0.2f)
        val m = FloatArray(20)
        for (row in 0..2) {
            for (col in 0..2) {
                val sat = weights[col] * (1f - s) + if (row == col) s else 0f
                m[row * 5 + col] = sat * gain * c * temp[row]
            }
            m[row * 5 + 4] = offset
        }
        m[18] = 1f
        return ColorMatrix(m)
    }

    // Pratinjau diperkecil (maks. sekitar 2048 px) agar hemat RAM
    private fun loadPreview(uri: Uri): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, header, _ ->
            val longest = maxOf(header.size.width, header.size.height)
            decoder.setTargetSampleSize(maxOf(1, longest / 2048))
        }

    // Salin model ke penyimpanan aplikasi, lalu baca bentuk input/outputnya
    private fun importModel(uri: Uri): String {
        val file = File(filesDir, "model.onnx")
        contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
        return OrtEnvironment.getEnvironment().createSession(file.absolutePath).use { s ->
            "Input: ${s.inputInfo.values.map { it.info }}\nOutput: ${s.outputInfo.values.map { it.info }}"
        }
    }
}