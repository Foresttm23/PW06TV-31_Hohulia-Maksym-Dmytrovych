package com.example.mse.ui.screens.task22

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.mse.data.repository.EnergyFileRepository
import com.example.mse.data.source.InternalFileStore
import com.example.mse.model.Cascade
import com.example.mse.model.EnergyRecord
import com.example.mse.model.FileFormat
import com.example.mse.model.PeriodPreset
import com.example.mse.model.RecordSort
import com.example.mse.model.RecordStatus
import com.example.mse.model.StationKind
import com.example.mse.ui.components.DailyBarChart
import com.example.mse.ui.components.LabeledValue
import com.example.mse.ui.components.SectionTitle
import com.example.mse.ui.components.ShareDonut
import com.example.mse.ui.components.StateColors
import com.example.mse.ui.components.StatusPill
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun date(ms: Long) = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(ms))

fun recordStatusColor(s: RecordStatus) = when (s) {
    RecordStatus.NORMAL -> StateColors.Ok
    RecordStatus.LIMITED -> StateColors.Warning
    RecordStatus.REPAIR -> StateColors.Neutral
    RecordStatus.ALARM -> StateColors.Danger
}

@Composable
fun EnergyFilesScreen(viewModel: EnergyFilesViewModel? = null) {
    val context = LocalContext.current
    val vm: EnergyFilesViewModel = viewModel ?: viewModel(
        factory = viewModelFactory {
            initializer { EnergyFilesViewModel(EnergyFileRepository(InternalFileStore(File(context.filesDir, "energy")))) }
        }
    )
    val s by vm.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(s.message) {
        s.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() }
    }
    // SAF: користувач сам обирає, куди зберегти копію та звідки імпортувати — дозвіл на сховище не потрібен.
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        vm.export { text -> context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) } }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        vm.import { context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) } }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { vm.openForm(true) }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Новий запис") })
        }
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(340.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 88.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(padding).fillMaxSize()
        ) {
            fullSpan { SectionTitle("Журнал генерації каскаду (CSV / JSON)", "Файли у внутрішньому сховищі · аналітика за обраний період") }
            fullSpan { StoragePanel(s, vm, onExport = { exportLauncher.launch("hpp_energy." + s.format.name.lowercase()) }, onImport = { importLauncher.launch(arrayOf("text/*", "application/json", "*/*")) }) }
            if (s.parseErrors.isNotEmpty()) fullSpan { ErrorsPanel(s.parseErrors) }
            item { FiltersPanel(s, vm) }
            item { SummaryPanel(s) }
            item {
                Panel("Добова генерація, МВт·год") {
                    if (s.summary.daily.isEmpty()) Text("Немає даних за обраний період", style = MaterialTheme.typography.bodySmall)
                    else DailyBarChart(s.summary.daily, MaterialTheme.colorScheme.primary)
                    Text("Натисніть на стовпчик, щоб побачити значення", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Panel("Частка станцій у генерації") {
                    if (s.summary.shares.isEmpty()) Text("Немає даних", style = MaterialTheme.typography.bodySmall)
                    else ShareDonut(s.summary.shares)
                }
            }
            fullSpan { SortRow(s, vm) }
            items(s.visible.take(MAX_ROWS), key = { it.id }) { r -> RecordRow(r, onDelete = { vm.deleteRecord(r.id) }) }
            if (s.visible.size > MAX_ROWS) fullSpan {
                Text("Показано $MAX_ROWS з ${s.visible.size}; звузьте період або фільтри", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (s.formOpen) RecordFormDialog(s.form, vm)
}

private const val MAX_ROWS = 150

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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun StoragePanel(s: FilesUiState, vm: EnergyFilesViewModel, onExport: () -> Unit, onImport: () -> Unit) {
    Panel("Файл-сховище") {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            FileFormat.entries.forEachIndexed { i, f ->
                SegmentedButton(
                    selected = s.format == f, onClick = { vm.setFormat(f) },
                    shape = SegmentedButtonDefaults.itemShape(i, FileFormat.entries.size)
                ) { Text(f.title) }
            }
        }
        if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(
            if (s.fileMissing) "${s.format.fileName}: файл ще не створено — додайте запис або згенеруйте демо-дані"
            else "${s.format.fileName} · ${"%.1f".format(Locale.US, s.fileBytes / 1024.0)} КБ · ${s.records.size} записів",
            style = MaterialTheme.typography.bodySmall
        )
        val other = if (s.format == FileFormat.CSV) FileFormat.JSON else FileFormat.CSV
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(onClick = { vm.reload() }, label = { Text("Перечитати") })
            AssistChip(onClick = { vm.generateDemo() }, label = { Text("Демо-дані 90 діб") })
            AssistChip(onClick = { vm.convertTo(other) }, enabled = s.records.isNotEmpty(), label = { Text("Зберегти як ${other.title}") })
            AssistChip(onClick = onExport, enabled = s.visible.isNotEmpty(), label = { Text("Експорт вибірки") })
            AssistChip(onClick = onImport, label = { Text("Імпорт файла") })
            AssistChip(onClick = { vm.corruptFile() }, enabled = !s.fileMissing, label = { Text("Пошкодити (демо)") })
            AssistChip(onClick = { vm.clearFile() }, enabled = !s.fileMissing, label = { Text("Видалити файл") })
        }
    }
}

@Composable
private fun ErrorsPanel(errors: List<String>) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Пропущено пошкоджених записів: ${errors.size}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
            errors.take(6).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer) }
            if (errors.size > 6) Text("… ще ${errors.size - 6}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun FiltersPanel(s: FilesUiState, vm: EnergyFilesViewModel) {
    var rangeOpen by remember { mutableStateOf(false) }
    Panel("Період і фільтри") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PeriodPreset.entries.forEach { p ->
                FilterChip(
                    selected = s.query.period == p,
                    onClick = { if (p == PeriodPreset.CUSTOM) rangeOpen = true else vm.setPeriod(p) },
                    label = {
                        Text(
                            if (p == PeriodPreset.CUSTOM && s.query.period == p && s.query.customFromMs != null)
                                "${date(s.query.customFromMs)}–${s.query.customToMs?.let(::date) ?: "…"}" else p.title
                        )
                    }
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StationKind.entries.forEach { k -> FilterChip(s.query.kinds.contains(k), { vm.toggleKind(k) }, { Text(k.title) }) }
            RecordStatus.entries.forEach { st -> FilterChip(s.query.statuses.contains(st), { vm.toggleStatus(st) }, { Text(st.title) }) }
        }
        Text("Станції", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Cascade.stations.forEach { (name, _) ->
                FilterChip(s.query.stations.contains(name), { vm.toggleStation(name) }, { Text(name.replace(" ГЕС", "").replace(" ГАЕС", " ГАЕС")) })
            }
        }
        TextButton(onClick = vm::resetFilters) { Text("Скинути фільтри") }
    }
    if (rangeOpen) {
        val state = rememberDateRangePickerState(s.query.customFromMs, s.query.customToMs)
        DatePickerDialog(
            onDismissRequest = { rangeOpen = false },
            confirmButton = {
                TextButton(onClick = { vm.setCustomRange(state.selectedStartDateMillis, state.selectedEndDateMillis); rangeOpen = false }, enabled = state.selectedStartDateMillis != null) { Text("Застосувати") }
            },
            dismissButton = { TextButton(onClick = { rangeOpen = false }) { Text("Скасувати") } }
        ) { DateRangePicker(state, Modifier.height(480.dp), title = { Text("Свій період", Modifier.padding(16.dp)) }) }
    }
}

@Composable
private fun SummaryPanel(s: FilesUiState) {
    Panel("Підсумки вибірки") {
        Row {
            LabeledValue("Записів", "${s.summary.count}", Modifier.weight(1f))
            LabeledValue("Генерація", "%.1f ГВт·год".format(Locale.US, s.summary.totalMwh / 1000), Modifier.weight(1f))
        }
        Row {
            LabeledValue("Середній рівень", "%.2f м".format(Locale.US, s.summary.averageLevelM), Modifier.weight(1f))
            LabeledValue("Аварій", "${s.summary.alarms}", Modifier.weight(1f), valueColor = if (s.summary.alarms > 0) StateColors.Danger else StateColors.Ok)
        }
        val top = s.summary.shares.firstOrNull()
        if (top != null) Text("Лідер: ${top.station} — ${"%.0f".format(Locale.US, top.mwh)} МВт·год", style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SortRow(s: FilesUiState, vm: EnergyFilesViewModel) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.Center) {
        Text("Записи (${s.visible.size}) · сортування:", style = MaterialTheme.typography.titleSmall, modifier = Modifier.align(Alignment.CenterVertically))
        RecordSort.entries.forEach { sort ->
            FilterChip(
                selected = s.query.sort == sort, onClick = { vm.setSort(sort) }, label = { Text(sort.title) },
                trailingIcon = if (s.query.sort == sort) ({ Icon(if (s.query.descending) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward, null) }) else null
            )
        }
    }
}

@Composable
private fun RecordRow(r: EnergyRecord, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(r.station, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${date(r.timestampMs)} · ${"%.0f".format(Locale.US, r.generationMwh)} МВт·год · ${"%.2f".format(Locale.US, r.levelM)} м",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            StatusPill(r.status.title, recordStatusColor(r.status))
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Видалити") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RecordFormDialog(f: RecordForm, vm: EnergyFilesViewModel) {
    var stationMenu by remember { mutableStateOf(false) }
    var dateOpen by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { vm.openForm(false) },
        title = { Text("Новий запис генерації") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    OutlinedButton(onClick = { stationMenu = true }, Modifier.fillMaxWidth()) {
                        Text("${f.station} (${Cascade.kindOf(f.station)?.title})")
                    }
                    DropdownMenu(stationMenu, { stationMenu = false }) {
                        Cascade.stations.forEach { (name, kind) ->
                            DropdownMenuItem(text = { Text("$name · ${kind.title}") }, onClick = { vm.editForm { it.copy(station = name) }; stationMenu = false })
                        }
                    }
                }
                OutlinedButton(onClick = { dateOpen = true }, Modifier.fillMaxWidth()) { Text("Дата: ${f.dateMs?.let(::date) ?: "не обрано"}") }
                f.dateError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                OutlinedTextField(
                    f.generation, { v -> vm.editForm { it.copy(generation = v, generationError = null) } },
                    label = { Text("Генерація за добу, МВт·год") }, isError = f.generationError != null,
                    supportingText = f.generationError?.let { { Text(it) } }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    f.level, { v -> vm.editForm { it.copy(level = v, levelError = null) } },
                    label = { Text("Рівень верхнього б'єфа, м") }, isError = f.levelError != null,
                    supportingText = f.levelError?.let { { Text(it) } }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RecordStatus.entries.forEach { st -> FilterChip(f.status == st, { vm.editForm { it.copy(status = st) } }, { Text(st.title) }) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.submitForm() }) { Text("Зберегти") } },
        dismissButton = { TextButton(onClick = { vm.openForm(false) }) { Text("Скасувати") } }
    )
    if (dateOpen) {
        val state = rememberDatePickerState(f.dateMs)
        DatePickerDialog(
            onDismissRequest = { dateOpen = false },
            confirmButton = { TextButton(onClick = { vm.editForm { it.copy(dateMs = state.selectedDateMillis, dateError = null) }; dateOpen = false }) { Text("OK") } }
        ) { DatePicker(state) }
    }
}
