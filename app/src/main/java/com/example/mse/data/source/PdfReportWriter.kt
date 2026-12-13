package com.example.mse.data.source

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.example.mse.logic.PdfLayout
import com.example.mse.logic.ReportBuilder
import com.example.mse.model.Block
import com.example.mse.model.ChartData
import com.example.mse.model.ReportPlan
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.yield
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.pow

interface ReportWriter {
    fun measure(text: String, size: Float): Float
    suspend fun write(plan: ReportPlan, target: File, generatedAtMs: Long, onPage: (Int, Int) -> Unit)
}

private const val PRIMARY = 0xFF0D47A1.toInt()
private const val ACCENT = 0xFF00897B.toInt()
private const val GRID = 0xFFBDBDBD.toInt()
private const val TEXT = 0xFF212121.toInt()
private const val MUTED = 0xFF757575.toInt()
private val SERIES = intArrayOf(0xFF1E88E5.toInt(), 0xFFF4511E.toInt(), 0xFF43A047.toInt(), 0xFF8E24AA.toInt(), 0xFFFDD835.toInt())

class AndroidPdfReportWriter : ReportWriter {
    private fun paint(size: Float, bold: Boolean = false, color: Int = TEXT) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    private val measurePaint = paint(11f)

    override fun measure(text: String, size: Float): Float {
        measurePaint.textSize = size
        return measurePaint.measureText(text)
    }

    // PdfDocument тримає в пам'яті лише поточну сторінку й пише її у потік при finishPage — тому навіть
    // сотні сторінок таблиці не потребують багато RAM. Між сторінками перевіряємо скасування.
    override suspend fun write(plan: ReportPlan, target: File, generatedAtMs: Long, onPage: (Int, Int) -> Unit) {
        val doc = PdfDocument()
        val total = plan.totalPages
        val stamp = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(generatedAtMs))
        try {
            var n = 0
            fun page(draw: (Canvas) -> Unit) {
                n++
                val p = doc.startPage(PdfDocument.PageInfo.Builder(PdfLayout.PAGE_W.toInt(), PdfLayout.PAGE_H.toInt(), n).create())
                draw(p.canvas)
                if (n > 1) footer(p.canvas, n, total, stamp)
                doc.finishPage(p)
                onPage(n, total)
            }
            page { titlePage(it, plan, stamp) }
            page { tocPage(it, plan) }
            for (blocks in plan.pages) {
                coroutineContext.ensureActive()
                page { c ->
                    header(c, plan)
                    var y = PdfLayout.CONTENT_TOP
                    blocks.forEach { b -> drawBlock(c, b, y); y += b.height }
                }
                yield()
            }
            target.parentFile?.mkdirs()
            val tmp = File(target.path + ".part")
            tmp.outputStream().use { doc.writeTo(it) }
            if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
        } finally {
            doc.close()
        }
    }

    private fun titlePage(c: Canvas, plan: ReportPlan, stamp: String) {
        val band = Paint().apply { color = PRIMARY }
        c.drawRect(0f, 0f, PdfLayout.PAGE_W, 230f, band)
        val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT; style = Paint.Style.FILL }
        c.drawPath(Path().apply {
            moveTo(0f, 230f)
            var x = 0f
            while (x <= PdfLayout.PAGE_W) { lineTo(x, 230f + 10f * kotlin.math.sin(x / 40.0).toFloat()); x += 5f }
            lineTo(PdfLayout.PAGE_W, 250f); lineTo(0f, 250f); close()
        }, wave)
        c.drawText("НТУУ «КПІ ім. Ігоря Сікорського» · Диспетчерська служба каскаду", PdfLayout.MARGIN, 60f, paint(10f, color = 0xFFBBDEFB.toInt()))
        var y = 120f
        PdfLayout.wrap(plan.request.title, PdfLayout.CONTENT_W) { measure(it, 24f) }.forEach { c.drawText(it, PdfLayout.MARGIN, y, paint(24f, true, 0xFFFFFFFF.toInt())); y += 30f }
        c.drawText("Гідроелектростанції з контролем рівня води", PdfLayout.MARGIN, y + 6f, paint(12f, color = 0xFFE3F2FD.toInt()))

        y = 310f
        val stations = plan.request.stations.takeIf { it.isNotEmpty() }?.joinToString() ?: "усі станції каскаду"
        listOf(
            "Період" to plan.periodLabel, "Станції" to stations, "Записів у вибірці" to "${plan.recordCount}",
            "Розділів" to "${plan.toc.size}", "Сторінок" to "${plan.totalPages}",
            "Сформував" to plan.request.author.ifBlank { "—" }, "Дата формування" to stamp
        ).forEach { (k, v) ->
            c.drawText(k, PdfLayout.MARGIN, y, paint(11f, color = MUTED))
            val lines = PdfLayout.wrap(v, PdfLayout.CONTENT_W - 150f) { measure(it, 12f) }
            lines.forEach { l -> c.drawText(l, PdfLayout.MARGIN + 150f, y, paint(12f, true)); y += 17f }
            y += 10f
        }
        c.drawLine(PdfLayout.MARGIN, PdfLayout.PAGE_H - 90f, PdfLayout.PAGE_W - PdfLayout.MARGIN, PdfLayout.PAGE_H - 90f, Paint().apply { color = GRID })
        c.drawText("Документ сформовано автоматично в мобільному застосунку MSE (Task 24).", PdfLayout.MARGIN, PdfLayout.PAGE_H - 70f, paint(9f, color = MUTED))
    }

    private fun tocPage(c: Canvas, plan: ReportPlan) {
        c.drawText("Зміст", PdfLayout.MARGIN, 90f, paint(20f, true, PRIMARY))
        var y = 130f
        val dots = Paint().apply { color = GRID; pathEffect = DashPathEffect(floatArrayOf(1.5f, 3f), 0f); strokeWidth = 1f }
        plan.toc.forEach { e ->
            val p = paint(12f)
            c.drawText(e.title, PdfLayout.MARGIN, y, p)
            val num = "${e.page}"
            val right = PdfLayout.PAGE_W - PdfLayout.MARGIN
            c.drawText(num, right - p.measureText(num), y, p)
            c.drawLine(PdfLayout.MARGIN + p.measureText(e.title) + 6f, y - 3f, right - p.measureText(num) - 6f, y - 3f, dots)
            y += 24f
        }
    }

    private fun header(c: Canvas, plan: ReportPlan) {
        val p = paint(9f, color = MUTED)
        c.drawText(plan.request.title, PdfLayout.MARGIN, 40f, p)
        c.drawText(plan.periodLabel, PdfLayout.PAGE_W - PdfLayout.MARGIN - p.measureText(plan.periodLabel), 40f, p)
        c.drawLine(PdfLayout.MARGIN, 48f, PdfLayout.PAGE_W - PdfLayout.MARGIN, 48f, Paint().apply { color = PRIMARY; strokeWidth = 1.2f })
    }

    private fun footer(c: Canvas, n: Int, total: Int, stamp: String) {
        val p = paint(9f, color = MUTED)
        val y = PdfLayout.PAGE_H - 30f
        c.drawLine(PdfLayout.MARGIN, y - 14f, PdfLayout.PAGE_W - PdfLayout.MARGIN, y - 14f, Paint().apply { color = GRID })
        c.drawText("Сформовано $stamp", PdfLayout.MARGIN, y, p)
        val t = "Сторінка $n з $total"
        c.drawText(t, PdfLayout.PAGE_W - PdfLayout.MARGIN - p.measureText(t), y, p)
    }

    private fun drawBlock(c: Canvas, b: Block, top: Float) {
        val x = PdfLayout.MARGIN
        val w = PdfLayout.CONTENT_W
        when (b) {
            is Block.Heading -> {
                c.drawText(b.text, x, top + 20f, paint(14f, true, PRIMARY))
                c.drawLine(x, top + 25f, x + w, top + 25f, Paint().apply { color = ACCENT; strokeWidth = 1f })
            }
            is Block.Line -> c.drawText(b.text, x, top + 11f, paint(11f, b.bold))
            is Block.KeyValue -> {
                c.drawText(b.key, x + 8f, top + 12f, paint(11f, color = MUTED))
                val v = paint(11f, true)
                c.drawText(b.value, x + w - v.measureText(b.value), top + 12f, v)
            }
            is Block.TableHeader -> {
                c.drawRect(x, top, x + w, top + b.height, Paint().apply { color = PRIMARY })
                var cx = x
                b.columns.forEachIndexed { i, t -> c.drawText(t, cx + 4f, top + 13.5f, paint(9f, true, 0xFFFFFFFF.toInt())); cx += w * b.widths[i] }
            }
            is Block.TableRow -> {
                if (b.shaded) c.drawRect(x, top, x + w, top + b.height, Paint().apply { color = 0xFFF1F5F9.toInt() })
                val widths = ReportBuilder.TABLE_WIDTHS
                var cx = x
                b.cells.forEachIndexed { i, t -> c.drawText(t, cx + 4f, top + 11.5f, paint(9f, color = if (b.alert) 0xFFC62828.toInt() else TEXT)); cx += w * widths[i] }
            }
            is Block.Chart -> chart(c, b, RectF(x, top + 4f, x + w, top + b.height - 8f))
            is Block.Gap -> Unit
        }
    }

    private fun niceMax(v: Double): Double {
        if (v <= 0) return 1.0
        val e = 10.0.pow(kotlin.math.floor(log10(v)))
        return ceil(v / e * 2) / 2 * e
    }

    private fun chart(c: Canvas, b: Block.Chart, r: RectF) {
        c.drawRoundRect(r, 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFAFAFA.toInt() })
        c.drawText(b.title, r.left + 10f, r.top + 18f, paint(11f, true))
        // Для ліній легенда займає окремий рядок під заголовком — графік опускаємо нижче.
        val plot = RectF(r.left + 48f, r.top + if (b.data is ChartData.Lines) 48f else 30f, r.right - 12f, r.bottom - 26f)
        val axis = paint(8f, color = MUTED)
        val gridPaint = Paint().apply { color = GRID; strokeWidth = 0.5f }
        when (val d = b.data) {
            is ChartData.Bars -> {
                val max = niceMax(d.values.maxOrNull() ?: 0.0)
                for (k in 0..4) {
                    val y = plot.bottom - plot.height() * k / 4
                    c.drawLine(plot.left, y, plot.right, y, gridPaint)
                    c.drawText("%.0f".format(Locale.US, max * k / 4), r.left + 4f, y + 3f, axis)
                }
                val slot = plot.width() / d.values.size.coerceAtLeast(1)
                val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SERIES[0] }
                d.values.forEachIndexed { i, v ->
                    val h = (v / max * plot.height()).toFloat()
                    c.drawRect(plot.left + i * slot + slot * 0.15f, plot.bottom - h, plot.left + (i + 1) * slot - slot * 0.15f, plot.bottom, bar)
                }
                labelsX(c, d.labels, plot, axis)
                c.drawText(d.unit, plot.left, plot.top - 4f, axis)
            }
            is ChartData.Lines -> {
                val all = d.series.flatMap { it.second }
                val m = niceMax(all.maxOfOrNull { kotlin.math.abs(it) } ?: 0.0)
                for (k in -2..2) {
                    val y = plot.centerY() - plot.height() / 2 * k / 2
                    c.drawLine(plot.left, y, plot.right, y, gridPaint)
                    c.drawText("%+.2f".format(Locale.US, m * k / 2), r.left + 4f, y + 3f, axis)
                }
                d.series.forEachIndexed { si, (name, values) ->
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SERIES[si % SERIES.size]; style = Paint.Style.STROKE; strokeWidth = 1.6f }
                    val path = Path()
                    val step = plot.width() / (values.size - 1).coerceAtLeast(1)
                    values.forEachIndexed { i, v ->
                        val y = (plot.centerY() - v / m * plot.height() / 2).toFloat()
                        if (i == 0) path.moveTo(plot.left, y) else path.lineTo(plot.left + i * step, y)
                    }
                    c.drawPath(path, p)
                    val lx = plot.left + si * (plot.width() / 4)
                    c.drawRect(lx, r.top + 28f, lx + 10f, r.top + 32f, Paint().apply { color = SERIES[si % SERIES.size] })
                    c.drawText(name.replace(" ГЕС", "").replace(" ГАЕС", " ГАЕС"), lx + 13f, r.top + 33f, axis)
                }
                labelsX(c, d.labels, plot, axis)
            }
            is ChartData.Pie -> {
                val total = d.slices.sumOf { it.second }.takeIf { it > 0 } ?: 1.0
                val size = plot.height()
                val oval = RectF(plot.left, plot.top, plot.left + size, plot.top + size)
                var start = -90f
                d.slices.forEachIndexed { i, (name, v) ->
                    val sweep = (v / total * 360).toFloat()
                    c.drawArc(oval, start, sweep, true, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SERIES[i % SERIES.size] })
                    start += sweep
                    val ly = plot.top + 20f + i * 22f
                    c.drawRect(plot.left + size + 30f, ly - 9f, plot.left + size + 42f, ly + 1f, Paint().apply { color = SERIES[i % SERIES.size] })
                    c.drawText("$name — ${v.toInt()} діб (%.1f %%)".format(Locale.US, v / total * 100), plot.left + size + 48f, ly, paint(10f))
                }
            }
        }
    }

    private fun labelsX(c: Canvas, labels: List<String>, plot: RectF, p: Paint) {
        if (labels.isEmpty()) return
        val every = ceil(labels.size / 8.0).toInt().coerceAtLeast(1)
        val slot = plot.width() / labels.size
        labels.forEachIndexed { i, l -> if (i % every == 0) c.drawText(l, plot.left + i * slot, plot.bottom + 12f, p) }
    }
}
