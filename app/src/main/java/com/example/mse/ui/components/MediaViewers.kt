package com.example.mse.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.example.mse.logic.DocxText
import com.example.mse.logic.ImageSampling
import com.example.mse.model.MediaItem
import com.example.mse.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

data class CacheStats(val memoryHits: Int = 0, val diskHits: Int = 0, val decoded: Int = 0)

fun decodeSampled(file: File, reqW: Int, reqH: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    val opts = BitmapFactory.Options().apply { inSampleSize = ImageSampling.inSampleSize(bounds.outWidth, bounds.outHeight, reqW, reqH) }
    return BitmapFactory.decodeFile(file.path, opts)
}

fun imageSize(file: File): Pair<Int, Int>? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, o)
    return if (o.outWidth > 0) o.outWidth to o.outHeight else null
}

// Дворівневий кеш мініатюр: LRU у пам'яті (1/8 heap) + JPEG-мініатюри в cacheDir. Після перезапуску
// застосунку повторне декодування великих фото й рендер PDF не потрібні — читається готовий файл ~20 КБ.
object ThumbnailCache {
    private val memory = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }
    val stats = MutableStateFlow(CacheStats())

    // PdfRenderer не потокобезпечний і дозволяє відкрити лише одну сторінку одночасно.
    val pdfLock = Mutex()

    suspend fun load(context: Context, item: MediaItem, file: File, sizePx: Int): Bitmap? {
        val key = "${item.id}_$sizePx"
        memory.get(key)?.let { stats.update { s -> s.copy(memoryHits = s.memoryHits + 1) }; return it }
        return withContext(Dispatchers.IO) {
            val disk = File(File(context.cacheDir, "thumbs").apply { mkdirs() }, "$key.jpg")
            val bmp = if (disk.exists()) {
                stats.update { s -> s.copy(diskHits = s.diskHits + 1) }
                BitmapFactory.decodeFile(disk.path)
            } else {
                val made = when {
                    item.kind.isPhoto -> decodeSampled(file, sizePx, sizePx)
                    item.kind == MediaKind.PDF -> renderPdfPage(file, 0, sizePx)
                    else -> null
                }
                made?.also {
                    disk.outputStream().use { o -> it.compress(Bitmap.CompressFormat.JPEG, 85, o) }
                    stats.update { s -> s.copy(decoded = s.decoded + 1) }
                }
            }
            bmp?.also { memory.put(key, it) }
        }
    }

    fun evict(context: Context, id: String) {
        memory.snapshot().keys.filter { it.startsWith(id) }.forEach(memory::remove)
        File(context.cacheDir, "thumbs").listFiles { f -> f.name.startsWith(id) }?.forEach { it.delete() }
    }

    suspend fun renderPdfPage(file: File, index: Int, widthPx: Int): Bitmap? = pdfLock.withLock {
        runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { r ->
                    r.openPage(index).use { page ->
                        val h = (widthPx.toFloat() * page.height / page.width).toInt()
                        Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888).also { bmp ->
                            bmp.eraseColor(AColor.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }
            }
        }.getOrNull()
    }

    fun pdfPageCount(file: File): Int = runCatching {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { PdfRenderer(it).use { r -> r.pageCount } }
    }.getOrDefault(0)
}

@Composable
fun MediaThumb(item: MediaItem, file: File, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { 160.dp.roundToPx() }
    val bmp by produceState<Bitmap?>(null, item.id) { value = ThumbnailCache.load(context, item, file, px) }
    Box(modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), item.displayName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(
            if (item.kind == MediaKind.PDF) Icons.Default.PictureAsPdf else Icons.Default.Description, null,
            tint = if (item.kind == MediaKind.PDF) Color(0xFFC62828) else Color(0xFF1565C0), modifier = Modifier.fillMaxSize(0.45f)
        )
    }
}

@Composable
fun PhotoViewer(file: File, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        // Декодуємо під розмір екрана, а не в оригінальній роздільності: 12-Мп фото займало б ~48 МБ.
        val bmp by produceState<Bitmap?>(null, file) { value = withContext(Dispatchers.IO) { decodeSampled(file, w, h) } }
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        val b = bmp
        if (b == null) CircularProgressIndicator()
        else Image(
            b.asImageBitmap(), null,
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        offset = if (scale == 1f) Offset.Zero else offset + pan
                    }
                }
                .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
            contentScale = ContentScale.Fit
        )
    }
}

@Composable
fun PdfViewer(file: File, modifier: Modifier = Modifier) {
    val count = remember(file) { ThumbnailCache.pdfPageCount(file) }
    BoxWithConstraints(modifier.fillMaxSize().background(Color(0xFF424242))) {
        val width = constraints.maxWidth
        if (count == 0) Text("PDF пошкоджено або захищено паролем", color = Color.White, modifier = Modifier.align(Alignment.Center))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(8.dp)) {
            itemsIndexed(List(count) { it }) { _, page ->
                val bmp by produceState<Bitmap?>(null, file, page) { value = ThumbnailCache.renderPdfPage(file, page, width) }
                Box(Modifier.fillMaxWidth().aspectRatio(0.707f).background(Color.White), contentAlignment = Alignment.Center) {
                    val b = bmp
                    if (b == null) CircularProgressIndicator() else Image(b.asImageBitmap(), "Сторінка ${page + 1}", Modifier.fillMaxSize())
                    Text("${page + 1} / $count", Modifier.align(Alignment.BottomEnd).padding(6.dp), style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                }
            }
        }
    }
}

@Composable
fun DocxViewer(file: File, modifier: Modifier = Modifier) {
    val paragraphs by produceState<List<String>?>(null, file) {
        value = withContext(Dispatchers.IO) {
            runCatching { ZipFile(file).use { z -> DocxText.paragraphs(z.getInputStream(z.getEntry("word/document.xml")).bufferedReader().readText()) } }
                .getOrElse { listOf("Не вдалося прочитати документ: ${it.message}") }
        }
    }
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val p = paragraphs
        if (p == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
        else LazyColumn(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(p) { i, text ->
                Text(text, style = if (i == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
