package com.example.mse.logic

import com.example.mse.model.AlarmLevel
import com.example.mse.model.LevelStatus
import com.example.mse.model.Vec3
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

object DashboardMath {
    // Стрілка компаса має йти коротшим шляхом: 350° → 10° — це +20°, а не −340°.
    // Тому кут накопичується без обрізання до [0, 360), і анімація отримує неперервну ціль.
    fun unwrapAngle(prevUnwrapped: Float, newDeg: Float): Float {
        val prev = ((prevUnwrapped % 360f) + 360f) % 360f
        var delta = newDeg - prev
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return prevUnwrapped + delta
    }

    // Межа автомасштабу «кругла» (1, 2, 5 × 10ⁿ), щоб шкала не стрибала від кожного нового відліку.
    fun niceRange(maxAbs: Float): Float {
        if (maxAbs <= 0f || maxAbs.isNaN()) return 1f
        val exp = 10.0.pow(kotlin.math.floor(log10(maxAbs.toDouble())))
        val f = maxAbs / exp
        val nice = when {
            f <= 1.0 -> 1.0
            f <= 2.0 -> 2.0
            f <= 5.0 -> 5.0
            else -> 10.0
        }
        return (nice * exp).toFloat()
    }

    fun maxAbs(samples: List<Vec3>, axes: Set<Int>): Float =
        samples.maxOfOrNull { v -> axes.maxOfOrNull { abs(v[it]) } ?: 0f } ?: 0f

    fun vibration(a: Vec3): Float = abs(sqrt(a.x * a.x + a.y * a.y + a.z * a.z) - G)

    fun vibrationAlarm(v: Float): AlarmLevel = when {
        v >= VIB_CRITICAL -> AlarmLevel.CRITICAL
        v >= VIB_WARNING -> AlarmLevel.WARNING
        else -> AlarmLevel.NORMAL
    }

    fun <T> appendCapped(list: List<T>, item: T, capacity: Int): List<T> =
        if (list.size < capacity) list + item else list.drop(list.size - capacity + 1) + item

    const val G = 9.80665f
    const val VIB_WARNING = 1.5f
    const val VIB_CRITICAL = 4f
}

operator fun Vec3.get(axis: Int): Float = when (axis) {
    0 -> x
    1 -> y
    else -> z
}

// Кременчуцьке водосховище: НПР 81,0 м, ФПР 82,0 м, РМО 75,6 м, площа дзеркала ≈ 2250 км².
object ReservoirModel {
    const val NPR = 81.0
    const val FPR = 82.0
    const val RMO = 75.6
    const val AREA_KM2 = 2250.0
    const val MAX_SPILL_M3S = 12000.0
    const val TURBINE_M3S = 2200.0

    // Зміна рівня за dtHours: Δh = (Qпр − Qвідт)·3600·dt / S.
    fun step(levelM: Double, inflowM3s: Double, outflowM3s: Double, dtHours: Double): Double =
        levelM + (inflowM3s - outflowM3s) * 3600.0 * dtHours / (AREA_KM2 * 1e6)

    fun outflow(spillwayPercent: Float): Double = TURBINE_M3S + MAX_SPILL_M3S * spillwayPercent.coerceIn(0f, 100f) / 100.0

    fun status(levelM: Double): LevelStatus = when {
        levelM >= FPR - 0.3 -> LevelStatus.CRITICAL
        levelM > NPR -> LevelStatus.WARNING
        levelM <= RMO + 0.5 -> LevelStatus.LOW
        else -> LevelStatus.NORMAL
    }

    fun alarm(status: LevelStatus): AlarmLevel = when (status) {
        LevelStatus.CRITICAL -> AlarmLevel.CRITICAL
        LevelStatus.WARNING, LevelStatus.LOW -> AlarmLevel.WARNING
        LevelStatus.NORMAL -> AlarmLevel.NORMAL
    }

    // Скільки годин до досягнення target за поточного балансу; null — рівень рухається в інший бік або стоїть.
    fun hoursTo(levelM: Double, target: Double, balanceM3s: Double): Double? {
        val perHour = balanceM3s * 3600.0 / (AREA_KM2 * 1e6)
        if (perHour == 0.0 || (target - levelM) / perHour < 0) return null
        return Math.round((target - levelM) / perHour * 10) / 10.0
    }
}
