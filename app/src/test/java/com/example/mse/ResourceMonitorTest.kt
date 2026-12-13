package com.example.mse

import androidx.lifecycle.viewModelScope
import com.example.mse.data.source.ResourceProbes
import com.example.mse.data.source.ThemeStore
import com.example.mse.logic.ResourceMath
import com.example.mse.model.BatterySample
import com.example.mse.model.CoreFreq
import com.example.mse.model.MemorySample
import com.example.mse.model.ResourceKind
import com.example.mse.model.ResourceLevel
import com.example.mse.model.StorageSample
import com.example.mse.model.ThemeMode
import com.example.mse.model.ThemePrefs
import com.example.mse.model.TrafficSample
import com.example.mse.ui.screens.task26.ResourceMonitorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeProbes : ResourceProbes {
    override val cores = 2
    var ticks = 0L
    var rx = 0L
    var tx = 0L
    var storageCalls = 0
    var memory = MemorySample(4_000_000_000, 2_000_000_000, false, 10_000_000, 256_000_000)
    val batteryFlow = MutableSharedFlow<BatterySample>()
    override fun cpuTicks() = ticks
    override fun coreFreqs() = listOf(CoreFreq(1_000_000, 2_000_000), CoreFreq(2_000_000, 2_000_000))
    override fun threads() = 17
    override fun memory() = memory
    override fun traffic() = TrafficSample(rx, tx, "Wi-Fi")
    override fun storage(): StorageSample { storageCalls++; return StorageSample(64_000_000_000, 6_000_000_000, 5_000_000) }
    override fun battery() = batteryFlow
}

private class FakeThemeStore : ThemeStore {
    override val prefs = MutableStateFlow(ThemePrefs())
    override suspend fun setMode(mode: ThemeMode) { prefs.value = prefs.value.copy(mode = mode) }
    override suspend fun setDynamicColor(enabled: Boolean) { prefs.value = prefs.value.copy(dynamicColor = enabled) }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ResourceMonitorTest {
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `CPU рахується з тіків процесу, лічильники мережі переживають скидання, а пороги й тривоги не реагують на одиночні піки`() {
        // Назва процесу з пробілом і дужкою не ламає розбір: utime = 1500, stime = 500.
        val line = "4242 (com.example.mse (ui) x) S 1 0 0 0 -1 4194560 100 0 0 0 1500 500 0 0 20 0 30 0"
        assertEquals(2000L, ResourceMath.parseProcStatTicks(line))
        assertNull(ResourceMath.parseProcStatTicks("garbage"))
        assertNull(ResourceMath.parseProcStatTicks("1 (x) S 1 2"))

        assertEquals(25.0, ResourceMath.cpuPercent(0, 50, 1000, cores = 2), 1e-9)   // 0,5 с CPU за 1 с на 2 ядрах
        assertEquals(100.0, ResourceMath.cpuPercent(0, 1000, 1000, cores = 2), 1e-9) // обрізання до 100 %
        assertEquals(0.0, ResourceMath.cpuPercent(100, 50, 1000, cores = 2), 1e-9)   // лічильник «назад» — новий процес
        assertEquals(0.0, ResourceMath.cpuPercent(0, 50, 0, cores = 2), 1e-9)

        assertEquals(2048.0, ResourceMath.ratePerSecond(1000, 3048, 1000), 1e-9)
        assertEquals(0.0, ResourceMath.ratePerSecond(5000, 100, 1000), 1e-9)          // скидання TrafficStats

        assertEquals(ResourceLevel.WARN, ResourceMath.level(50.0, 50.0, 80.0))
        assertEquals(ResourceLevel.CRITICAL, ResourceMath.level(80.0, 50.0, 80.0))
        assertEquals(ResourceLevel.CRITICAL, ResourceMath.batteryLevel(10, charging = false))
        assertEquals(ResourceLevel.OK, ResourceMath.batteryLevel(5, charging = true))
        assertTrue(ResourceMath.sustained(listOf(10.0, 85.0, 90.0, 81.0), 80.0, 3))
        assertTrue(!ResourceMath.sustained(listOf(85.0, 10.0, 90.0), 80.0, 3))
        assertEquals("1.5 МБ/с", ResourceMath.speed(1.5 * 1024 * 1024))
    }

    @Test
    fun `монітор вимірює з інтервалом у фоні, ставиться на паузу, піднімає тривоги, рідко сканує сховище й зберігає тему`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val probes = FakeProbes()
        val theme = FakeThemeStore()
        val vm = ResourceMonitorViewModel(probes, theme, clock = { testScheduler.currentTime }, cpuDispatcher = dispatcher, ioDispatcher = dispatcher)

        runCurrent()                                                        // перший вимір — база для різниць
        assertEquals(1, vm.uiState.value.samples)
        probes.ticks += 50; probes.rx += 4096; probes.tx += 1024
        advanceTimeBy(1001)
        with(vm.uiState.value) {
            assertEquals(2, samples)
            assertEquals(25.0, cpuPercent, 1e-9)
            assertEquals(4096.0, rxPerSec, 1e-9)
            assertEquals(17, threads)
            assertEquals(50.0, memory!!.usedPercent, 1e-9)
        }

        repeat(6) { probes.ticks += 200; advanceTimeBy(1000) }              // 100 %; після згладжування EMA — три виміри поспіль > 80 %
        assertTrue(vm.uiState.value.alerts.any { it.kind == ResourceKind.CPU })
        assertEquals(ResourceLevel.CRITICAL, vm.uiState.value.cpuLevel)

        vm.togglePause()
        val frozen = vm.uiState.value.samples
        advanceTimeBy(5000)
        assertEquals(frozen, vm.uiState.value.samples)
        vm.togglePause()
        vm.setInterval(500)
        advanceTimeBy(5000)
        assertTrue(vm.uiState.value.samples - frozen >= 9)                  // ~10 вимірів по 0,5 с
        assertTrue(probes.storageCalls in 1..3)                             // сховище — лише кожен 10-й вимір

        probes.batteryFlow.emit(BatterySample(9, false, "Батарея", 31.0, 3700, "Добрий", null))
        runCurrent()
        assertEquals(ResourceLevel.CRITICAL, vm.uiState.value.batteryLevel)
        assertTrue(vm.uiState.value.alerts.any { it.kind == ResourceKind.BATTERY })

        vm.setThemeMode(ThemeMode.DARK)
        vm.setDynamicColor(false)
        runCurrent()
        assertEquals(ThemePrefs(ThemeMode.DARK, false), theme.prefs.value)
        assertEquals(ThemeMode.DARK, vm.uiState.value.theme.mode)

        vm.viewModelScope.cancel()                                           // нескінченний цикл вимірів не має пережити тест
    }
}
