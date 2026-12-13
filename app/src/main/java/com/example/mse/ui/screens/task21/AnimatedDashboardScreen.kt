package com.example.mse.ui.screens.task21

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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
import com.example.mse.data.source.PhoneMotionSource
import com.example.mse.logic.DashboardMath
import com.example.mse.logic.ReservoirModel
import com.example.mse.model.AlarmLevel
import com.example.mse.model.ChartScale
import com.example.mse.model.ChartSensor
import com.example.mse.model.GaugePalette
import com.example.mse.model.GaugeStyle
import com.example.mse.ui.components.ArcGauge
import com.example.mse.ui.components.ArrowGlyph
import com.example.mse.ui.components.CompassDial
import com.example.mse.ui.components.DrawOnLevelChart
import com.example.mse.ui.components.LabeledValue
import com.example.mse.ui.components.LiveAxisChart
import com.example.mse.ui.components.ReservoirTank
import com.example.mse.ui.components.RollingValue
import com.example.mse.ui.components.SectionTitle
import com.example.mse.ui.components.StateColors
import com.example.mse.ui.components.StatusPill
import com.example.mse.ui.components.alarmPulse
import com.example.mse.ui.components.alarmTint
import com.example.mse.ui.components.axisColors
import java.util.Locale

@Composable
fun AnimatedDashboardScreen() {
    val context = LocalContext.current
    val vm: AnimatedDashboardViewModel = viewModel(
        factory = viewModelFactory { initializer { AnimatedDashboardViewModel(PhoneMotionSource(context.applicationContext)) } }
    )
    val s by vm.uiState.collectAsStateWithLifecycle()
    val alarm = updateTransition(s.alarm, label = "alarm")
    val tint = alarm.alarmTint()
    val pulse = alarm.alarmPulse()

    LazyVerticalGrid(
        columns = GridCells.Adaptive(330.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        fullSpan {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = tint.copy(alpha = 0.14f)),
                border = BorderStroke(2.dp, tint.copy(alpha = pulse))
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SectionTitle("Анімований дашборд ГЕС", "Датчики агрегату + рівень водосховища · єдиний стан тривоги")
                    }
                    StatusPill(s.alarm.title, tint)
                }
            }
        }
        item {
            Panel("Компас (вектор магнітного поля)", tint) {
                if (s.hasCompass) {
                    CompassDial(s.headingUnwrapped, ringColor = tint, accent = Color(s.style.palette.primary))
                    Text(
                        if (s.hasHeading) "Азимут осі агрегату: ${"%.0f".format(Locale.US, s.headingDeg)}°" else "Очікування даних магнітометра…",
                        style = MaterialTheme.typography.bodySmall
                    )
                } else Text("Магнітометр відсутній", color = MaterialTheme.colorScheme.error)
            }
        }
        item {
            Panel("Вібрація агрегату |a| − g", tint) {
                ArcGauge(
                    value = s.vibration, max = 6f, unit = "м/с²", label = s.vibrationAlarm.title,
                    style = GaugeStyle(palette = s.style.palette, sizeScale = 0.55f), warnAbove = DashboardMath.VIB_WARNING
                )
                val g = s.gyro
                Text(
                    "Гіроскоп: X ${"%+.0f".format(Locale.US, g.x)} · Y ${"%+.0f".format(Locale.US, g.y)} · Z ${"%+.0f".format(Locale.US, g.z)} °/с",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        fullSpan { ChartPanel(s, vm) }
        item { ReservoirPanel(s, vm, tint, pulse) }
        item { SettingsPanel(s, vm) }
    }
}

private fun LazyGridScope.fullSpan(content: @Composable () -> Unit) =
    item(span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
private fun Panel(title: String, accent: Color? = null, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = accent?.let { BorderStroke(1.dp, it.copy(alpha = 0.5f)) }
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChartPanel(s: DashboardUiState, vm: AnimatedDashboardViewModel) {
    Panel("Векторні дані в реальному часі: ${s.chartSensor.title}, ${s.chartSensor.unit}") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ChartSensor.entries.forEach { c ->
                val enabled = if (c == ChartSensor.ACCEL) s.hasAccel else s.hasGyro
                FilterChip(selected = s.chartSensor == c, enabled = enabled, onClick = { vm.setChartSensor(c) }, label = { Text(c.title) })
            }
            val colors = axisColors(s.style)
            listOf("X", "Y", "Z").forEachIndexed { i, name ->
                FilterChip(
                    selected = i in s.style.axes, onClick = { vm.toggleAxis(i) },
                    label = { Text(name, color = colors[i], fontWeight = FontWeight.Bold) }
                )
            }
            OutlinedButton(onClick = vm::togglePause) { Text(if (s.paused) "Продовжити" else "Пауза") }
        }
        LiveAxisChart(s.chartHistory, AnimatedDashboardViewModel.HISTORY, s.chartRange, s.style)
        Text(
            "Шкала ±${"%.3g".format(Locale.US, s.chartRange)} ${s.chartSensor.unit} (${s.style.scale.title}) · " +
                "${s.chartHistory.size} відліків",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun ReservoirPanel(s: DashboardUiState, vm: AnimatedDashboardViewModel, tint: Color, pulse: Float) {
    val r = s.reservoir
    val rising = r.balanceM3s > 50
    val falling = r.balanceM3s < -50
    val arrowAngle by animateFloatAsState(if (rising) 0f else if (falling) 180f else 90f, tween(500), label = "trend")
    val arrowColor by animateColorAsState(
        if (rising) StateColors.Warning else if (falling) StateColors.Info else StateColors.Neutral, tween(500), label = "trendColor"
    )
    Panel("Рівень Кременчуцького водосховища", tint) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RollingValue(r.levelM, "%.2f м", Modifier.weight(1f))
            ArrowGlyph(arrowAngle, arrowColor, Modifier.size(28.dp))
            StatusPill(r.status.title, StateColors.forLevel(r.status))
        }
        // Натискання на резервуар розгортає деталі — мінімальна інтерактивність з ДЗ.
        ReservoirTank(r.levelM, r.status, tint, pulse, Modifier.clickable { vm.toggleDetails() })
        Text(
            if (s.detailsOpen) "Натисніть на резервуар, щоб згорнути" else "Натисніть на резервуар для деталей",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        AnimatedVisibility(s.detailsOpen, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row {
                    LabeledValue("Приплив", "%.0f м³/с".format(Locale.US, r.inflowM3s), Modifier.weight(1f))
                    LabeledValue("Скид", "%.0f м³/с".format(Locale.US, r.outflowM3s), Modifier.weight(1f))
                    LabeledValue(
                        "Баланс", "%+.0f м³/с".format(Locale.US, r.balanceM3s), Modifier.weight(1f),
                        valueColor = if (r.balanceM3s > 0) StateColors.Warning else StateColors.Info
                    )
                }
                val eta = ReservoirModel.hoursTo(r.levelM, ReservoirModel.NPR, r.balanceM3s)
                Text(
                    when {
                        r.levelM >= ReservoirModel.NPR -> "Рівень вище НПР — потрібне збільшення скиду"
                        eta != null -> "До НПР за поточного балансу: ${"%.0f".format(Locale.US, eta)} год"
                        else -> "Рівень не наближається до НПР"
                    },
                    style = MaterialTheme.typography.bodySmall
                )
                Text("Історія рівня (крок ${AnimatedDashboardViewModel.STEP_HOURS} год)", style = MaterialTheme.typography.labelMedium)
                DrawOnLevelChart(s.levelHistory, Color(s.style.palette.primary))
            }
        }
        Text("Відкриття водозливу: ${s.spillwayPercent.toInt()} %", style = MaterialTheme.typography.labelMedium)
        Slider(s.spillwayPercent, vm::setSpillway, valueRange = 0f..100f, steps = 9)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Паводкова хвиля", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(s.flood, vm::setFlood)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsPanel(s: DashboardUiState, vm: AnimatedDashboardViewModel) {
    Panel("Налаштування відображення") {
        Text("Палітра", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GaugePalette.entries.forEach { p ->
                FilterChip(selected = s.style.palette == p, onClick = { vm.setPalette(p) }, label = { Text(p.title) })
            }
        }
        Text("Масштаб графіка", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChartScale.entries.forEach { c ->
                FilterChip(selected = s.style.scale == c, onClick = { vm.setScale(c) }, label = { Text(c.title) })
            }
        }
        Text("Товщина ліній: ${"%.1f".format(Locale.US, s.style.strokeDp)} dp", style = MaterialTheme.typography.labelMedium)
        Slider(s.style.strokeDp, vm::setStroke, valueRange = 1f..5f)
        Text(
            "Рівень тривоги = максимум(вібрація, рівень води). Зміна стану синхронно анімує рамку, банер, компас і резервуар.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (s.alarm == AlarmLevel.CRITICAL) Text("Аварійний стан: рамка пульсує", color = StateColors.Danger, style = MaterialTheme.typography.labelMedium)
    }
}
