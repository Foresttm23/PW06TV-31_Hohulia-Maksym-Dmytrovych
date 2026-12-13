package com.example.mse.model

enum class ChartSensor(val title: String, val unit: String) {
    ACCEL("Акселерометр", "м/с²"),
    GYRO("Гіроскоп", "°/с")
}

// null — автомасштаб за видимими даними.
enum class ChartScale(val title: String, val range: Float?) {
    AUTO("Авто", null), SMALL("±2", 2f), MEDIUM("±10", 10f), LARGE("±50", 50f)
}

enum class AlarmLevel(val title: String) {
    NORMAL("Норма"), WARNING("Увага"), CRITICAL("Аварія")
}

data class ChartStyle(
    val palette: GaugePalette = GaugePalette.WATER,
    val scale: ChartScale = ChartScale.AUTO,
    val axes: Set<Int> = setOf(0, 1, 2),
    val strokeDp: Float = 2f
)

// Знімок водосховища для анімованої шкали (домашнє завдання): рівень і витрати змінюються у ViewModel щотику.
data class ReservoirFrame(
    val hour: Int,
    val levelM: Double,
    val inflowM3s: Double,
    val outflowM3s: Double,
    val status: LevelStatus
) {
    val balanceM3s get() = inflowM3s - outflowM3s
}
