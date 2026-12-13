package com.example.mse.model

enum class StationKind(val title: String) { HPP("ГЕС"), PSPP("ГАЕС") }

enum class RecordStatus(val title: String) {
    NORMAL("Норма"), LIMITED("Обмеження"), REPAIR("Ремонт"), ALARM("Аварія")
}

// Одна доба роботи станції: вироблена енергія та рівень верхнього б'єфа на кінець доби.
data class EnergyRecord(
    val id: String,
    val station: String,
    val kind: StationKind,
    val timestampMs: Long,
    val generationMwh: Double,
    val levelM: Double,
    val status: RecordStatus
)

enum class FileFormat(val title: String, val fileName: String, val mime: String) {
    CSV("CSV", "energy_records.csv", "text/csv"),
    JSON("JSON", "energy_records.json", "application/json")
}

data class LineError(val line: Int, val message: String)

// Результат розбору: валідні записи завантажуються навіть тоді, коли частина рядків зіпсована.
data class ParseReport(val records: List<EnergyRecord>, val errors: List<LineError>)

enum class PeriodPreset(val title: String, val days: Int?) {
    WEEK("7 діб", 7), MONTH("30 діб", 30), QUARTER("90 діб", 90), ALL("Усе", null), CUSTOM("Свій період", null)
}

enum class RecordSort(val title: String) { DATE("Дата"), POWER("Генерація"), STATION("Станція"), LEVEL("Рівень") }

data class RecordQuery(
    val period: PeriodPreset = PeriodPreset.MONTH,
    val customFromMs: Long? = null,
    val customToMs: Long? = null,
    val kinds: Set<StationKind> = emptySet(),
    val stations: Set<String> = emptySet(),
    val statuses: Set<RecordStatus> = emptySet(),
    val sort: RecordSort = RecordSort.DATE,
    val descending: Boolean = true
)

data class DailyTotal(val dayStartMs: Long, val mwh: Double)

data class StationShare(val station: String, val mwh: Double)

data class RecordSummary(
    val count: Int,
    val totalMwh: Double,
    val averageLevelM: Double,
    val alarms: Int,
    val daily: List<DailyTotal>,
    val shares: List<StationShare>
)

object Cascade {
    val stations: List<Pair<String, StationKind>> = listOf(
        "Київська ГЕС" to StationKind.HPP,
        "Канівська ГЕС" to StationKind.HPP,
        "Кременчуцька ГЕС" to StationKind.HPP,
        "Середньодніпровська ГЕС" to StationKind.HPP,
        "Дніпровська ГЕС" to StationKind.HPP,
        "Дністровська ГЕС" to StationKind.HPP,
        "Київська ГАЕС" to StationKind.PSPP,
        "Дністровська ГАЕС" to StationKind.PSPP,
        "Ташлицька ГАЕС" to StationKind.PSPP
    )

    fun kindOf(station: String): StationKind? = stations.firstOrNull { it.first == station }?.second
}
