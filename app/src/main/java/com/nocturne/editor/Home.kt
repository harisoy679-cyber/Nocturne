package com.nocturne.editor

import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.random.Random

// Banner langit malam yang digambar langsung (tanpa file gambar)
@Composable
private fun Hero(onOpen: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(24.dp))) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(listOf(Color(0xFF07080B), Color(0xFF1A1C24), Color(0xFF3A2E2C))))
            val random = Random(7)
            repeat(70) {
                val t = random.nextFloat()
                val center = Offset(size.width * (0.35f + t * 0.6f + random.nextFloat() * 0.1f), size.height * (1 - t))
                drawCircle(Color(0x0CE8C9A8), (20 + random.nextInt(30)).dp.toPx(), center)
            }
            repeat(320) {
                drawCircle(Color.White, (0.3f + random.nextFloat() * random.nextFloat() * 1.4f).dp.toPx(),
                    Offset(random.nextFloat() * size.width, random.nextFloat() * size.height), 0.3f + random.nextFloat() * 0.7f)
            }
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)), startY = size.height * 0.4f))
        }
        Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
            Text("Olah langit malam Anda", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Button(onOpen, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) {
                Text("Buka foto")
            }
        }
    }
}

@Composable
fun Library(
    recents: List<Uri>, ready: List<Boolean>, status: String,
    onOpen: () -> Unit, onModel: (Int) -> Unit, thumbnail: @Composable (Uri) -> Unit,
) {
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Nocturne v13", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Hero(onOpen)
                if (status.isNotEmpty()) Text(status, fontSize = 12.sp)
                Text("Model AI", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MODELS.forEachIndexed { i, name ->
                        Surface({ onModel(i) }, Modifier.weight(1f).height(84.dp),
                            shape = RoundedCornerShape(16.dp), color = Color(0xFF1F1F1F)) {
                            Column(Modifier.padding(12.dp), Arrangement.SpaceBetween) {
                                Text(name, fontSize = 12.sp, maxLines = 2)
                                Text(if (ready[i]) "● Siap" else "+ Impor", fontSize = 11.sp,
                                    color = if (ready[i]) Color(0xFF6FD08C) else Color(0xFF9A9A9A))
                            }
                        }
                    }
                }
                Text("Terakhir dibuka", fontWeight = FontWeight.SemiBold)
                if (recents.isEmpty()) Text("Belum ada foto", color = Color(0xFF9A9A9A), fontSize = 13.sp)
            }
        }
        items(recents, key = { it.toString() }) { uri ->
            Box(Modifier.clip(RoundedCornerShape(12.dp))) { thumbnail(uri) }
        }
    }
}
