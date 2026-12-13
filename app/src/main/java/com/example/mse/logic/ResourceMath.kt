package com.example.mse.logic

import com.example.mse.model.ResourceLevel
import java.util.Locale

object ResourceMath {
    // /proc/self/stat: "pid (comm) state ppid … utime stime …". Назва процесу (comm) може містити пробіли
    // й дужки, тому поля рахуємо після ОСТАННЬОЇ «)»: далі state — поле 3, utime — 14, stime — 15.
    fun parseProcStatTicks(line: String): Long? {
        val end = line.lastIndexOf(')')
        if (end < 0) return null
        val f = line.substring(end + 1).trim().split(Regex("\\s+"))
        if (f.size < 13) return null
        val utime = f[11].toLongOrNull() ?: return null
        val stime = f[12].toLongOrNull() ?: return null
        return utime + stime
    }

    // Частка CPU процесу від УСІХ ядер: 100 % — усі ядра завантажені повністю. clkTck на Android = 100 Гц.
    fun cpuPercent(prevTicks: Long, curTicks: Long, elapsedMs: Long, cores: Int, clkTck: Int = 100): Double {
        if (elapsedMs <= 0 || cores <= 0 || curTicks < prevTicks) return 0.0
        val cpuMs = (curTicks - prevTicks) * 1000.0 / clkTck
        return (cpuMs / (elapsedMs * cores) * 100).coerceIn(0.0, 100.0)
    }

    // Лічильники TrafficStats скидаються при перемиканні мережі — від'ємна різниця означає скидання, а не «мінус-трафік».
    fun ratePerSecond(prev: Long, cur: Long, elapsedMs: Long): Double =
        if (elapsedMs <= 0 || cur < prev || prev < 0) 0.0 else (cur - prev) * 1000.0 / elapsedMs

    fun level(value: Double, warnAt: Double, criticalAt: Double): ResourceLevel = when {
        value >= criticalAt -> ResourceLevel.CRITICAL
        value >= warnAt -> ResourceLevel.WARN
        else -> ResourceLevel.OK
    }

    // Для батареї шкала інвертована: мало заряду — погано.
    fun batteryLevel(percent: Int, charging: Boolean): ResourceLevel = when {
        charging -> ResourceLevel.OK
        percent <= 10 -> ResourceLevel.CRITICAL
        percent <= 20 -> ResourceLevel.WARN
        else -> ResourceLevel.OK
    }

    // Тривога спрацьовує, лише якщо поріг перевищено кілька вимірів поспіль — одиночний пік (GC, старт екрана) не рахується.
    fun sustained(history: List<Double>, threshold: Double, samples: Int): Boolean =
        history.size >= samples && history.takeLast(samples).all { it >= threshold }

    fun ema(prev: Double?, value: Double, alpha: Double = 0.4): Double = if (prev == null) value else prev + alpha * (value - prev)

    fun bytes(b: Double): String = when {
        b >= 1024.0 * 1024 * 1024 -> "%.2f ГБ".format(Locale.US, b / (1024.0 * 1024 * 1024))
        b >= 1024.0 * 1024 -> "%.1f МБ".format(Locale.US, b / (1024.0 * 1024))
        b >= 1024 -> "%.1f КБ".format(Locale.US, b / 1024)
        else -> "%.0f Б".format(Locale.US, b)
    }

    fun speed(bytesPerSec: Double): String = bytes(bytesPerSec) + "/с"
}
