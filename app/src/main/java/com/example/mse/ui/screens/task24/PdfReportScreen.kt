package com.example.mse.ui.screens.task24

import android.content.Intent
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.example.mse.data.repository.EnergyFileRepository
import com.example.mse.data.repository.LoadResult
import com.example.mse.data.source.AndroidPdfReportWriter
import com.example.mse.data.source.InternalFileStore
import com.example.mse.model.Cascade
import com.example.mse.model.FileFormat
import com.example.mse.model.GeneratedReport
import com.example.mse.model.ReportSection
import com.example.mse.ui.components.PdfViewer
import com.example.mse.ui.components.SectionTitle
import com.example.mse.ui.components.ThumbnailCache
import com.example.mse.ui.screens.task23.formatBytes
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfReportScreen() {
    val context = LocalContext.current
    val vm: PdfReportViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val repo = EnergyFileRepository(InternalFileStore(File(context.filesDir, "energy")))
                PdfReportViewModel(
                    loadRecords = {
                        // Беремо той файл журналу (CSV чи JSON), де більше валідних записів.
                        FileFormat.entries.map { f -> (repo.load(f) as? LoadResult.Loaded)?.report?.records.orEmpty() }.maxBy { it.size }
                    },
                    writer = AndroidPdfReportWriter(),
                    dir = File(context.filesDir, "reports"),
                    pageCounter = ThumbnailCache::pdfPageCount
                )
            }
        }
    )
    val s by vm.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) { s.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() } }

    Scaffold(contentWindowInsets = WindowInsets(0), snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(340.dp),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(padding).fillMaxSize()
        ) {
            fullSpan { SectionTitle("PDF-звіти про стан каскаду", "Багатосторінковий документ: титулка, зміст, розділи, таблиці й графіки") }
            item {
                Panel("Параметри звіту") {
                    OutlinedTextField(
                        s.request.title, { v -> vm.edit { it.copy(title = v) } }, Modifier.fillMaxWidth(), label = { Text("Назва звіту") },
                        isError = s.titleError != null, supportingText = s.titleError?.let { { Text(it) } }, singleLine = true
                    )
                    OutlinedTextField(
                        s.request.author, { v -> vm.edit { it.copy(author = v) } }, Modifier.fillMaxWidth(), label = { Text("Сформував (ПІБ, посада)") },
                        isError = s.authorError != null, supportingText = s.authorError?.let { { Text(it) } }, singleLine = true
                    )
                    OutlinedTextField(
                        s.request.notes, { v -> vm.edit { it.copy(notes = v) } }, Modifier.fillMaxWidth(), label = { Text("Примітки оператора") },
                        minLines = 2, maxLines = 5
                    )
                    Text("Період", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(7, 30, 90).forEach { d -> FilterChip(s.request.periodDays == d, { vm.edit { it.copy(periodDays = d) } }, { Text("$d діб") }) }
                    }
                    Text(s.dataLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Panel("Станції та розділи") {
                    Text(if (s.request.stations.isEmpty()) "Станції: усі" else "Станції: ${s.request.stations.size}", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Cascade.stations.forEach { (name, _) -> FilterChip(name in s.request.stations, { vm.toggleStation(name) }, { Text(name) }) }
                    }
                    ReportSection.entries.forEach { sec ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(sec in s.request.sections, { vm.toggleSection(sec) })
                            Text(sec.title, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    s.sectionsError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            }
            fullSpan {
                Panel("Генерація") {
                    if (s.generating) {
                        val (p, t) = s.progress ?: (0 to 0)
                        Text(if (t == 0) "Підготовка даних і розкладка сторінок…" else "Сторінка $p з $t", style = MaterialTheme.typography.bodyMedium)
                        if (t == 0) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator({ p.toFloat() / t }, Modifier.fillMaxWidth())
                        OutlinedButton(onClick = vm::cancel) { Text("Скасувати") }
                    } else {
                        Button(onClick = vm::generate, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.PictureAsPdf, null)
                            Text("  Сформувати PDF")
                        }
                    }
                }
            }
            fullSpan { Text("Збережені звіти (${s.reports.size}) · filesDir/reports", style = MaterialTheme.typography.titleSmall) }
            items(s.reports, key = { it.path }) { r -> ReportCard(r, vm) }
        }
    }
    s.preview?.let { PreviewDialog(it, vm) }
}

private fun LazyGridScope.fullSpan(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
private fun Panel(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

private fun share(context: android.content.Context, r: GeneratedReport) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", File(r.path))
    val send = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Надіслати звіт"))
}

@Composable
private fun ReportCard(r: GeneratedReport, vm: PdfReportViewModel) {
    val context = LocalContext.current
    Card(onClick = { vm.open(r) }, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.PictureAsPdf, null, tint = androidx.compose.ui.graphics.Color(0xFFC62828))
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(r.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${r.pages} стор. · ${formatBytes(r.sizeBytes)} · ${SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(r.createdMs))}",
                    style = MaterialTheme.typography.labelSmall
                )
            }
            IconButton(onClick = { share(context, r) }) { Icon(Icons.Default.Share, "Поділитися") }
            IconButton(onClick = { vm.delete(r) }) { Icon(Icons.Default.Delete, "Видалити") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewDialog(r: GeneratedReport, vm: PdfReportViewModel) {
    Dialog(onDismissRequest = { vm.open(null) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            contentWindowInsets = WindowInsets(0),
            topBar = {
                TopAppBar(
                    title = { Text(r.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall) },
                    navigationIcon = { IconButton(onClick = { vm.open(null) }) { Icon(Icons.Default.Close, "Закрити") } }
                )
            }
        ) { p -> PdfViewer(File(r.path), Modifier.padding(p)) }
    }
}
