package com.example.mse.model

data class CoreFreq(val curKHz: Long, val maxKHz: Long) {
    val percent: Double get() = if (maxKHz > 0) (curKHz * 100.0 / maxKHz).coerceIn(0.0, 100.0) else 0.0
}

data class MemorySample(
    val totalBytes: Long,
    val availBytes: Long,
    val lowMemory: Boolean,
    val heapUsedBytes: Long,
    val heapMaxBytes: Long
) {
    val usedPercent: Double get() = if (totalBytes > 0) (totalBytes - availBytes) * 100.0 / totalBytes else 0.0
    val heapPercent: Double get() = if (heapMaxBytes > 0) heapUsedBytes * 100.0 / heapMaxBytes else 0.0
}

data class BatterySample(
    val levelPercent: Int,
    val charging: Boolean,
    val source: String,
    val temperatureC: Double,
    val voltageMv: Int,
    val health: String,
    val currentMa: Int?
)

data class TrafficSample(val rxBytes: Long, val txBytes: Long, val network: String)

data class StorageSample(val totalBytes: Long, val freeBytes: Long, val appBytes: Long) {
    val usedPercent: Double get() = if (totalBytes > 0) (totalBytes - freeBytes) * 100.0 / totalBytes else 0.0
}

enum class ResourceLevel(val title: String) { OK("Норма"), WARN("Підвищене"), CRITICAL("Критичне") }

enum class ResourceKind(val title: String) { CPU("CPU застосунку"), MEMORY("Пам'ять"), BATTERY("Батарея"), NETWORK("Мережа"), STORAGE("Сховище") }

data class ResourceAlert(val kind: ResourceKind, val message: String, val level: ResourceLevel)

enum class ThemeMode(val title: String) { SYSTEM("Як у системі"), LIGHT("Світла"), DARK("Темна") }

data class ThemePrefs(val mode: ThemeMode = ThemeMode.SYSTEM, val dynamicColor: Boolean = true)
