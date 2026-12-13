package com.example.mse.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mse.logic.ReservoirModel
import com.example.mse.logic.get
import com.example.mse.model.AlarmLevel
import com.example.mse.model.ChartStyle
import com.example.mse.model.LevelStatus
import com.example.mse.model.Vec3
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

fun alarmColor(level: AlarmLevel): Color = when (level) {
    AlarmLevel.NORMAL -> StateColors.Ok
    AlarmLevel.WARNING -> StateColors.Warning
    AlarmLevel.CRITICAL -> StateColors.Danger
}

fun axisColors(style: ChartStyle) = listOf(Color(style.palette.primary), Color(style.palette.warn), Color(0xFF8E24AA))

// Усі елементи дашборда беруть колір тривоги з однієї Transition — тому банер, рамка компаса й резервуара
// змінюються синхронно, в одному кадрі й з однаковою тривалістю.
@Composable
fun Transition<AlarmLevel>.alarmTint(): Color =
    animateColor(transitionSpec = { tween(600) }, label = "alarmTint") { alarmColor(it) }.value

@Composable
fun Transition<AlarmLevel>.alarmPulse(): Float {
    // Пульсація лише в аварії; в інших станах — стабільна 1.0, щоб не відволікати.
    val infinite = rememberInfiniteTransition(label = "pulse")
    val pulse by infinite.animateFloat(1f, 0.35f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "pulseAlpha")
    val weight by animateFloat(transitionSpec = { tween(600) }, label = "pulseWeight") { if (it == AlarmLevel.CRITICAL) 1f else 0f }
    return 1f - (1f - pulse) * weight
}

@Composable
fun CompassDial(headingUnwrapped: Float, ringColor: Color, accent: Color, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val textColor = MaterialTheme.colorScheme.onSurface
    val grid = MaterialTheme.colorScheme.outline
    // Animatable, а не animate*AsState: нове значення приходить ~60 разів/с, і пружина має продовжувати рух
    // із поточною швидкістю, а не починатись заново.
    val angle = remember { Animatable(headingUnwrapped) }
    LaunchedEffect(headingUnwrapped) {
        angle.animateTo(headingUnwrapped, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow))
    }
    androidx.compose.foundation.layout.Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.fillMaxWidth(0.72f).aspectRatio(1f)) {
            val r = size.minDimension / 2
            drawCircle(ringColor, r - 4.dp.toPx(), style = Stroke(6.dp.toPx()))
            rotate(-angle.value) {
                repeat(72) { i ->
                    val a = 2 * PI * i / 72
                    val long = i % 9 == 0
                    val r1 = r - 12.dp.toPx()
                    val r2 = r1 - (if (long) 12.dp else 6.dp).toPx()
                    drawLine(
                        grid, Offset(center.x + (sin(a) * r1).toFloat(), center.y - (cos(a) * r1).toFloat()),
                        Offset(center.x + (sin(a) * r2).toFloat(), center.y - (cos(a) * r2).toFloat()),
                        strokeWidth = (if (long) 2.dp else 1.dp).toPx()
                    )
                }
                listOf("Пн" to 0.0, "Сх" to 90.0, "Пд" to 180.0, "Зх" to 270.0).forEach { (t, deg) ->
                    val a = Math.toRadians(deg)
                    val layout = measurer.measure(
                        t, TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (deg == 0.0) Color(0xFFC62828) else textColor)
                    )
                    val rr = r - 40.dp.toPx()
                    drawText(
                        layout, topLeft = Offset(
                            center.x + (sin(a) * rr).toFloat() - layout.size.width / 2f,
                            center.y - (cos(a) * rr).toFloat() - layout.size.height / 2f
                        )
                    )
                }
            }
            // Стрілка нерухома (напрям «уперед» телефона), обертається шкала — як у справжньому компасі.
            val tip = Offset(center.x, center.y - r + 56.dp.toPx())
            val path = Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(center.x - 10.dp.toPx(), center.y)
                lineTo(center.x + 10.dp.toPx(), center.y)
                close()
            }
            drawPath(path, accent)
            drawCircle(accent, 6.dp.toPx())
        }
        Text(
            "${"%.0f".format(Locale.US, ((angle.value % 360) + 360) % 360)}°",
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun LiveAxisChart(history: List<Vec3>, capacity: Int, range: Float, style: ChartStyle, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    // Межа шкали теж анімується: при автомасштабі лінії плавно «стискаються», а не стрибають.
    val animatedRange by animateFloatAsState(range, tween(500), label = "range")
    val colors = axisColors(style)
    Canvas(modifier.fillMaxWidth().height(200.dp)) {
        val mid = size.height / 2
        listOf(-1f, -0.5f, 0f, 0.5f, 1f).forEach { f ->
            val y = mid - f * mid * 0.9f
            drawLine(
                grid, Offset(0f, y), Offset(size.width, y), strokeWidth = if (f == 0f) 1.5.dp.toPx() else 1.dp.toPx(),
                pathEffect = if (f == 0f) null else PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
            )
            if (f != 0f) drawText(
                measurer.measure("%+.3g".format(Locale.US, f * animatedRange), TextStyle(fontSize = 10.sp, color = label)),
                topLeft = Offset(4.dp.toPx(), y - 14.dp.toPx())
            )
        }
        if (history.size < 2) return@Canvas
        val step = size.width / (capacity - 1)
        val x0 = size.width - (history.size - 1) * step
        style.axes.sorted().forEach { axis ->
            val path = Path()
            history.forEachIndexed { i, v ->
                val y = mid - (v[axis] / animatedRange).coerceIn(-1.1f, 1.1f) * mid * 0.9f
                if (i == 0) path.moveTo(x0, y) else path.lineTo(x0 + i * step, y)
            }
            drawPath(path, colors[axis], style = Stroke(style.strokeDp.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

// Домашнє завдання: шкала рівня водосховища — плавний перехід між старим і новим рівнем (spring),
// безперервні хвилі (infinite transition), колір води за станом і пороги НПР / ФПР / РМО.
@Composable
fun ReservoirTank(levelM: Double, status: LevelStatus, border: Color, borderAlpha: Float, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    val lo = ReservoirModel.RMO - 1.0
    val hi = ReservoirModel.FPR + 0.5
    val fill by animateFloatAsState(
        ((levelM - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f),
        spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessVeryLow), label = "fill"
    )
    val water by animateColorAsState(
        when (status) {
            LevelStatus.CRITICAL -> Color(0xFFD84315)
            LevelStatus.WARNING -> Color(0xFFF9A825)
            LevelStatus.LOW -> Color(0xFF8D6E63)
            LevelStatus.NORMAL -> Color(0xFF1E88E5)
        }, tween(800), label = "water"
    )
    val waves = rememberInfiniteTransition(label = "waves")
    val phase by waves.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "phase")

    Canvas(modifier.fillMaxWidth().height(220.dp)) {
        val left = 48.dp.toPx()
        val w = size.width - left - 8.dp.toPx()
        val h = size.height
        fun yOf(level: Double) = (h - (level - lo) / (hi - lo) * h).toFloat()

        val tank = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(left, 0f, left + w, h, 12.dp.toPx(), 12.dp.toPx())) }
        clipPath(tank) {
            val surface = h - fill * h
            val amp = 4.dp.toPx()
            val wave = Path().apply {
                moveTo(left, h)
                var x = 0f
                while (x <= w) {
                    lineTo(left + x, surface + amp * sin(phase + x / w * 4 * PI).toFloat())
                    x += 6f
                }
                lineTo(left + w, h)
                close()
            }
            drawPath(wave, water.copy(alpha = 0.85f))
        }
        drawPath(tank, border.copy(alpha = borderAlpha), style = Stroke(3.dp.toPx()))

        listOf("ФПР" to ReservoirModel.FPR, "НПР" to ReservoirModel.NPR, "РМО" to ReservoirModel.RMO).forEach { (t, lv) ->
            val y = yOf(lv)
            drawLine(label, Offset(left, y), Offset(left + w, y), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f)))
            val tl = measurer.measure("$t\n${"%.1f".format(Locale.US, lv)}", TextStyle(fontSize = 10.sp, color = label))
            drawText(tl, topLeft = Offset(0f, y - tl.size.height / 2f))
        }
    }
}

// Число, що «прокручується» вгору при зростанні й униз при спаді — перехід між старим і новим значенням.
@Composable
fun RollingValue(value: Double, format: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.headlineMedium) {
    AnimatedContent(
        targetState = value,
        transitionSpec = {
            val up = targetState > initialState
            (slideInVertically(tween(300)) { if (up) it else -it } + fadeIn(tween(300))) togetherWith
                (slideOutVertically(tween(300)) { if (up) -it else it } + fadeOut(tween(300)))
        },
        label = "rolling", modifier = modifier
    ) { v -> Text(format.format(Locale.US, v), style = style, fontWeight = FontWeight.Bold) }
}

// Історія рівня з ефектом «прорисовки»: лінія малюється зліва направо при кожному відкритті деталей.
@Composable
fun DrawOnLevelChart(values: List<Double>, color: Color, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(900)) }
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.fillMaxWidth().height(90.dp)) {
        if (values.size < 2) return@Canvas
        val lo = minOf(values.min(), ReservoirModel.NPR - 0.5)
        val hi = maxOf(values.max(), ReservoirModel.NPR + 0.2)
        fun y(v: Double) = (size.height - (v - lo) / (hi - lo) * size.height).toFloat()
        drawLine(grid, Offset(0f, y(ReservoirModel.NPR)), Offset(size.width, y(ReservoirModel.NPR)), 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
        val count = ((values.size - 1) * progress.value).toInt() + 1
        val step = size.width / (values.size - 1)
        val path = Path()
        for (i in 0 until count) if (i == 0) path.moveTo(0f, y(values[0])) else path.lineTo(i * step, y(values[i]))
        drawPath(path, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(color, 3.5.dp.toPx(), Offset((count - 1) * step, y(values[count - 1])))
    }
}

@Composable
fun ArrowGlyph(rotationDeg: Float, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        rotate(rotationDeg) {
            val p = Path().apply {
                moveTo(center.x, size.height * 0.1f)
                lineTo(size.width * 0.85f, size.height * 0.55f)
                lineTo(size.width * 0.6f, size.height * 0.55f)
                lineTo(size.width * 0.6f, size.height * 0.9f)
                lineTo(size.width * 0.4f, size.height * 0.9f)
                lineTo(size.width * 0.4f, size.height * 0.55f)
                lineTo(size.width * 0.15f, size.height * 0.55f)
                close()
            }
            drawPath(p, color)
        }
    }
}
