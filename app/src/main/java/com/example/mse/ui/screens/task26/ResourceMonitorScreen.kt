package com.example.mse.ui.screens.task26

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.mse.data.source.AndroidResourceProbes
import com.example.mse.data.source.DataStoreThemeStore
import com.example.mse.logic.ResourceMath
import com.example.mse.model.ResourceKind
import com.example.mse.model.ResourceLevel
import com.example.mse.model.ThemeMode
import com.example.mse.ui.components.AreaHistory
import com.example.mse.ui.components.BatteryGlyph
import com.example.mse.ui.components.CoreBars
import com.example.mse.ui.components.LabeledValue
import com.example.mse.ui.components.ResourceRing
import com.example.mse.ui.components.SectionTitle
import com.example.mse.ui.components.StateColors
import com.example.mse.ui.components.StatusPill
import com.example.mse.ui.components.scaleColor
import java.util.Locale

private fun pct(v: Double) = "%.0f %%".format(Locale.US, v)

fun levelColor(l: ResourceLevel) = when (l) {
    ResourceLevel.OK -> StateColors.Ok
    ResourceLevel.WARN -> StateColors.Warning
    ResourceLevel.CRITICAL -> StateColors.Danger
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResourceMonitorScreen() {
    val context = LocalContext.current
    val vm: ResourceMonitorViewModel = viewModel(
        factory = viewModelFactory {
            initializer { ResourceMonitorViewModel(AndroidResourceProbes(context.applicationContext), DataStoreThemeStore.get(context)) }
        }
    )
    val s by vm.uiState.collectAsStateWithLifecycle()

    LazyVerticalGrid(
        columns = GridCells.Adaptive(320.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        fullSpan {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SectionTitle("Моніторинг ресурсів пристрою", "Планшет диспетчера ГЕС · ${s.cores} ядер · вимір №${s.samples}")
                }
                IconButton(onClick = vm::togglePause) {
                    Icon(if (s.paused) Icons.Default.PlayArrow else Icons.Default.Pause, if (s.paused) "Продовжити" else "Пауза")
                }
            }
        }
        fullSpan {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Інтервал:", Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelLarge)
                listOf(500L, 1000L, 2000L, 5000L).forEach { ms ->
                    FilterChip(s.intervalMs == ms, { vm.setInterval(ms) }, { Text(if (ms < 1000) "$ms мс" else "${ms / 1000} с") })
                }
            }
        }
        fullSpan {
            AnimatedVisibility(s.alerts.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Column(Modifier.padding(12.dp).animateContentSize()) {
                        s.alerts.forEach { a ->
                            Text("${a.kind.title}: ${a.message}", color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        item {
            ResourceCard(s, ResourceKind.CPU, s.cpuLevel, s.expanded == ResourceKind.CPU, vm::toggleExpanded) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ResourceRing(s.cpuPercent, pct(s.cpuPercent), "процес")
                    Column(Modifier.weight(1f)) {
                        AreaHistory(s.cpuHistory, ResourceMonitorViewModel.HISTORY, scaleColor((s.cpuPercent / 100).toFloat()))
                        Text("Потоків JVM: ${s.threads}", style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (s.stressWorkers > 0) {
                    Text("Стрес-тест: ${s.stressWorkers} потоки в окремому пулі (виміри не блокуються)", style = MaterialTheme.typography.labelSmall, color = StateColors.Warning)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                FilledTonalButton(onClick = { vm.toggleStress() }) { Text(if (s.stressWorkers > 0) "Зупинити стрес-тест" else "Стрес-тест CPU (20 с)") }
            }
        }
        item {
            ResourceCard(s, ResourceKind.MEMORY, s.memoryLevel, s.expanded == ResourceKind.MEMORY, vm::toggleExpanded) {
                val m = s.memory
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ResourceRing(m?.usedPercent ?: 0.0, pct(m?.usedPercent ?: 0.0), "RAM")
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        AreaHistory(s.memoryHistory, ResourceMonitorViewModel.HISTORY, MaterialTheme.colorScheme.primary)
                        if (m != null) {
                            Text("Вільно ${ResourceMath.bytes(m.availBytes.toDouble())} з ${ResourceMath.bytes(m.totalBytes.toDouble())}", style = MaterialTheme.typography.labelSmall)
                            Text("Heap: ${ResourceMath.bytes(m.heapUsedBytes.toDouble())} / ${ResourceMath.bytes(m.heapMaxBytes.toDouble())}", style = MaterialTheme.typography.labelSmall)
                            LinearProgressIndicator({ (m.heapPercent / 100).toFloat() }, Modifier.fillMaxWidth(), color = scaleColor((m.heapPercent / 100).toFloat()))
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { vm.addBallast() }) { Text("+32 МБ") }
                    OutlinedButton(onClick = vm::releaseBallast, enabled = s.ballastMb > 0) { Text("Звільнити") }
                    Text("Баласт: ${s.ballastMb} МБ", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        item {
            ResourceCard(s, ResourceKind.BATTERY, s.batteryLevel, s.expanded == ResourceKind.BATTERY, vm::toggleExpanded) {
                val b = s.battery
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    BatteryGlyph(b?.levelPercent ?: 0, b?.charging == true)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${b?.levelPercent ?: "—"} %", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text(if (b?.charging == true) "Заряджається · ${b.source}" else "Розряджається", style = MaterialTheme.typography.bodySmall)
                        if (b != null) Row {
                            LabeledValue("Температура", "%.1f °C".format(Locale.US, b.temperatureC), Modifier.weight(1f))
                            LabeledValue("Напруга", "${b.voltageMv} мВ", Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        item {
            ResourceCard(s, ResourceKind.NETWORK, ResourceLevel.OK, s.expanded == ResourceKind.NETWORK, vm::toggleExpanded) {
                Row {
                    LabeledValue("Мережа", s.network, Modifier.weight(1f))
                    LabeledValue("↓ Прийом", ResourceMath.speed(s.rxPerSec), Modifier.weight(1f), valueColor = Color(0xFF1E88E5))
                    LabeledValue("↑ Передача", ResourceMath.speed(s.txPerSec), Modifier.weight(1f), valueColor = Color(0xFFF4511E))
                }
                AreaHistory(s.rxHistory, ResourceMonitorViewModel.HISTORY, Color(0xFF1E88E5), max = null, second = s.txHistory, secondColor = Color(0xFFF4511E))
            }
        }
        item {
            ResourceCard(s, ResourceKind.STORAGE, s.storageLevel, s.expanded == ResourceKind.STORAGE, vm::toggleExpanded) {
                val st = s.storage
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ResourceRing(st?.usedPercent ?: 0.0, pct(st?.usedPercent ?: 0.0), "зайнято")
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (st != null) {
                            LabeledValue("Вільно", ResourceMath.bytes(st.freeBytes.toDouble()))
                            LabeledValue("Усього", ResourceMath.bytes(st.totalBytes.toDouble()))
                            LabeledValue("Дані застосунку (звіти, медіа, кеш)", ResourceMath.bytes(st.appBytes.toDouble()))
                        } else Text("Вимірювання…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item { ThemeCard(s, vm) }
    }
}

private fun LazyGridScope.fullSpan(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

// Картка розгортається натисканням: деталі (частоти ядер, історія заряду) показуються з анімацією.
@Composable
private fun ResourceCard(s: MonitorUiState, kind: ResourceKind, level: ResourceLevel, expanded: Boolean, onToggle: (ResourceKind) -> Unit, content: @Composable () -> Unit) {
    Card(onClick = { onToggle(kind) }, modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(kind.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                StatusPill(level.title, levelColor(level))
            }
            content()
            if (expanded) ExpandedDetails(kind, s)
        }
    }
}

@Composable
private fun ExpandedDetails(kind: ResourceKind, s: MonitorUiState) {
    when (kind) {
        ResourceKind.CPU -> {
            Text("Частоти ядер (scaling_cur_freq / max)", style = MaterialTheme.typography.labelMedium)
            if (s.coreFreqs.isEmpty()) Text("Частоти недоступні на цьому пристрої", style = MaterialTheme.typography.bodySmall)
            else CoreBars(s.coreFreqs)
        }
        ResourceKind.BATTERY -> {
            Text("Історія заряду за сеанс", style = MaterialTheme.typography.labelMedium)
            AreaHistory(s.batteryHistory, ResourceMonitorViewModel.HISTORY, StateColors.Ok)
            s.battery?.let { b ->
                Text("Стан: ${b.health}" + (b.currentMa?.let { " · струм $it мА" } ?: ""), style = MaterialTheme.typography.bodySmall)
            }
        }
        else -> Text("Вимірювання раз на ${s.intervalMs} мс у фоновому потоці", style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeCard(s: MonitorUiState, vm: ResourceMonitorViewModel) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Тема інтерфейсу (зберігається в DataStore)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEachIndexed { i, m ->
                    SegmentedButton(s.theme.mode == m, { vm.setThemeMode(m) }, SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size)) { Text(m.title) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Кольори з шпалер (Android 12+)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Switch(s.theme.dynamicColor, vm::setDynamicColor)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.tertiary,
                    MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.error
                ).forEach { c -> Box(Modifier.size(28.dp).background(c, RoundedCornerShape(6.dp))) }
            }
            Text("Компоненти беруть кольори з MaterialTheme — шкали й графіки перефарбовуються разом з темою.", style = MaterialTheme.typography.labelSmall)
        }
    }
}
