package com.example.mse.ui.screens.task23

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.mse.data.source.DemoMediaFactory
import com.example.mse.data.source.FileMediaVault
import com.example.mse.logic.MediaNames
import com.example.mse.model.Cascade
import com.example.mse.model.MediaGroup
import com.example.mse.model.MediaItem
import com.example.mse.model.MediaKind
import com.example.mse.model.MediaSort
import com.example.mse.ui.components.DocxViewer
import com.example.mse.ui.components.MediaThumb
import com.example.mse.ui.components.PdfViewer
import com.example.mse.ui.components.PhotoViewer
import com.example.mse.ui.components.SectionTitle
import com.example.mse.ui.components.ThumbnailCache
import com.example.mse.ui.components.imageSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatBytes(b: Long): String = when {
    b >= 1024 * 1024 -> "%.1f МБ".format(Locale.US, b / 1048576.0)
    b >= 1024 -> "%.0f КБ".format(Locale.US, b / 1024.0)
    else -> "$b Б"
}

private fun stamp(ms: Long) = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(ms))

private fun displayName(context: Context, uri: Uri): String =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: uri.lastPathSegment ?: "Файл"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MediaLibraryScreen() {
    val context = LocalContext.current
    val vm: MediaLibraryViewModel = viewModel(
        factory = viewModelFactory { initializer { MediaLibraryViewModel(FileMediaVault(File(context.filesDir, "media"), ::imageSize)) } }
    )
    val s by vm.uiState.collectAsStateWithLifecycle()
    val cache by ThumbnailCache.stats.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(s.message) { s.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() } }

    // Системний вибір файлів (SAF) дає тимчасовий доступ лише до обраних документів — READ_EXTERNAL_STORAGE не потрібен.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.importFiles(uris.map { uri -> PendingFile(displayName(context, uri)) { context.contentResolver.openInputStream(uri)!! } })
    }
    val shot = remember { File(File(context.cacheDir, "camera").apply { mkdirs() }, "shot.jpg") }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) vm.importFiles(listOf(PendingFile("Фото з камери ${SimpleDateFormat("yyyy-MM-dd HH-mm", Locale.US).format(Date())}.jpg") { shot.inputStream() }))
    }

    Scaffold(contentWindowInsets = WindowInsets(0), snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(if (s.grid) 112.dp else 330.dp),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(padding).fillMaxSize()
        ) {
            fullSpan { SectionTitle("Фото та документи об'єкта", "Внутрішнє сховище застосунку · перевірка типу за сигнатурою") }
            fullSpan {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(Cascade.stations) { i, (name, _) ->
                        FilterChip(s.objectIndex == i, { vm.selectObject(i) }, { Text(name) })
                    }
                }
            }
            fullSpan {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(s.objectName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "Фото: ${s.counts[MediaGroup.PHOTO] ?: 0} · PDF: ${s.counts[MediaGroup.PDF] ?: 0} · DOCX: ${s.counts[MediaGroup.DOCX] ?: 0} · " +
                                "разом ${formatBytes(s.totalBytes)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "Кеш мініатюр: з пам'яті ${cache.memoryHits}, з диска ${cache.diskHits}, створено ${cache.decoded}",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistChip(
                                onClick = { picker.launch(arrayOf("image/*", "application/pdf", MediaKind.DOCX.mime)) },
                                label = { Text("Додати файли") }, leadingIcon = { Icon(Icons.Default.UploadFile, null) }
                            )
                            AssistChip(
                                onClick = { camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", shot)) },
                                label = { Text("Камера") }, leadingIcon = { Icon(Icons.Default.PhotoCamera, null) }
                            )
                            AssistChip(onClick = {
                                scope.launch {
                                    val files = withContext(Dispatchers.IO) { DemoMediaFactory.create(context, s.objectName) }
                                    vm.importFiles(files.map { (name, f) -> PendingFile(name) { f.inputStream() } })
                                }
                            }, label = { Text("Демо-файли") })
                        }
                        s.importing?.let { (i, n) ->
                            Text("Імпорт ${i + 1} з $n…", style = MaterialTheme.typography.labelSmall)
                            LinearProgressIndicator({ (i + 1f) / n }, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            if (s.rejected.isNotEmpty()) fullSpan {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Відхилено при імпорті:", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                        s.rejected.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer) }
                    }
                }
            }
            fullSpan {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        s.query.search, vm::setSearch, Modifier.fillMaxWidth(), singleLine = true,
                        placeholder = { Text("Пошук за назвою") }, leadingIcon = { Icon(Icons.Default.Search, null) }
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MediaGroup.entries.forEach { g -> FilterChip(g in s.query.groups, { vm.toggleGroup(g) }, { Text(g.title) }) }
                        MediaSort.entries.forEach { sort ->
                            FilterChip(
                                s.query.sort == sort, { vm.setSort(sort) }, { Text(sort.title) },
                                trailingIcon = if (s.query.sort == sort) ({ Icon(if (s.query.descending) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward, null, Modifier.size(16.dp)) }) else null
                            )
                        }
                        IconButton(onClick = { vm.setGrid(!s.grid) }) {
                            Icon(if (s.grid) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView, if (s.grid) "Список" else "Галерея")
                        }
                    }
                }
            }
            if (s.visible.isEmpty()) fullSpan {
                Text(
                    if (s.items.isEmpty()) "Файлів ще немає — додайте з пам'яті пристрою, зніміть фото або завантажте демо-файли"
                    else "Нічого не знайдено за фільтрами",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp)
                )
            }
            items(s.visible, key = { it.id }) { item ->
                if (s.grid) GridTile(item, vm) else ListRow(item, vm)
            }
        }
    }

    s.preview?.let { PreviewDialog(it, vm) }
    s.renaming?.let { RenameDialog(it, s.renameError, vm) }
}

private fun LazyGridScope.fullSpan(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridTile(item: MediaItem, vm: MediaLibraryViewModel) {
    Column(Modifier.combinedClickable(onClick = { vm.open(item) }, onLongClick = { vm.startRename(item) })) {
        MediaThumb(item, vm.vaultFile(item), Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)))
        Text(item.displayName, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ListRow(item: MediaItem, vm: MediaLibraryViewModel) {
    Card(onClick = { vm.open(item) }, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MediaThumb(item, vm.vaultFile(item), Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)))
            Column(Modifier.weight(1f)) {
                Text(item.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${item.kind.title} · ${formatBytes(item.sizeBytes)}" + (if (item.width != null) " · ${item.width}×${item.height}" else "") + " · ${stamp(item.addedAtMs)}",
                    style = MaterialTheme.typography.labelSmall
                )
            }
            IconButton(onClick = { vm.startRename(item) }) { Icon(Icons.Default.Edit, "Перейменувати") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewDialog(item: MediaItem, vm: MediaLibraryViewModel) {
    val context = LocalContext.current
    Dialog(onDismissRequest = { vm.open(null) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            contentWindowInsets = WindowInsets(0),
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(item.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            Text("${item.kind.title} · ${formatBytes(item.sizeBytes)}", style = MaterialTheme.typography.labelSmall)
                        }
                    },
                    navigationIcon = { IconButton(onClick = { vm.open(null) }) { Icon(Icons.Default.Close, "Закрити") } },
                    actions = {
                        IconButton(onClick = { vm.startRename(item) }) { Icon(Icons.Default.Edit, "Перейменувати") }
                        IconButton(onClick = { ThumbnailCache.evict(context, item.id); vm.delete(item) }) { Icon(Icons.Default.Delete, "Видалити") }
                    }
                )
            }
        ) { p ->
            val file = vm.vaultFile(item)
            val m = Modifier.padding(p)
            when {
                item.kind.isPhoto -> PhotoViewer(file, m)
                item.kind == MediaKind.PDF -> PdfViewer(file, m)
                else -> DocxViewer(file, m)
            }
        }
    }
}

@Composable
private fun RenameDialog(item: MediaItem, error: String?, vm: MediaLibraryViewModel) {
    var text by remember(item.id) { mutableStateOf(MediaNames.baseName(item.displayName)) }
    AlertDialog(
        onDismissRequest = { vm.startRename(null) },
        title = { Text("Перейменувати") },
        text = {
            OutlinedTextField(
                text, { text = it }, singleLine = true, isError = error != null,
                supportingText = { Text(error ?: "Розширення .${item.kind.extension} збережеться") },
                suffix = { Text(".${item.kind.extension}") }
            )
        },
        confirmButton = { TextButton(onClick = { vm.rename(text) }) { Text("Зберегти") } },
        dismissButton = { TextButton(onClick = { vm.startRename(null) }) { Text("Скасувати") } }
    )
}
