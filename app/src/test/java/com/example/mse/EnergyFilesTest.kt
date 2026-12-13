package com.example.mse

import com.example.mse.data.repository.EnergyFileRepository
import com.example.mse.data.source.FileStore
import com.example.mse.logic.CsvCodec
import com.example.mse.logic.IsoTime
import com.example.mse.logic.JsonCodec
import com.example.mse.logic.RecordAnalytics
import com.example.mse.model.EnergyRecord
import com.example.mse.model.FileFormat
import com.example.mse.model.PeriodPreset
import com.example.mse.model.RecordSort
import com.example.mse.model.RecordStatus
import com.example.mse.model.StationKind
import com.example.mse.ui.screens.task22.EnergyFilesViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FakeFileStore : FileStore {
    val files = mutableMapOf<String, String>()
    override fun exists(name: String) = name in files
    override fun read(name: String) = files[name] ?: throw java.io.FileNotFoundException(name)
    override fun write(name: String, text: String) { files[name] = text }
    override fun delete(name: String) { files.remove(name) }
}

@OptIn(ExperimentalCoroutinesApi::class)
class EnergyFilesTest {
    private val day = RecordAnalytics.DAY_MS
    private val now = IsoTime.parse("2026-12-10T12:00:00Z")!!

    private fun rec(id: String, station: String, daysAgo: Int, mwh: Double, status: RecordStatus = RecordStatus.NORMAL) =
        EnergyRecord(id, station, if ("ГАЕС" in station) StationKind.PSPP else StationKind.HPP, now - daysAgo * day, mwh, 81.0, status)

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `CSV і JSON зберігають складні значення без втрат, а пошкоджені рядки пропускаються з точним місцем помилки`() {
        val tricky = listOf(
            rec("a1", "Київська ГЕС, блок \"А\"\nпульт 2", 1, 2600.5),   // кома, лапки й перенос усередині поля
            rec("a2", "Ташлицька ГАЕС", 2, 2100.0, RecordStatus.ALARM),
            rec("a3", "Дніпровська ГЕС", 3, 2742.0874658444986)              // повна точність Double без округлення
        )
        assertEquals(tricky, CsvCodec.decode(CsvCodec.encode(tricky)).records)
        assertEquals(tricky, JsonCodec.decode(JsonCodec.encode(tricky)).records)

        val csv = CsvCodec.encode(tricky) +
            "b1,Канівська ГЕС,HPP,вчора,10,91,NORMAL\r\n" +              // рядок 6: поганий час
            "b2,Канівська ГЕС,HPP\r\n" +                                 // рядок 7: мало полів
            "b3,Канівська ГЕС,HPP,2026-12-01T00:00:00Z,-3,91,NORMAL\r\n" + // рядок 8: від'ємна генерація
            "b4,Канівська ГЕС,XXX,2026-12-01T00:00:00Z,3,91,NORMAL\r\n"    // рядок 9: невідомий тип
        val report = CsvCodec.decode(csv)
        assertEquals(3, report.records.size)
        assertEquals(listOf(6, 7, 8, 9), report.errors.map { it.line })   // запис a1 займає рядки 2–3
        assertTrue(report.errors[0].message.contains("час"))

        assertEquals(listOf("немає стовпців: level_m"), CsvCodec.decode("id,station,kind,time,generation_mwh,status\r\n").errors.map { it.message })
        val json = JsonCodec.encode(tricky)
        assertTrue(JsonCodec.decode(json.substring(0, json.length / 2)).errors.single().message.startsWith("JSON пошкоджено"))
        val missingField = json.replace("\"level_m\": 81.0,", "")
        assertEquals(listOf(1, 2, 3), JsonCodec.decode(missingField).errors.map { it.line })
        assertEquals(FileFormat.JSON, EnergyFileRepository(FakeFileStore()).detect("\uFEFF  {\"schema\":1}"))
    }

    @Test
    fun `форма валідує й зберігає у файл обраного формату, а період, фільтри, сортування й імпорт працюють на зчитаних даних`() = runTest {
        val store = FakeFileStore()
        val vm = EnergyFilesViewModel(EnergyFileRepository(store, UnconfinedTestDispatcher(testScheduler)), clock = { now }, io = UnconfinedTestDispatcher(testScheduler))
        assertTrue(vm.uiState.value.fileMissing)

        vm.openForm(true)
        vm.editForm { it.copy(generation = "-5", level = "abc") }
        assertFalse(vm.submitForm())
        assertEquals("Не може бути від'ємним", vm.uiState.value.form.generationError)
        assertEquals("Введіть число", vm.uiState.value.form.levelError)
        vm.editForm { it.copy(station = "Дністровська ГАЕС", generation = "6800,5", level = "229") }
        assertTrue(vm.submitForm())
        assertTrue(store.files.getValue("energy_records.csv").contains("Дністровська ГАЕС,PSPP"))
        assertEquals(StationKind.PSPP, vm.uiState.value.records.single().kind)

        // Перемикання на JSON читає інший файл; конвертація переносить записи.
        vm.setFormat(FileFormat.JSON)
        assertTrue(vm.uiState.value.fileMissing)
        vm.setFormat(FileFormat.CSV)
        vm.convertTo(FileFormat.JSON)
        assertEquals(FileFormat.JSON, vm.uiState.value.format)
        assertEquals(1, vm.uiState.value.records.size)

        vm.import {
            CsvCodec.encode(listOf(rec("k1", "Київська ГЕС", 3, 100.0), rec("k2", "Київська ГЕС", 40, 300.0), rec("k3", "Канівська ГЕС", 5, 200.0, RecordStatus.ALARM))) +
                "зламаний рядок\r\n"
        }
        assertEquals(4, vm.uiState.value.records.size)
        assertEquals(1, vm.uiState.value.parseErrors.size)

        vm.setPeriod(PeriodPreset.WEEK)                                   // k2 (40 діб тому) відсікається
        assertEquals(setOf("k1", "k3"), vm.uiState.value.visible.filter { it.id.startsWith("k") }.map { it.id }.toSet())
        vm.toggleKind(StationKind.HPP)
        vm.setSort(RecordSort.POWER)
        assertEquals(listOf(200.0, 100.0), vm.uiState.value.visible.map { it.generationMwh })
        assertEquals(1, vm.uiState.value.summary.alarms)
        vm.setSort(RecordSort.POWER)                                      // повторний вибір змінює напрям
        assertEquals(listOf(100.0, 200.0), vm.uiState.value.visible.map { it.generationMwh })
        vm.setCustomRange(now - 41 * day, now - 39 * day)
        assertEquals(listOf("k2"), vm.uiState.value.visible.map { it.id })

        // Пошкоджений CSV: валідний запис лишається, а кожен зламаний рядок потрапляє у звіт.
        vm.setFormat(FileFormat.CSV)
        vm.corruptFile()
        assertEquals(1, vm.uiState.value.records.size)
        assertEquals(4, vm.uiState.value.parseErrors.size)
        assertTrue(vm.uiState.value.parseErrors.last().contains("незакриті лапки"))
    }
}
