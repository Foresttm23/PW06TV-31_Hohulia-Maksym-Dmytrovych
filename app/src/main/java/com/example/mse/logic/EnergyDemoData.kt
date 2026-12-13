package com.example.mse.logic

import com.example.mse.model.Cascade
import com.example.mse.model.EnergyRecord
import com.example.mse.model.RecordStatus
import com.example.mse.model.StationKind
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

object EnergyDemoData {
    private fun round1(v: Double) = Math.round(v * 10) / 10.0

    // Номінальна добова генерація (МВт·год) і НПР верхнього б'єфа (м) — порядок величин реальних станцій каскаду.
    private val profile = mapOf(
        "Київська ГЕС" to (2600.0 to 103.0),
        "Канівська ГЕС" to (3100.0 to 91.5),
        "Кременчуцька ГЕС" to (4700.0 to 81.0),
        "Середньодніпровська ГЕС" to (3800.0 to 64.0),
        "Дніпровська ГЕС" to (9500.0 to 51.4),
        "Дністровська ГЕС" to (5400.0 to 121.0),
        "Київська ГАЕС" to (1300.0 to 176.0),
        "Дністровська ГАЕС" to (6800.0 to 229.0),
        "Ташлицька ГАЕС" to (2100.0 to 113.0)
    )

    fun generate(days: Int, nowMs: Long, seed: Int = 7): List<EnergyRecord> {
        val random = Random(seed)
        val today = Math.floorDiv(nowMs, RecordAnalytics.DAY_MS) * RecordAnalytics.DAY_MS
        return (days - 1 downTo 0).flatMap { d ->
            val day = today - d * RecordAnalytics.DAY_MS
            // Весняна повінь: сезонна хвиля + випадковий шум; ГАЕС працюють рівніше, бо працюють за графіком мережі.
            val season = 1.0 + 0.25 * sin(2 * PI * (days - d) / 45.0)
            Cascade.stations.map { (name, kind) ->
                val (mwh, npr) = profile.getValue(name)
                val roll = random.nextDouble()
                val status = when {
                    roll < 0.02 -> RecordStatus.ALARM
                    roll < 0.06 -> RecordStatus.REPAIR
                    roll < 0.15 -> RecordStatus.LIMITED
                    else -> RecordStatus.NORMAL
                }
                val factor = when (status) {
                    RecordStatus.REPAIR -> 0.35
                    RecordStatus.ALARM -> 0.5
                    RecordStatus.LIMITED -> 0.75
                    RecordStatus.NORMAL -> 1.0
                }
                val kindNoise = if (kind == StationKind.PSPP) 0.1 else 0.2
                EnergyRecord(
                    id = "${name.hashCode().toUInt().toString(16)}-${day / RecordAnalytics.DAY_MS}",
                    station = name, kind = kind,
                    timestampMs = day + 20 * 3_600_000L,
                    generationMwh = round1(mwh * factor * (if (kind == StationKind.HPP) season else 1.0) * (1 + random.nextDouble(-kindNoise, kindNoise))),
                    levelM = Math.round((npr - random.nextDouble(0.0, 0.6) + (season - 1.0)) * 100) / 100.0,
                    status = status
                )
            }
        }
    }
}
