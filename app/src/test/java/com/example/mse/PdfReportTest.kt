package com.example.mse

import com.example.mse.data.source.ReportWriter
import com.example.mse.logic.EnergyDemoData
import com.example.mse.logic.IsoTime
import com.example.mse.logic.PdfLayout
import com.example.mse.logic.ReportBuilder
import com.example.mse.model.Block
import com.example.mse.model.ChartData
import com.example.mse.model.EnergyRecord
import com.example.mse.model.ReportPlan
import com.example.mse.model.ReportRequest
import com.example.mse.model.ReportSection
import com.example.mse.ui.screens.task24.PdfReportViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

// Ширина символу 0,55 кегля — достатньо близько до реального шрифту, щоб перевіряти перенос і розкладку.
private fun fakeMeasure(text: String, size: Float) = text.length * size * 0.55f

private class FakeWriter(private val gate: CompletableDeferred<Unit>? = null) : ReportWriter {
    val progress = mutableListOf<Pair<Int, Int>>()
    var plan: ReportPlan? = null
    override fun measure(text: String, size: Float) = fakeMeasure(text, size)
    override suspend fun write(plan: ReportPlan, target: File, generatedAtMs: Long, onPage: (Int, Int) -> Unit) {
        this.plan = plan
        target.parentFile?.mkdirs()
        File(target.path + ".part").writeText("partial")
        for (p in 1..plan.totalPages) {
            progress += p to plan.totalPages
            onPage(p, plan.totalPages)
            if (p == 2) gate?.await()                       // «зависаємо» на 2-й сторінці, щоб перевірити скасування
        }
        File(target.path + ".part").renameTo(target)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PdfReportTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = IsoTime.parse("2026-12-10T12:00:00Z")!!

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `перенос тексту не виходить за поле, а пагінація повторює шапку таблиці, не лишає заголовок сиротою й не ріже графік`() {
        val measure = { s: String -> s.length * 6f }
        val lines = PdfLayout.wrap("Рівень води наближається до НПР 81,0 м АКТ№2025-12-01-ВОДОЗЛИВ-ПРОЛІТ-07", 120f, measure)
        assertTrue(lines.all { measure(it) <= 120f })
        assertEquals("Рівень води", lines.first())
        assertEquals(listOf("рядок 1", "", "рядок 3"), PdfLayout.wrap("рядок 1\n\nрядок 3", 500f, measure))

        val header = Block.TableHeader(listOf("A", "B"), listOf(0.5f, 0.5f))
        val rows = List(30) { Block.TableRow(listOf("$it", "x"), it % 2 == 1) }
        val blocks = listOf(Block.Gap(10f), Block.Heading("1. Таблиця"), header) + rows +
            Block.Heading("2. Графік") + Block.Line("вступ") + Block.Chart("G", ChartData.Bars(listOf("a"), listOf(1.0), "МВт"))
        val pages = PdfLayout.paginate(blocks, pageHeight = 300f)

        assertFalse(pages.first().first() is Block.Gap)                               // відступ на початку сторінки прибрано
        pages.forEach { p -> assertTrue(p.sumOf { it.height.toDouble() } <= 300.0) }
        pages.drop(1).filter { p -> p.any { it is Block.TableRow } }.forEach { p -> assertTrue(p.first() is Block.TableHeader) }
        assertEquals(30, pages.sumOf { p -> p.count { it is Block.TableRow } })     // жоден рядок не загубився
        pages.forEach { p -> assertFalse(p.last() is Block.Heading) }                  // заголовок завжди з наступним блоком
        val chartPage = pages.first { p -> p.any { it is Block.Chart } }
        assertTrue(chartPage.first() is Block.Heading && chartPage[1] is Block.Line)          // розділ і його графік — разом
    }

    @Test
    fun `план звіту має зміст з реальними номерами сторінок, а генерація асинхронна, з прогресом, валідацією і скасуванням`() = runTest {
        val records: List<EnergyRecord> = EnergyDemoData.generate(90, now)
        val plan = ReportBuilder.build(ReportRequest(periodDays = 30), records, now, ::fakeMeasure)
        assertEquals(30 * 9, plan.recordCount)
        assertEquals(ReportSection.entries.size, plan.toc.size)
        assertEquals(3, plan.toc.first().page)                                          // після титулки й змісту
        assertEquals(plan.toc.map { it.page }.sorted(), plan.toc.map { it.page })
        plan.toc.forEach { e ->                                                         // зміст вказує на сторінку зі справжнім заголовком
            assertTrue(plan.pages[e.page - 3].any { it is Block.Heading && it.text == e.title })
        }
        val narrow = ReportBuilder.build(ReportRequest(periodDays = 7, stations = setOf("Київська ГАЕС"), sections = setOf(ReportSection.TABLE)), records, now, ::fakeMeasure)
        assertEquals(7, narrow.recordCount)
        assertEquals(listOf("1. ${ReportSection.TABLE.title}"), narrow.toc.map { it.title })
        assertTrue(ReportBuilder.build(ReportRequest(), emptyList(), now, ::fakeMeasure).pages.single().any { it is Block.Heading && it.text == "Немає даних" })

        val dir = tmp.newFolder("reports")
        val writer = FakeWriter()
        val worker = UnconfinedTestDispatcher(testScheduler)
        val vm = PdfReportViewModel({ records }, writer, dir, clock = { now }, worker = worker)
        vm.edit { it.copy(title = " ", author = "") }
        vm.generate()
        assertEquals("Вкажіть назву звіту", vm.uiState.value.titleError)
        assertEquals("Вкажіть, хто формує звіт", vm.uiState.value.authorError)
        vm.edit { it.copy(title = "Звіт: каскад/грудень", author = "Гогуля М.Д.", notes = "Перевірити п'єзометри") }
        vm.generate()
        val total = writer.plan!!.totalPages
        assertEquals((1..total).map { it to total }, writer.progress)
        assertTrue(writer.plan!!.pages.flatten().any { it is Block.Line && "п'єзометри" in it.text })   // примітки потрапили у звіт
        val name = vm.uiState.value.reports.single().name                              // недопустимі для імені символи прибрано
        assertTrue(name.startsWith("Звіт_каскадгрудень_2026-12-1") && name.endsWith(".pdf"))
        assertFalse(vm.uiState.value.generating)

        val gate = CompletableDeferred<Unit>()
        val slowVm = PdfReportViewModel({ records }, FakeWriter(gate), dir, clock = { now + 1000 }, worker = worker)
        slowVm.edit { it.copy(author = "Оператор") }
        slowVm.generate()
        assertTrue(slowVm.uiState.value.generating)
        assertEquals(2, slowVm.uiState.value.progress!!.first)
        slowVm.cancel()
        testScheduler.advanceUntilIdle()
        assertFalse(slowVm.uiState.value.generating)
        assertNull(slowVm.uiState.value.progress)
        assertEquals("Генерацію скасовано", slowVm.uiState.value.message)
        assertEquals(1, dir.listFiles()!!.size)                                         // ні .part, ні недописаного PDF
    }
}
