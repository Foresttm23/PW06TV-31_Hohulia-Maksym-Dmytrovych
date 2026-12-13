package com.example.mse.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mse.model.DailyTotal
import com.example.mse.model.StationShare
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

val SeriesColors = listOf(
    Color(0xFF1E88E5), Color(0xFF43A047), Color(0xFFF4511E), Color(0xFF8E24AA), Color(0xFF00ACC1),
    Color(0xFFFDD835), Color(0xFF6D4C41), Color(0xFFD81B60), Color(0xFF546E7A)
)

private fun dayLabel(ms: Long) = SimpleDateFormat("dd.MM", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

// Добова генерація: стовпчики «виростають» при кожній зміні фільтра (ключ — набір даних), тап показує значення дня.
@Composable
fun DailyBarChart(days: List<DailyTotal>, color: Color, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    val tooltipBg = MaterialTheme.colorScheme.inverseSurface
    val tooltipFg = MaterialTheme.colorScheme.inverseOnSurface
    val grow = remember { Animatable(0f) }
    var selected by remember(days) { mutableStateOf<Int?>(null) }
    LaunchedEffect(days) {
        grow.snapTo(0f)
        grow.animateTo(1f, tween(700))
    }
    Canvas(
        modifier.fillMaxWidth().height(210.dp).pointerInput(days) {
            detectTapGestures { p ->
                if (days.isEmpty()) return@detectTapGestures
                val left = 44.dp.toPx()
                val i = ((p.x - left) / ((size.width - left) / days.size)).toInt()
                selected = if (i in days.indices && selected != i) i else null
            }
        }
    ) {
        val left = 44.dp.toPx()
        val bottom = size.height - 18.dp.toPx()
        if (days.isEmpty()) return@Canvas
        val max = niceMax(days.maxOf { it.mwh })
        listOf(0.0, 0.5, 1.0).forEach { f ->
            val y = (bottom - f * bottom * 0.92).toFloat()
            drawLine(grid, Offset(left, y), Offset(size.width, y), 1.dp.toPx())
            drawText(measurer.measure("%.0f".format(Locale.US, max * f / 1000) + "к", TextStyle(fontSize = 10.sp, color = label)), topLeft = Offset(0f, y - 7.dp.toPx()))
        }
        val slot = (size.width - left) / days.size
        val barW = (slot * 0.7f).coerceAtLeast(1f)
        days.forEachIndexed { i, d ->
            val h = (d.mwh / max * bottom * 0.92 * grow.value).toFloat()
            val x = left + i * slot + (slot - barW) / 2
            drawRoundRect(
                if (selected == null || selected == i) color else color.copy(alpha = 0.35f),
                Offset(x, bottom - h), Size(barW, h), CornerRadius(2.dp.toPx())
            )
        }
        val step = (days.size / 5).coerceAtLeast(1)
        for (i in days.indices step step) {
            val t = measurer.measure(dayLabel(days[i].dayStartMs), TextStyle(fontSize = 10.sp, color = label))
            drawText(t, topLeft = Offset((left + i * slot).coerceAtMost(size.width - t.size.width), bottom + 2.dp.toPx()))
        }
        selected?.let { i ->
            val t = measurer.measure("${dayLabel(days[i].dayStartMs)}: ${"%.0f".format(Locale.US, days[i].mwh)} МВт·год", TextStyle(fontSize = 12.sp, color = tooltipFg))
            val x = (left + i * slot - t.size.width / 2f).coerceIn(0f, size.width - t.size.width - 12.dp.toPx())
            drawRoundRect(tooltipBg, Offset(x, 0f), Size(t.size.width + 12.dp.toPx(), t.size.height + 8.dp.toPx()), CornerRadius(6.dp.toPx()))
            drawText(t, topLeft = Offset(x + 6.dp.toPx(), 4.dp.toPx()))
        }
    }
}

@Composable
fun ShareDonut(shares: List<StationShare>, modifier: Modifier = Modifier) {
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(shares) {
        sweep.snapTo(0f)
        sweep.animateTo(360f, tween(800))
    }
    val total = shares.sumOf { it.mwh }.takeIf { it > 0 } ?: 1.0
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Canvas(Modifier.size(130.dp)) {
            val stroke = 22.dp.toPx()
            var start = -90f
            shares.forEachIndexed { i, s ->
                val angle = (s.mwh / total * 360).toFloat()
                val visible = (sweep.value - (start + 90f)).coerceIn(0f, angle)
                drawArc(
                    SeriesColors[i % SeriesColors.size], start, visible, false,
                    Offset(stroke / 2, stroke / 2), Size(size.width - stroke, size.height - stroke), style = Stroke(stroke)
                )
                start += angle
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
            shares.take(9).forEachIndexed { i, s ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(10.dp).background(SeriesColors[i % SeriesColors.size], CircleShape))
                    Text(
                        "${s.station.replace(" ГЕС", "").replace(" ГАЕС", " ГАЕС")} — ${"%.1f".format(Locale.US, s.mwh / total * 100)} %",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}
