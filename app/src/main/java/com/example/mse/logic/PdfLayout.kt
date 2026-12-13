package com.example.mse.logic

import com.example.mse.model.Block
import com.example.mse.model.ChartData
import com.example.mse.model.EnergyRecord
import com.example.mse.model.RecordStatus
import com.example.mse.model.ReportPlan
import com.example.mse.model.ReportRequest
import com.example.mse.model.ReportSection
import com.example.mse.model.TocEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object PdfLayout {
    // Геометрія A4 у пунктах PDF (1/72 дюйма).
    const val PAGE_W = 595f
    const val PAGE_H = 842f
    const val MARGIN = 48f
    const val CONTENT_TOP = 72f
    const val CONTENT_BOTTOM = PAGE_H - 60f
    const val CONTENT_W = PAGE_W - 2 * MARGIN
    const val CONTENT_H = CONTENT_BOTTOM - CONTENT_TOP

    // Перенос за словами; слово, довше за рядок (номер акта, URL), ріжемо посимвольно, щоб не вилізти за поле.
    fun wrap(text: String, maxWidth: Float, measure: (String) -> Float): List<String> {
        val out = mutableListOf<String>()
        text.split('\n').forEach { para ->
            var line = ""
            para.split(' ').filter { it.isNotEmpty() }.forEach { word ->
                val candidate = if (line.isEmpty()) word else "$line $word"
                when {
                    measure(candidate) <= maxWidth -> line = candidate
                    measure(word) <= maxWidth -> { out += line; line = word }
                    else -> {
                        if (line.isNotEmpty()) out += line
                        var rest = word
                        while (measure(rest) > maxWidth) {
                            var n = rest.length
                            while (n > 1 && measure(rest.take(n)) > maxWidth) n--
                            out += rest.take(n)
                            rest = rest.drop(n)
                        }
                        line = rest
                    }
                }
            }
            out += line
        }
        return out
    }

    // Розкладка потоку блоків на сторінки:
    //  • заголовок не лишається останнім на сторінці (переноситься разом з вступом і першим графіком/таблицею);
    //  • якщо таблиця перейшла на нову сторінку — шапка таблиці повторюється;
    //  • блок, вищий за вільне місце (графік), не розрізається, а переходить на нову сторінку.
    fun paginate(blocks: List<Block>, pageHeight: Float = CONTENT_H): List<List<Block>> {
        val pages = mutableListOf<MutableList<Block>>(mutableListOf())
        var used = 0f
        var header: Block.TableHeader? = null
        fun newPage() { pages += mutableListOf<Block>(); used = 0f }
        blocks.forEachIndexed { i, b ->
            when (b) {
                is Block.TableHeader -> header = b
                is Block.TableRow -> Unit
                else -> header = null
            }
            // Заголовок тягне за собою вступні рядки й перший «важкий» блок (графік, шапку таблиці),
            // інакше розділ починався б внизу сторінки, а його графік — на наступній.
            val need = if (b is Block.Heading) {
                var h = b.height
                for (n in blocks.drop(i + 1)) {
                    h += n.height
                    if (n !is Block.Line) break
                }
                minOf(h, pageHeight)
            } else b.height
            if (used + need > pageHeight && pages.last().isNotEmpty()) {
                newPage()
                if (b is Block.TableRow) header?.let { pages.last() += it; used += it.height }
            }
            if (b is Block.Gap && pages.last().isEmpty()) return@forEachIndexed   // відступ на початку сторінки зайвий
            pages.last() += b
            used += b.height
        }
        return pages.filter { it.isNotEmpty() }
    }
}

object ReportBuilder {
    val TABLE_WIDTHS = listOf(0.13f, 0.34f, 0.2f, 0.14f, 0.19f)

    private fun utc(pattern: String) = SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

    fun build(request: ReportRequest, all: List<EnergyRecord>, nowMs: Long, measure: (String, Float) -> Float): ReportPlan {
        val from = nowMs - request.periodDays * RecordAnalytics.DAY_MS
        val records = all.filter { it.timestampMs in from..nowMs && (request.stations.isEmpty() || it.station in request.stations) }
            .sortedBy { it.timestampMs }
        val day = utc("dd.MM")
        val period = "${utc("dd.MM.yyyy").format(Date(from))} – ${utc("dd.MM.yyyy").format(Date(nowMs))}"
        val summary = RecordAnalytics.summary(records)
        val blocks = mutableListOf<Block>()
        val sectionStarts = mutableListOf<Pair<String, Int>>()   // назва → індекс блока заголовка
        fun para(text: String, bold: Boolean = false) =
            PdfLayout.wrap(text, PdfLayout.CONTENT_W) { measure(it, 11f) }.forEach { blocks += Block.Line(it, bold) }
        fun section(s: ReportSection, n: Int) { sectionStarts += "$n. ${s.title}" to blocks.size; blocks += Block.Heading("$n. ${s.title}") }

        val sections = ReportSection.entries.filter { it in request.sections }
        if (records.isEmpty()) {
            blocks += Block.Heading("Немає даних")
            para("За період $period для обраних станцій немає записів. Додайте дані в журналі генерації (Task 22) або оберіть інший період.")
        }
        sections.forEachIndexed { idx, s ->
            if (records.isEmpty()) return@forEachIndexed
            val n = idx + 1
            section(s, n)
            when (s) {
                ReportSection.SUMMARY -> {
                    para("Звіт сформовано за даними журналу генерації за період $period. Нижче наведено агреговані показники " +
                        "для ${summary.shares.size} станцій; рівні подано в метрах Балтійської системи висот.")
                    blocks += Block.Gap(6f)
                    blocks += Block.KeyValue("Кількість записів", "${summary.count}")
                    blocks += Block.KeyValue("Сумарна генерація", "%.1f ГВт·год".format(Locale.US, summary.totalMwh / 1000))
                    blocks += Block.KeyValue("Середня добова генерація", "%.0f МВт·год".format(Locale.US, summary.totalMwh / summary.daily.size.coerceAtLeast(1)))
                    blocks += Block.KeyValue("Аварійних діб", "${summary.alarms}")
                    summary.daily.maxByOrNull { it.mwh }?.let { blocks += Block.KeyValue("Пікова доба", "${day.format(Date(it.dayStartMs))} — %.0f МВт·год".format(Locale.US, it.mwh)) }
                    if (request.notes.isNotBlank()) {
                        blocks += Block.Gap(8f)
                        para("Примітки оператора:", bold = true)
                        para(request.notes.trim())
                    }
                }
                ReportSection.GENERATION_CHART -> {
                    para("Стовпчики показують сумарну генерацію обраних станцій за кожну добу періоду.")
                    blocks += Block.Chart("Добова генерація", ChartData.Bars(summary.daily.map { day.format(Date(it.dayStartMs)) }, summary.daily.map { it.mwh }, "МВт·год"))
                }
                ReportSection.LEVEL_CHART -> {
                    val byStation = records.groupBy { it.station }.toList().take(4)
                    val labels = records.map { Math.floorDiv(it.timestampMs, RecordAnalytics.DAY_MS) }.distinct().sorted()
                    para("Відхилення рівня верхнього б'єфа від середнього за період для ${byStation.size} станцій (до чотирьох на графік).")
                    blocks += Block.Chart(
                        "Рівень ВБ, відхилення від середнього", ChartData.Lines(
                            labels.map { day.format(Date(it * RecordAnalytics.DAY_MS)) },
                            byStation.map { (st, list) ->
                                val avg = list.sumOf { it.levelM } / list.size
                                val m = list.associateBy { Math.floorDiv(it.timestampMs, RecordAnalytics.DAY_MS) }
                                st to labels.map { d -> m[d]?.levelM?.minus(avg) ?: 0.0 }
                            }, "м", "середнє" to 0.0
                        )
                    )
                }
                ReportSection.STATUS_CHART -> {
                    val counts = RecordStatus.entries.map { st -> st.title to records.count { it.status == st }.toDouble() }.filter { it.second > 0 }
                    para("Частка діб за станом роботи обладнання.")
                    blocks += Block.Chart("Стани роботи", ChartData.Pie(counts))
                }
                ReportSection.TABLE -> {
                    blocks += Block.TableHeader(listOf("Дата", "Станція", "Генерація, МВт·год", "Рівень, м", "Стан"), TABLE_WIDTHS)
                    records.forEachIndexed { i, r ->
                        blocks += Block.TableRow(
                            listOf(day.format(Date(r.timestampMs)), r.station, "%.1f".format(Locale.US, r.generationMwh), "%.2f".format(Locale.US, r.levelM), r.status.title),
                            shaded = i % 2 == 1, alert = r.status == RecordStatus.ALARM
                        )
                    }
                }
                ReportSection.EVENTS -> {
                    val events = records.filter { it.status != RecordStatus.NORMAL }
                    if (events.isEmpty()) para("Відхилень від нормального режиму не зафіксовано.")
                    events.forEach { r ->
                        para("${day.format(Date(r.timestampMs))} · ${r.station} — ${r.status.title.lowercase()}, генерація %.0f МВт·год".format(Locale.US, r.generationMwh))
                    }
                }
                ReportSection.CONCLUSIONS -> conclusions(records, summary).forEach { para("• $it") }
            }
            blocks += Block.Gap(12f)
        }

        val pages = PdfLayout.paginate(blocks)
        // Номер сторінки розділу — сторінка, на яку потрапив його заголовок (з урахуванням титулки та змісту).
        val toc = sectionStarts.map { (title, blockIndex) ->
            val target = blocks[blockIndex]
            TocEntry(title, pages.indexOfFirst { p -> p.any { it === target } } + 1 + ReportPlan.FRONT_PAGES)
        }
        return ReportPlan(request, period, records.size, toc, pages)
    }

    fun conclusions(records: List<EnergyRecord>, summary: com.example.mse.model.RecordSummary): List<String> {
        val out = mutableListOf<String>()
        summary.shares.firstOrNull()?.let {
            out += "Найбільший внесок у генерацію — ${it.station} (%.1f %%).".format(Locale.US, it.mwh / summary.totalMwh * 100)
        }
        val alarmStations = records.filter { it.status == RecordStatus.ALARM }.groupingBy { it.station }.eachCount()
        if (alarmStations.isEmpty()) out += "Аварійних відключень за період не було."
        else alarmStations.maxBy { it.value }.let { out += "Найбільше аварійних діб — ${it.key} (${it.value}); рекомендовано позачерговий огляд обладнання." }
        val repair = records.count { it.status == RecordStatus.REPAIR }
        if (repair > 0) out += "Ремонтні роботи тривали $repair станціо-діб — врахувати при плануванні графіка навантаження."
        val days = summary.daily
        if (days.size >= 4) {
            val half = days.size / 2
            val first = days.take(half).sumOf { it.mwh } / half
            val second = days.drop(half).sumOf { it.mwh } / (days.size - half)
            val change = (second - first) / first * 100
            out += "Друга половина періоду: %+.1f %% до першої — %s.".format(Locale.US, change, if (change >= 0) "приплив зростає, доцільно збільшити завантаження ГА" else "приплив спадає, рекомендовано накопичення у водосховищах")
        }
        return out
    }
}
