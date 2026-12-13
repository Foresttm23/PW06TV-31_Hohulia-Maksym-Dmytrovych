package com.example.mse.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.mse.model.CoreFreq

// Неперервна кольорова шкала: 0 % — зелений, 60 % — бурштиновий, 100 % — червоний.
fun scaleColor(fraction: Float): Color {
    val f = fraction.coerceIn(0f, 1f)
    return if (f < 0.6f) lerp(Color(0xFF43A047), Color(0xFFFFA000), f / 0.6f) else lerp(Color(0xFFFFA000), Color(0xFFE53935), (f - 0.6f) / 0.4f)
}

@Composable
fun ResourceRing(percent: Double, center: String, caption: String, modifier: Modifier = Modifier, size: Dp = 112.dp, invert: Boolean = false) {
    val frac = (percent / 100).toFloat().coerceIn(0f, 1f)
    val sweep by animateFloatAsState(frac * 300f, tween(600), label = "ringSweep")
    val color by animateColorAsState(scaleColor(if (invert) 1f - frac else frac), tween(600), label = "ringColor")
    val track = MaterialTheme.colorScheme.outlineVariant
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = 11.dp.toPx()
            val d = this.size.minDimension - stroke
            val tl = Offset(stroke / 2, stroke / 2)
            drawArc(track, 120f, 300f, false, tl, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Round))
            drawArc(color, 120f, sweep, false, tl, Size(d, d), style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(center, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// Історія з заливкою градієнтом; max = null — шкала за максимумом даних (для швидкості мережі).
@Composable
fun AreaHistory(values: List<Double>, capacity: Int, color: Color, modifier: Modifier = Modifier, max: Double? = 100.0, second: List<Double>? = null, secondColor: Color = Color.Unspecified) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.fillMaxWidth().height(70.dp)) {
        for (k in 1..3) {
            val y = size.height * k / 4
            drawLine(grid, Offset(0f, y), Offset(size.width, y), 0.5.dp.toPx())
        }
        val top = max ?: ((values + second.orEmpty()).maxOrNull()?.takeIf { it > 0 } ?: 1.0) * 1.15
        fun series(v: List<Double>, c: Color, fill: Boolean) {
            if (v.size < 2) return
            val step = size.width / (capacity - 1)
            val x0 = size.width - (v.size - 1) * step
            val line = Path()
            v.forEachIndexed { i, value ->
                val y = (size.height - (value / top).coerceIn(0.0, 1.0) * size.height).toFloat()
                if (i == 0) line.moveTo(x0, y) else line.lineTo(x0 + i * step, y)
            }
            if (fill) {
                val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(x0, size.height); close() }
                drawPath(area, Brush.verticalGradient(listOf(c.copy(alpha = 0.45f), c.copy(alpha = 0.03f))))
            }
            drawPath(line, c, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }
        series(values, color, true)
        second?.let { series(it, secondColor, false) }
    }
}

@Composable
fun BatteryGlyph(percent: Int, charging: Boolean, modifier: Modifier = Modifier) {
    val fill by animateFloatAsState(percent / 100f, tween(800), label = "batteryFill")
    val color by animateColorAsState(scaleColor(1f - percent / 100f), tween(800), label = "batteryColor")
    val pulse = rememberInfiniteTransition(label = "bolt")
    val boltAlpha by pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "boltAlpha")
    val outline = MaterialTheme.colorScheme.onSurface
    Canvas(modifier.size(width = 64.dp, height = 112.dp)) {
        val w = size.width
        val h = size.height
        val capH = 8.dp.toPx()
        drawRoundRect(outline, Offset(w * 0.32f, 0f), Size(w * 0.36f, capH), CornerRadius(2.dp.toPx()))
        val body = Size(w, h - capH)
        val pad = 4.dp.toPx()
        val inner = (body.height - 2 * pad) * fill
        drawRoundRect(color, Offset(pad, capH + pad + (body.height - 2 * pad - inner)), Size(w - 2 * pad, inner), CornerRadius(4.dp.toPx()))
        drawRoundRect(outline, Offset(0f, capH), body, CornerRadius(8.dp.toPx()), style = Stroke(2.5.dp.toPx()))
        if (charging) {
            val p = Path().apply {
                moveTo(w * 0.58f, capH + body.height * 0.18f)
                lineTo(w * 0.28f, capH + body.height * 0.55f)
                lineTo(w * 0.5f, capH + body.height * 0.55f)
                lineTo(w * 0.42f, capH + body.height * 0.85f)
                lineTo(w * 0.74f, capH + body.height * 0.45f)
                lineTo(w * 0.52f, capH + body.height * 0.45f)
                close()
            }
            drawPath(p, Color(0xFFFFEB3B).copy(alpha = boltAlpha))
        }
    }
}

@Composable
fun CoreBars(freqs: List<CoreFreq>, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.outlineVariant
    val animated = freqs.mapIndexed { i, f -> animateFloatAsState((f.percent / 100).toFloat(), tween(500), label = "core$i").value }
    Canvas(modifier.fillMaxWidth().height(48.dp).clipToBounds()) {
        if (animated.isEmpty()) return@Canvas
        val slot = size.width / animated.size
        animated.forEachIndexed { i, frac ->
            val x = i * slot + slot * 0.15f
            val bw = slot * 0.7f
            drawRoundRect(track, Offset(x, 0f), Size(bw, size.height), CornerRadius(3.dp.toPx()))
            val h = size.height * frac
            drawRoundRect(scaleColor(frac), Offset(x, size.height - h), Size(bw, h), CornerRadius(3.dp.toPx()))
        }
    }
}
