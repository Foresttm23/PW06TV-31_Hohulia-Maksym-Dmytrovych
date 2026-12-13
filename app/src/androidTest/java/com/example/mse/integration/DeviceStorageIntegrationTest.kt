package com.example.mse.integration

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mse.data.repository.EnergyFileRepository
import com.example.mse.data.repository.LoadResult
import com.example.mse.data.source.AndroidPdfReportWriter
import com.example.mse.data.source.DemoMediaFactory
import com.example.mse.data.source.FileMediaVault
import com.example.mse.data.source.InternalFileStore
import com.example.mse.logic.DocxText
import com.example.mse.logic.EnergyDemoData
import com.example.mse.logic.ReportBuilder
import com.example.mse.model.FileFormat
import com.example.mse.model.MediaKind
import com.example.mse.model.MediaRejectedException
import com.example.mse.model.ReportRequest
import com.example.mse.ui.components.imageSize
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipFile

// Інтеграційні тести на справжньому Android: файлова система пристрою, PdfDocument/PdfRenderer, BitmapFactory.
// Unit-тести перевіряють ту саму логіку з fake-залежностями; тут — що вона працює разом із платформою.
@RunWith(AndroidJUnit4::class)
class DeviceStorageIntegrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "it_${System.nanoTime()}")

    @After fun cleanUp() { dir.deleteRecursively() }

    @Test
    fun csvAndJsonSurviveRealStorageRoundTrip() = runTest {
        val repo = EnergyFileRepository(InternalFileStore(dir))
        val records = EnergyDemoData.generate(10, System.currentTimeMillis())
        FileFormat.entries.forEach { f ->
            repo.save(f, records).getOrThrow()
            val loaded = repo.load(f) as LoadResult.Loaded
            assertEquals(records, loaded.report.records)
            assertTrue(loaded.report.errors.isEmpty())
        }
        assertTrue(File(dir, "energy_records.json.tmp").exists().not())   // атомарний запис не лишає тимчасових файлів
    }

    @Test
    fun pdfReportHasExactlyPlannedPages() = runTest {
        val writer = AndroidPdfReportWriter()
        val now = System.currentTimeMillis()
        val plan = ReportBuilder.build(ReportRequest(author = "Інтеграційний тест", periodDays = 30), EnergyDemoData.generate(40, now), now, writer::measure)
        val file = File(dir, "report.pdf")
        val pages = mutableListOf<Int>()
        writer.write(plan, file, now) { p, _ -> pages += p }
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { assertEquals(plan.totalPages, it.pageCount) }
        }
        assertEquals((1..plan.totalPages).toList(), pages)
        assertTrue(plan.totalPages > 5)
    }

    @Test
    fun mediaVaultImportsGeneratedFilesAndRejectsFakePdf() = runTest {
        val vault = FileMediaVault(File(dir, "media"), ::imageSize)
        val files = DemoMediaFactory.create(context, "Київська ГЕС")
        var rejected = 0
        files.forEach { (name, f) ->
            try { vault.import("obj0", name) { f.inputStream() } } catch (e: MediaRejectedException) { rejected++ }
        }
        val items = vault.list("obj0")
        assertEquals(1, rejected)
        assertEquals(setOf(MediaKind.PHOTO_JPEG, MediaKind.PHOTO_PNG, MediaKind.PDF, MediaKind.DOCX), items.map { it.kind }.toSet())
        val photo = items.first { it.kind == MediaKind.PHOTO_JPEG }
        assertEquals(1600 to 1200, photo.width to photo.height)
        val docx = items.first { it.kind == MediaKind.DOCX }
        val text = ZipFile(vault.fileOf(docx)).use { z -> DocxText.paragraphs(z.getInputStream(z.getEntry("word/document.xml")).bufferedReader().readText()) }
        assertEquals("АКТ огляду водозливної греблі", text.first())
        try {
            vault.rename(docx.id, "Гребля — вид з нижнього б'єфа")   // така назва вже є, але в іншого типу — дозволено
        } catch (e: MediaRejectedException) {
            fail(e.message)
        }
    }
}
