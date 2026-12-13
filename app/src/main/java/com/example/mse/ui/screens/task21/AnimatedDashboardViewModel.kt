package com.example.mse.ui.screens.task21

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mse.data.source.MotionSource
import com.example.mse.logic.DashboardMath
import com.example.mse.logic.ReservoirModel
import com.example.mse.model.AlarmLevel
import com.example.mse.model.ChartScale
import com.example.mse.model.ChartSensor
import com.example.mse.model.ChartStyle
import com.example.mse.model.GaugePalette
import com.example.mse.model.ReservoirFrame
import com.example.mse.model.Vec3
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DashboardUiState(
    val hasAccel: Boolean = true,
    val hasGyro: Boolean = true,
    val hasCompass: Boolean = true,
    val accel: Vec3 = Vec3(),
    val gyro: Vec3 = Vec3(),
    val accelHistory: List<Vec3> = emptyList(),
    val gyroHistory: List<Vec3> = emptyList(),
    // Кут без обрізання до 360°: див. DashboardMath.unwrapAngle.
    val headingUnwrapped: Float = 0f,
    val hasHeading: Boolean = false,
    val chartSensor: ChartSensor = ChartSensor.ACCEL,
    val style: ChartStyle = ChartStyle(),
    val paused: Boolean = false,
    val reservoir: ReservoirFrame = ReservoirFrame(0, 80.4, 1500.0, ReservoirModel.outflow(0f), ReservoirModel.status(80.4)),
    val levelHistory: List<Double> = listOf(80.4),
    val spillwayPercent: Float = 0f,
    val flood: Boolean = false,
    val detailsOpen: Boolean = false,
    val error: String? = null
) {
    val headingDeg: Float get() = ((headingUnwrapped % 360f) + 360f) % 360f
    val vibration: Float get() = DashboardMath.vibration(accel)
    val vibrationAlarm: AlarmLevel get() = if (accelHistory.isEmpty()) AlarmLevel.NORMAL else DashboardMath.vibrationAlarm(vibration)

    // Один рівень тривоги для всього дашборда — його слухають усі анімовані елементи одночасно.
    val alarm: AlarmLevel get() = maxOf(vibrationAlarm, ReservoirModel.alarm(reservoir.status))

    val chartHistory: List<Vec3> get() = if (chartSensor == ChartSensor.ACCEL) accelHistory else gyroHistory

    val chartRange: Float
        get() = style.scale.range ?: DashboardMath.niceRange(DashboardMath.maxAbs(chartHistory, style.axes))
}

class AnimatedDashboardViewModel(
    private val motion: MotionSource,
    reservoirTicks: Flow<Unit> = ticker(500)
) : ViewModel() {
    private val _state = MutableStateFlow(
        DashboardUiState(hasAccel = motion.hasAccel, hasGyro = motion.hasGyro, hasCompass = motion.hasCompass)
    )
    val uiState: StateFlow<DashboardUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            motion.accel().catch { e -> _state.update { it.copy(error = e.message) } }.collect { v ->
                if (v.x.isFinite() && v.y.isFinite() && v.z.isFinite()) _state.update {
                    if (it.paused) it else it.copy(accel = v, accelHistory = DashboardMath.appendCapped(it.accelHistory, v, HISTORY))
                }
            }
        }
        viewModelScope.launch {
            // Гіроскоп віддає рад/с; на графіку зручніше °/с.
            motion.gyro().catch { e -> _state.update { it.copy(error = e.message) } }.collect { r ->
                val v = Vec3(Math.toDegrees(r.x.toDouble()).toFloat(), Math.toDegrees(r.y.toDouble()).toFloat(), Math.toDegrees(r.z.toDouble()).toFloat())
                if (v.x.isFinite() && v.y.isFinite() && v.z.isFinite()) _state.update {
                    if (it.paused) it else it.copy(gyro = v, gyroHistory = DashboardMath.appendCapped(it.gyroHistory, v, HISTORY))
                }
            }
        }
        viewModelScope.launch {
            motion.headingDeg().catch { e -> _state.update { it.copy(error = e.message) } }.collect { deg ->
                if (deg.isFinite()) _state.update {
                    val next = if (it.hasHeading) DashboardMath.unwrapAngle(it.headingUnwrapped, deg) else deg
                    it.copy(headingUnwrapped = next, hasHeading = true)
                }
            }
        }
        viewModelScope.launch { reservoirTicks.collect { tickReservoir() } }
    }

    private fun tickReservoir() = _state.update { s ->
        val r = s.reservoir
        val hour = r.hour + STEP_HOURS
        // Природний приплив повільно коливається; «паводок» додає хвилю до 14 000 м³/с.
        val inflow = (if (s.flood) 14000.0 else 1500.0) + 300.0 * kotlin.math.sin(hour / 24.0 * Math.PI)
        val outflow = ReservoirModel.outflow(s.spillwayPercent)
        val level = ReservoirModel.step(r.levelM, inflow, outflow, STEP_HOURS.toDouble()).coerceIn(ReservoirModel.RMO - 1, ReservoirModel.FPR + 0.5)
        s.copy(
            reservoir = ReservoirFrame(hour, level, inflow, outflow, ReservoirModel.status(level)),
            levelHistory = DashboardMath.appendCapped(s.levelHistory, level, LEVEL_HISTORY)
        )
    }

    fun setChartSensor(s: ChartSensor) = _state.update { it.copy(chartSensor = s) }

    fun setPalette(p: GaugePalette) = _state.update { it.copy(style = it.style.copy(palette = p)) }

    fun setScale(s: ChartScale) = _state.update { it.copy(style = it.style.copy(scale = s)) }

    fun setStroke(dp: Float) = _state.update { it.copy(style = it.style.copy(strokeDp = dp)) }

    // Остання вісь не вимикається: порожній графік виглядав би як зависання датчика.
    fun toggleAxis(axis: Int) = _state.update {
        val axes = if (axis in it.style.axes) it.style.axes - axis else it.style.axes + axis
        if (axes.isEmpty()) it else it.copy(style = it.style.copy(axes = axes))
    }

    fun togglePause() = _state.update { it.copy(paused = !it.paused) }

    fun setSpillway(percent: Float) = _state.update { it.copy(spillwayPercent = percent.coerceIn(0f, 100f)) }

    fun setFlood(on: Boolean) = _state.update { it.copy(flood = on) }

    fun toggleDetails() = _state.update { it.copy(detailsOpen = !it.detailsOpen) }

    companion object {
        const val HISTORY = 120
        const val LEVEL_HISTORY = 60
        const val STEP_HOURS = 3

        fun ticker(periodMs: Long): Flow<Unit> = flow {
            while (true) {
                delay(periodMs)
                emit(Unit)
            }
        }
    }
}
