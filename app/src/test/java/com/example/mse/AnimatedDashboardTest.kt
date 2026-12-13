package com.example.mse

import com.example.mse.data.source.MotionSource
import com.example.mse.logic.DashboardMath
import com.example.mse.logic.ReservoirModel
import com.example.mse.model.AlarmLevel
import com.example.mse.model.ChartScale
import com.example.mse.model.LevelStatus
import com.example.mse.model.Vec3
import com.example.mse.ui.screens.task21.AnimatedDashboardViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeMotionSource : MotionSource {
    override val hasAccel = true
    override val hasGyro = true
    override val hasCompass = true
    val accelFlow = MutableSharedFlow<Vec3>()
    val gyroFlow = MutableSharedFlow<Vec3>()
    val headingFlow = MutableSharedFlow<Float>()
    override fun accel() = accelFlow
    override fun gyro() = gyroFlow
    override fun headingDeg() = headingFlow
}

@OptIn(ExperimentalCoroutinesApi::class)
class AnimatedDashboardTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `компас іде коротшим шляхом через 0°, автомасштаб круглий, а модель водосховища рахує рівень і час до НПР`() {
        assertEquals(370f, DashboardMath.unwrapAngle(350f, 10f), 1e-4f)     // +20°, а не −340°
        assertEquals(-10f, DashboardMath.unwrapAngle(10f, 350f), 1e-4f)
        assertEquals(710f, DashboardMath.unwrapAngle(720f, 350f), 1e-4f)    // накопичений кут після двох обертів

        assertEquals(1f, DashboardMath.niceRange(0f), 0f)
        assertEquals(2f, DashboardMath.niceRange(1.3f), 1e-6f)
        assertEquals(20f, DashboardMath.niceRange(11.2f), 1e-5f)
        assertEquals(0.5f, DashboardMath.niceRange(0.31f), 1e-6f)

        // +2250 м³/с на 2250 км² за 1 год = +3,6 мм.
        assertEquals(80.0036, ReservoirModel.step(80.0, 4450.0, 2200.0, 1.0), 1e-9)
        assertEquals(LevelStatus.NORMAL, ReservoirModel.status(80.0))
        assertEquals(LevelStatus.WARNING, ReservoirModel.status(81.2))
        assertEquals(LevelStatus.CRITICAL, ReservoirModel.status(81.8))
        assertEquals(LevelStatus.LOW, ReservoirModel.status(75.9))
        assertEquals(250.0, ReservoirModel.hoursTo(80.1, 81.0, 2250.0)!!, 1e-6)
        assertNull(ReservoirModel.hoursTo(80.1, 81.0, -500.0))            // рівень падає — НПР не досягається
        assertEquals(listOf(2, 3, 4), DashboardMath.appendCapped(listOf(1, 2, 3), 4, 3))
    }

    @Test
    fun `дашборд реагує на кілька датчиків, тримає обмежену історію, а тривога синхронно береться з найгіршого джерела`() = runTest {
        val motion = FakeMotionSource()
        val ticks = MutableSharedFlow<Unit>()
        val vm = AnimatedDashboardViewModel(motion, ticks)

        repeat(AnimatedDashboardViewModel.HISTORY + 30) { motion.accelFlow.emit(Vec3(0f, 0f, 9.81f)) }
        assertEquals(AnimatedDashboardViewModel.HISTORY, vm.uiState.value.accelHistory.size)
        assertEquals(AlarmLevel.NORMAL, vm.uiState.value.alarm)

        motion.gyroFlow.emit(Vec3(0f, 0f, Math.PI.toFloat()))                // рад/с → °/с
        assertEquals(180f, vm.uiState.value.gyro.z, 1e-3f)

        motion.headingFlow.emit(350f)
        motion.headingFlow.emit(5f)
        assertEquals(365f, vm.uiState.value.headingUnwrapped, 1e-4f)
        assertEquals(5f, vm.uiState.value.headingDeg, 1e-4f)

        motion.accelFlow.emit(Vec3(0f, 0f, 15f))                             // удар: |a| − g ≈ 5,2
        assertEquals(AlarmLevel.CRITICAL, vm.uiState.value.alarm)
        motion.accelFlow.emit(Vec3(0f, 0f, 9.81f))
        assertEquals(AlarmLevel.NORMAL, vm.uiState.value.alarm)

        vm.togglePause()
        motion.accelFlow.emit(Vec3(0f, 0f, 30f))                             // на паузі нові відліки не змінюють графік
        assertEquals(9.81f, vm.uiState.value.accel.z, 1e-4f)
        vm.togglePause()

        // Паводок при закритому водозливі піднімає рівень вище НПР — тривога «Увага» приходить уже від водосховища.
        vm.setFlood(true)
        val start = vm.uiState.value.reservoir.levelM
        repeat(15) { ticks.emit(Unit) }
        val r = vm.uiState.value.reservoir
        assertTrue(r.levelM > start && r.levelM > ReservoirModel.NPR)
        assertEquals(AlarmLevel.WARNING, vm.uiState.value.alarm)
        assertEquals(16, vm.uiState.value.levelHistory.size)

        vm.setSpillway(100f)
        ticks.emit(Unit)
        assertTrue(vm.uiState.value.reservoir.balanceM3s < 0)

        vm.toggleAxis(0); vm.toggleAxis(1); vm.toggleAxis(2)                 // остання вісь лишається
        assertEquals(setOf(2), vm.uiState.value.style.axes)
        vm.setScale(ChartScale.MEDIUM)
        assertEquals(10f, vm.uiState.value.chartRange, 0f)
    }
}
