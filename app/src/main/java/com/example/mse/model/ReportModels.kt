package com.example.mse.model

enum class ReportSection(val title: String) {
    SUMMARY("Зведення показників"),
    GENERATION_CHART("Графік добової генерації"),
    LEVEL_CHART("Рівень верхнього б'єфа"),
    STATUS_CHART("Розподіл станів роботи"),
    TABLE("Таблиця добових показників"),
    EVENTS("Журнал подій"),
    CONCLUSIONS("Висновки та рекомендації")
}

data class ReportRequest(
    val title: String = "Звіт про роботу каскаду ГЕС",
    val author: String = "",
    val stations: Set<String> = emptySet(),
    val periodDays: Int = 30,
    val sections: Set<ReportSection> = ReportSection.entries.toSet(),
    val notes: String = ""
)

sealed interface ChartData {
    data class Bars(val labels: List<String>, val values: List<Double>, val unit: String) : ChartData
    data class Lines(val labels: List<String>, val series: List<Pair<String, List<Double>>>, val unit: String, val reference: Pair<String, Double>? = null) : ChartData
    data class Pie(val slices: List<Pair<String, Double>>) : ChartData
}

// Блок PDF-документа з відомою висотою (pt): саме висоти дозволяють розкласти документ на сторінки ДО малювання
// й заздалегідь знати загальну кількість сторінок для колонтитула «Сторінка X з Y» і змісту.
sealed interface Block {
    val height: Float

    data class Heading(val text: String) : Block { override val height = 30f }
    data class Line(val text: String, val bold: Boolean = false) : Block { override val height = 15f }
    data class KeyValue(val key: String, val value: String) : Block { override val height = 16f }
    data class TableHeader(val columns: List<String>, val widths: List<Float>) : Block { override val height = 20f }
    data class TableRow(val cells: List<String>, val shaded: Boolean, val alert: Boolean = false) : Block { override val height = 16f }
    data class Chart(val title: String, val data: ChartData) : Block { override val height = 230f }
    data class Gap(override val height: Float) : Block
}

data class TocEntry(val title: String, val page: Int)

data class ReportPlan(
    val request: ReportRequest,
    val periodLabel: String,
    val recordCount: Int,
    val toc: List<TocEntry>,
    // Сторінки з потоковим вмістом; титульна (1) і зміст (2) додаються рендерером окремо.
    val pages: List<List<Block>>
) {
    val totalPages: Int get() = pages.size + FRONT_PAGES

    companion object {
        const val FRONT_PAGES = 2
    }
}

data class GeneratedReport(val name: String, val path: String, val sizeBytes: Long, val createdMs: Long, val pages: Int)
