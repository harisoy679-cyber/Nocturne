package com.nocturne.editor

import ai.onnxruntime.OrtEnvironment
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.content.Intent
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
import androidx.compose.ui.draw.clip
import android.content.ContentValues
import android.provider.MediaStore
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import kotlinx.coroutines.flow.conflate
import androidx.compose.foundation.horizontalScroll
import kotlinx.coroutines.delay
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.ContentScale
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Bg = Color(0xFF121212)
private val Panel = Color(0xFF1F1F1F)
private val Accent = Color(0xFF3D8BE8)
private val Muted = Color(0xFF9A9A9A)

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        val colors = darkColorScheme(primary = Accent, onPrimary = Color.White, background = Bg, surface = Panel, onSurface = Color(0xFFEDEDED),
            secondaryContainer = Color(0xFF333333))
        setContent { MaterialTheme(colors) { Surface(Modifier.fillMaxSize(), color = Bg) { App() } } }
    }

    @Composable
    private fun App() {
        val scope = rememberCoroutineScope()
        var photo by remember { mutableStateOf<Bitmap?>(null) }
        var status by remember { mutableStateOf("") }
        var tab by remember { mutableIntStateOf(0) }
        val values = remember { mutableStateListOf(*Array(COUNT) { 0f }) }

        var base by remember { mutableStateOf<Bitmap?>(null) }
        var shown by remember { mutableStateOf<Bitmap?>(null) }
        var compare by remember { mutableStateOf(false) }
        var slot by remember { mutableIntStateOf(0) }
        var source by remember { mutableStateOf<Uri?>(null) }
        var ops by remember { mutableStateOf(listOf<String>()) }
        var hue by remember { mutableIntStateOf(0) }
        val history = remember { mutableStateListOf<List<Float>>() }
        var step by remember { mutableIntStateOf(0) }
        LaunchedEffect(source, values.toList()) {
            delay(500)
            val now = values.toList()
            if (history.isNotEmpty() && history[step] != now) {
                while (history.lastIndex > step) history.removeAt(history.lastIndex)
                history.add(now); step++
            }
        }
        fun jump(to: Int) { step = to; history[to].forEachIndexed { i, x -> values[i] = x } }
        val store = remember { getSharedPreferences("presets", MODE_PRIVATE) }
        var saved by remember { mutableStateOf(store.all.keys.sorted()) }
        var busy by remember { mutableStateOf(false) }
        val chosen = remember { mutableStateListOf(true, true, false) }
        // Hanya pengaturan terbaru yang dihitung; perubahan di antaranya dilewati
        LaunchedEffect(base) {
            val b = base ?: return@LaunchedEffect
            snapshotFlow { values.toList() }.conflate().collect { v ->
                try { shown = withContext(Dispatchers.Default) { develop(b, v) } }
                catch (e: OutOfMemoryError) { status = "Memori tidak cukup" }
            }
        }

        fun work(block: suspend () -> Unit) = scope.launch {
            status = "Memproses..."
            try { block() } catch (e: Throwable) { status = "Gagal: ${e.javaClass.simpleName}: ${e.message}" }
        }
        val prefs = remember { getSharedPreferences("library", MODE_PRIVATE) }
        var recents by remember {
            mutableStateOf(prefs.getString("recent", "")!!.split("\n").filter { it.isNotEmpty() }.map(Uri::parse))
        }
        fun load(uri: Uri) {
            work {
                val bitmap = withContext(Dispatchers.IO) { loadPreview(uri) }
                photo = bitmap; base = bitmap; shown = bitmap; source = uri; ops = emptyList()
                history.clear(); history.add(values.toList()); step = 0
                values.indices.forEach { values[it] = 0f }
                recents = (listOf(uri) + recents.filter { it != uri }).take(30)
                prefs.edit().putString("recent", recents.joinToString("\n")).apply()
                status = ""
            }
        }
        val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                load(uri)
            }
        }
        val model = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) work { status = withContext(Dispatchers.IO) { importModel(uri, slot) } }
        }
        // Cepat: simpan hasil pratinjau yang sudah diproses, tanpa menjalankan AI lagi
        fun saveQuick() {
            val input = base ?: return
            busy = true
            work {
                try {
                    status = "Menyimpan..."
                    status = withContext(Dispatchers.Default) { "Tersimpan di " + saveToGallery(develop(input, values.toList())) }
                } finally { busy = false }
            }
        }

        fun save() {
            val from = source ?: return
            busy = true
            work {
                try {
                    status = "Menyimpan resolusi penuh..."
                    status = withContext(Dispatchers.Default) {
                        var full = loadPreview(from, Int.MAX_VALUE)
                        for (op in ops) {
                            full = if (op.startsWith("ai:")) runModels(filesDir, op.drop(3).map { it == '1' }, full) { status = it }
                                else process(full, op.toInt())
                        }
                        "Tersimpan di " + saveToGallery(develop(full, values.toList()))
                    }
                } finally { busy = false }
            }
        }
        fun pickModel(i: Int) { slot = i; model.launch(arrayOf("*/*")) }
        BackHandler(photo != null) { photo = null; status = "" }

        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            AnimatedContent(
                targetState = photo,
                contentKey = { it == null },
                transitionSpec = {
                    val dir = if (targetState != null) 1 else -1
                    (slideInHorizontally(tween(350)) { dir * it } + fadeIn(tween(350))) togetherWith
                        (slideOutHorizontally(tween(350)) { -dir * it / 3 } + fadeOut(tween(250)))
                },
                label = "layar"
            ) { image ->
            Column(Modifier.fillMaxSize()) {
            if (image == null) {
                Library(recents, List(MODELS.size) { File(filesDir, "model$it.onnx").exists() }, status,
                    onOpen = { open.launch(arrayOf("image/*")) },
                    onModel = { pickModel(it) },
                    thumbnail = { uri -> Thumbnail(uri) { load(uri) } })
            } else {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.SpaceBetween) {
                    TextButton({ photo = null; status = "" }) { Text("Galeri") }
                    TextButton({ compare = !compare }) { Text(if (compare) "Hasil" else "Asli") }
                    TextButton({ values.indices.forEach { values[it] = 0f }; base = photo; ops = emptyList() }) { Text("Reset") }
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        Button({ menu = true }, enabled = !busy,
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) { Text("Ekspor") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Cepat (ukuran pratinjau)") }, { menu = false; saveQuick() })
                            DropdownMenuItem({ Text("Resolusi penuh (AI diulang)") }, { menu = false; save() })
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.Center) {
                    TextButton({ jump(step - 1) }, enabled = step > 0) { Text("Urungkan") }
                    TextButton({ jump(step + 1) }, enabled = step < history.lastIndex) { Text("Ulangi") }
                }
                if (status.isNotEmpty()) Text(status, Modifier.padding(horizontal = 16.dp), fontSize = 12.sp)
                key(source) {
                    PhotoCanvas(if (compare) image else shown ?: image, Modifier.weight(1f).fillMaxWidth())
                }
                // Konten menu bergeser dan memudar sesuai arah perpindahan tab
                AnimatedContent(
                    targetState = tab,
                    modifier = Modifier.fillMaxWidth().height(240.dp)
                        .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(Panel).clipToBounds(),
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(tween(280)) { dir * it / 2 } + fadeIn(tween(280))) togetherWith
                            (slideOutHorizontally(tween(200)) { -dir * it / 2 } + fadeOut(tween(150)))
                    },
                    label = "menu"
                ) { current ->
                Column(Modifier.fillMaxWidth().fillMaxHeight()
                    .verticalScroll(rememberScrollState()).padding(16.dp)) {
                    when (current) {
                        0 -> {
                            (0..5).forEach { Adjust(SLIDERS[it], values, it) }
                            Text("Kurva", color = Muted)
                            listOf("Kurva bayangan", "Kurva tengah", "Kurva terang").forEachIndexed { i, n -> Adjust(n, values, 10 + i) }
                        }
                        1 -> {
                            (6..9).forEach { Adjust(SLIDERS[it], values, it) }
                            Chips(HUES, hue) { hue = it }
                            listOf("Hue", "Saturation", "Luminance").forEachIndexed { i, n -> Adjust("$n ${HUES[hue]}", values, HSL + hue * 3 + i) }
                        }
                        2 -> {
                            Adjust("Penajaman", values, SHARP, 0f..1f)
                            Adjust("Pengecil bintang", values, STARS, 0f..1f)
                            Adjust("Vignette", values, VIGNETTE)
                            Text("Potong (dari tengah)", color = Muted)
                            Chips(RATIOS.map { it.first }, values[CROP].toInt()) { values[CROP] = it.toFloat() }
                        }
                        3 -> PRESETS.forEach { (name, preset) ->
                            OutlinedButton({
                                values.indices.forEach { if (it != CROP && it < GROUND) values[it] = preset[it] ?: 0f }
                            }, Modifier.fillMaxWidth()) { Text(name) }
                        }.also {
                            saved.forEach { name ->
                                Row {
                                    OutlinedButton({
                                        val list = store.getString(name, "")!!.split(",").map { it.toFloat() }
                                        list.forEachIndexed { i, x -> if (i < values.size) values[i] = x }
                                    }, Modifier.weight(1f)) { Text(name) }
                                    TextButton({ store.edit().remove(name).apply(); saved = saved - name }) { Text("Hapus") }
                                }
                            }
                            Button({
                                val name = "Preset saya ${System.currentTimeMillis() / 1000 % 100000}"
                                store.edit().putString(name, values.joinToString(",")).apply()
                                saved = saved + name
                            }, Modifier.fillMaxWidth()) { Text("Simpan pengaturan ini") }
                        }
                        5 -> {
                            Text("Masking langit dan foreground", color = Muted)
                            Adjust("Tinggi foreground", values, GROUND, 0f..1f)
                            Adjust("Eksposur foreground", values, GROUND_LIGHT)
                        }
                        6 -> {
                            PROCESSES.forEachIndexed { i, name ->
                                OutlinedButton({
                                    val input = base ?: return@OutlinedButton
                                    busy = true
                                    work {
                                        try {
                                            base = withContext(Dispatchers.Default) { process(input, i) }
                                            ops = ops + "$i"; status = "$name diterapkan"
                                        } finally { busy = false }
                                    }
                                }, Modifier.fillMaxWidth(), enabled = !busy) { Text(name) }
                            }
                            Text("Riwayat proses", color = Muted)
                            ops.forEachIndexed { n, op ->
                                Text("${n + 1}. " + if (op.startsWith("ai:")) "Model AI" else PROCESSES[op.toInt()], fontSize = 13.sp)
                            }
                            TextButton({ base = photo; ops = emptyList(); status = "" }, enabled = !busy) { Text("Hapus semua proses") }
                        }
                        else -> {
                            MODELS.forEachIndexed { i, name ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(chosen[i], { chosen[i] = it })
                                    Text(name, Modifier.weight(1f))
                                    TextButton({ pickModel(i) }) { Text("Impor") }
                                }
                            }
                            Button({
                                val source = base ?: return@Button
                                busy = true
                                work {
                                    try {
                                        base = withContext(Dispatchers.Default) {
                                            runModels(filesDir, chosen.toList(), source) { status = it }
                                        }
                                        val now = chosen.toList()
                                        ops = ops + ("ai:" + now.joinToString("") { if (it) "1" else "0" })
                                        status = if (now[2]) "Selesai (v13). $starInfo" else "Selesai (v13)"
                                    } finally { busy = false }
                                }
                            }, Modifier.fillMaxWidth(), enabled = !busy && chosen.any { it }) { Text("Jalankan model terpilih") }
                        }
                    }
                }
                }
                PillTabs(listOf("Cahaya", "Warna", "Detail", "Preset", "AI", "Mask", "Proses"), tab) { tab = it }
            }
            }
            }
        }
    }

    @Composable
    private fun Thumbnail(uri: Uri, onClick: () -> Unit) {
        val bitmap by produceState<Bitmap?>(null, uri) {
            value = withContext(Dispatchers.IO) { runCatching { loadPreview(uri, 360) }.getOrNull() }
        }
        Box(Modifier.aspectRatio(1f).background(Panel).clickable(onClick = onClick)) {
            bitmap?.let { Image(it.asImageBitmap(), "Foto", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
    }

    @Composable
    private fun Adjust(label: String, values: MutableList<Float>, i: Int, range: ClosedFloatingPointRange<Float> = -1f..1f) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(label, fontSize = 13.sp)
            Text("${(values[i] * 100).toInt()}", color = Accent, fontSize = 13.sp)
        }
        ModernSlider(values[i], { values[i] = it }, range)
    }

    @Composable
    private fun Chips(names: List<String>, selected: Int, onSelect: (Int) -> Unit) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            names.forEachIndexed { i, n -> FilterChip(selected == i, { onSelect(i) }, { Text(n) }) }
        }
    }

    // Pratinjau diperkecil (maks. sekitar 2048 px) agar hemat RAM
    private fun loadPreview(uri: Uri, size: Int = 1280): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, header, _ ->
            val scale = minOf(1f, size.toFloat() / maxOf(header.size.width, header.size.height))
            decoder.setTargetSize((header.size.width * scale).toInt(), (header.size.height * scale).toInt())
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }

    private fun saveToGallery(bitmap: Bitmap): String {
        val folder = "Pictures/Nocturne"
        val name = "Nocturne_${System.currentTimeMillis()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, folder)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        try {
            contentResolver.openOutputStream(uri)!!.use {
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) { "Gagal menulis JPEG" }
            }
            contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            contentResolver.delete(uri, null, null)
            throw e
        }
        return "$folder/$name"
    }

    // Salin model ke slotnya di penyimpanan aplikasi
    private fun importModel(uri: Uri, slot: Int): String {
        val temp = File(filesDir, "import.tmp")
        contentResolver.openInputStream(uri)!!.use { input -> temp.outputStream().use { input.copyTo(it) } }
        val mb = temp.length() / 1_000_000
        check(mb > 1) { "File hanya $mb MB, unduhan tidak lengkap atau bukan model" }
        val detail = OrtEnvironment.getEnvironment().createSession(temp.absolutePath, sessionOptions()).use { m ->
            fun describe(info: Map<String, ai.onnxruntime.NodeInfo>) = info.entries.joinToString { (name, node) ->
                val tensor = node.info as? ai.onnxruntime.TensorInfo
                val shape = tensor?.shape?.joinToString(" x ")
                name + ": " + tensor?.type + " [" + shape + "]"
            }
            "Input: ${describe(m.inputInfo)}\nOutput: ${describe(m.outputInfo)}"
        }
        check(temp.renameTo(File(filesDir, "model$slot.onnx"))) { "Model gagal disimpan" }
        return "${MODELS[slot]} siap ($mb MB)\n$detail"
    }
}
