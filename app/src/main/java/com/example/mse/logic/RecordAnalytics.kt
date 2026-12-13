package com.example.mse.logic

import com.example.mse.model.DailyTotal
import com.example.mse.model.EnergyRecord
import com.example.mse.model.PeriodPreset
import com.example.mse.model.RecordQuery
import com.example.mse.model.RecordSort
import com.example.mse.model.RecordStatus
import com.example.mse.model.RecordSummary
import com.example.mse.model.StationShare

object RecordAnalytics {
    const val DAY_MS = 86_400_000L

    // Межі періоду рахуються від «зараз»; для свого періоду кінець включно до кінця обраної доби.
    fun bounds(q: RecordQuery, nowMs: Long): LongRange = when (q.period) {
        PeriodPreset.ALL -> Long.MIN_VALUE..Long.MAX_VALUE
        PeriodPreset.CUSTOM -> (q.customFromMs ?: Long.MIN_VALUE)..((q.customToMs?.plus(DAY_MS - 1)) ?: Long.MAX_VALUE)
        else -> (nowMs - q.period.days!! * DAY_MS)..nowMs
    }

    fun apply(records: List<EnergyRecord>, q: RecordQuery, nowMs: Long): List<EnergyRecord> {
        val range = bounds(q, nowMs)
        val filtered = records.filter {
            it.timestampMs in range &&
                (q.kinds.isEmpty() || it.kind in q.kinds) &&
                (q.stations.isEmpty() || it.station in q.stations) &&
                (q.statuses.isEmpty() || it.status in q.statuses)
        }
        val cmp: Comparator<EnergyRecord> = when (q.sort) {
            RecordSort.DATE -> compareBy { it.timestampMs }
            RecordSort.POWER -> compareBy { it.generationMwh }
            RecordSort.STATION -> compareBy<EnergyRecord> { it.station }.thenBy { it.timestampMs }
            RecordSort.LEVEL -> compareBy { it.levelM }
        }
        return filtered.sortedWith(if (q.descending) cmp.reversed() else cmp)
    }

    fun summary(records: List<EnergyRecord>): RecordSummary {
        val daily = records.groupBy { Math.floorDiv(it.timestampMs, DAY_MS) * DAY_MS }
            .map { (day, list) -> DailyTotal(day, list.sumOf { it.generationMwh }) }
            .sortedBy { it.dayStartMs }
        val shares = records.groupBy { it.station }
            .map { (st, list) -> StationShare(st, list.sumOf { it.generationMwh }) }
            .sortedByDescending { it.mwh }
        return RecordSummary(
            count = records.size,
            totalMwh = records.sumOf { it.generationMwh },
            averageLevelM = if (records.isEmpty()) 0.0 else records.sumOf { it.levelM } / records.size,
            alarms = records.count { it.status == RecordStatus.ALARM },
            daily = daily,
            shares = shares
        )
    }

    // Імпорт не дублює записи: при збігу id перемагає новіший файл.
    fun merge(existing: List<EnergyRecord>, incoming: List<EnergyRecord>): List<EnergyRecord> =
        (existing.associateBy { it.id } + incoming.associateBy { it.id }).values.sortedBy { it.timestampMs }
}
