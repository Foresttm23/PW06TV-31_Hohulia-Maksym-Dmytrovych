package com.example.mse

import com.example.mse.data.remote.LevelSource
import com.example.mse.data.remote.LevelSourceException
import com.example.mse.data.remote.LevelsDto
import com.example.mse.logic.Regime
import com.example.mse.logic.RegimeCalculator
import com.example.mse.logic.RegimeField
import com.example.mse.logic.RegimeInput
import com.example.mse.ui.screens.task25.RegimeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Сценарна SCADA: кожен виклик бере наступну пару «затримка → відповідь/помилка».
private class ScriptedLevels(vararg steps: Pair<Long, Any>) : LevelSource {
    private val queue = ArrayDeque(steps.toList())
    var calls = 0
    override suspend fun current(unit: String): LevelsDto {
        calls++
        val (wait, outcome) = queue.removeFirst()
        delay(wait)
        if (outcome is Exception) throw outcome
        return outcome as LevelsDto
    }
}

private fun dto(up: Double) = LevelsDto("GA-3", up, 63.4, 750.0, 0)

@OptIn(ExperimentalCoroutinesApi::class)
class RegimeCheckTest {
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `розрахунок режиму коректний на межах діапазонів, а валідація показує всі помилки одразу`() {
        // N = ρgQHη: 1000·9,81·790·17·0,9 / 10⁶ = 118,57 МВт → 101 % Nном.
        val nominal = RegimeCalculator.compute(RegimeInput(80.6, 63.6, 790.0, 0.9))
        assertEquals(17.0, nominal.headM, 1e-9)
        assertEquals(118.574, nominal.powerMw, 1e-3)
        assertEquals(Regime.OPTIMAL, nominal.regime)
        assertTrue(nominal.warnings.isEmpty())

        // Межі режимів: рівно 20 %, 70 % і понад 105 % Nном.
        fun flowFor(loadPct: Double) = loadPct / 100 * RegimeCalculator.RATED_MW * 1e6 / (1000 * 9.81 * 17.0 * 0.9)
        assertEquals(Regime.IDLE, RegimeCalculator.compute(RegimeInput(80.6, 63.6, flowFor(19.99), 0.9)).regime)
        assertEquals(Regime.PARTIAL, RegimeCalculator.compute(RegimeInput(80.6, 63.6, flowFor(20.0) + 1e-9, 0.9)).regime)
        assertEquals(Regime.OPTIMAL, RegimeCalculator.compute(RegimeInput(80.6, 63.6, flowFor(70.0) + 1e-9, 0.9)).regime)
        val over = RegimeCalculator.compute(RegimeInput(81.4, 63.6, 800.0, 0.97))
        assertEquals(Regime.OVERLOAD, over.regime)
        assertEquals(2, over.warnings.size)                                       // вище НПР + перевантаження
        assertTrue(RegimeCalculator.compute(RegimeInput(76.0, 66.0, 300.0, 0.9)).warnings.any { "Низький напір" in it })
        assertTrue(RegimeCalculator.compute(RegimeInput(80.0, 63.0, 0.0, 0.9)).warnings.isEmpty())   // зупинений агрегат — не кавітація

        val (ok, none) = RegimeCalculator.validate("80,6", " 63.6 ", "790", "0,9")   // кома й пробіли допускаються
        assertEquals(RegimeInput(80.6, 63.6, 790.0, 0.9), ok)
        assertTrue(none.isEmpty())

        val (bad, errors) = RegimeCalculator.validate("90", "abc", "801", "0.98")
        assertNull(bad)
        assertEquals(setOf(RegimeField.UPSTREAM, RegimeField.DOWNSTREAM, RegimeField.FLOW, RegimeField.EFFICIENCY), errors.keys)
        assertEquals("НБ має бути нижче ВБ", RegimeCalculator.validate("78", "78", "10", "0.9").second[RegimeField.DOWNSTREAM])
        assertEquals("Введіть число", RegimeCalculator.validate("NaN", "1", "1", "0.9").second[RegimeField.UPSTREAM])
        assertTrue(RegimeCalculator.validate("75.6", "0", "0", "0.5").second.isEmpty())  // нижні межі включно
        assertTrue(RegimeCalculator.validate("82.0", "81.9", "800", "0.97").second.isEmpty())
    }

    @Test
    fun `асинхронне завантаження з SCADA — стан завантаження, тайм-аут, помилка сервера й скасування застарілого запиту`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val scada = ScriptedLevels(
            5_000L to dto(80.1),                                   // 1: довше за тайм-аут 3 с
            200L to LevelSourceException("SCADA відповіла 503 — спробуйте ще раз"),
            2_000L to dto(79.0),                                   // 3: повільний, буде скасований
            100L to dto(81.2)                                      // 4: свіжий
        )
        val vm = RegimeViewModel(scada, timeoutMs = 3_000, clock = { 42L })

        vm.loadFromScada()
        runCurrent()
        assertTrue(vm.uiState.value.loading)
        advanceTimeBy(2_999)
        assertTrue(vm.uiState.value.loading)
        advanceTimeBy(2)
        assertFalse(vm.uiState.value.loading)
        assertEquals("SCADA не відповіла за 3 с", vm.uiState.value.loadError)
        assertEquals("80.6", vm.uiState.value.fields[RegimeField.UPSTREAM])       // поля не зіпсовані

        vm.loadFromScada()
        advanceUntilIdle()
        assertEquals("SCADA відповіла 503 — спробуйте ще раз", vm.uiState.value.loadError)

        vm.loadFromScada()
        advanceTimeBy(500)
        vm.loadFromScada()                                         // другий запит скасовує перший
        advanceUntilIdle()
        assertEquals(4, scada.calls)
        assertEquals("81.20", vm.uiState.value.fields[RegimeField.UPSTREAM])
        assertNull(vm.uiState.value.loadError)
        assertEquals(42L, vm.uiState.value.syncedAtMs)

        assertTrue(vm.calculate())                                 // 81,2 > НПР → попередження в результаті
        assertTrue(vm.uiState.value.result!!.warnings.any { "НПР" in it })
        vm.edit(RegimeField.FLOW, "-1")
        assertFalse(vm.calculate())
        assertEquals("Не може бути від'ємною", vm.uiState.value.errors[RegimeField.FLOW])
    }
}
