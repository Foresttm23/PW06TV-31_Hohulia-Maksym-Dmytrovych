package com.example.mse

import com.example.mse.data.source.FileMediaVault
import com.example.mse.logic.DocxText
import com.example.mse.logic.ImageSampling
import com.example.mse.logic.MediaNames
import com.example.mse.logic.MediaTypeDetector
import com.example.mse.model.MediaGroup
import com.example.mse.model.MediaKind
import com.example.mse.model.MediaSort
import com.example.mse.ui.screens.task23.MediaLibraryViewModel
import com.example.mse.ui.screens.task23.PendingFile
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
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(200)
private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(50)
private val PDF = "%PDF-1.7\n1 0 obj\n".toByteArray() + ByteArray(100)

private fun zip(vararg entries: String): ByteArray = ByteArrayOutputStream().also { bo ->
    ZipOutputStream(bo).use { z -> entries.forEach { z.putNextEntry(ZipEntry(it)); z.write("<x/>".toByteArray()); z.closeEntry() } }
}.toByteArray()

// Потік нулів заданої довжини без виділення пам'яті під увесь «файл».
private fun zeros(size: Long) = object : InputStream() {
    var left = size
    override fun read(): Int = if (left-- > 0) 0 else -1
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (left <= 0) return -1
        val n = minOf(len.toLong(), left).toInt()
        left -= n
        java.util.Arrays.fill(b, off, off + n, 0)
        return n
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MediaLibraryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `тип визначається за сигнатурою, мініатюри зменшуються степенем двійки, назви перевіряються, а текст DOCX витягується`() {
        assertEquals(MediaKind.PHOTO_JPEG, MediaTypeDetector.detect(JPEG))
        assertEquals(MediaKind.PHOTO_PNG, MediaTypeDetector.detect(PNG))
        assertEquals(MediaKind.PHOTO_WEBP, MediaTypeDetector.detect("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray()))
        assertEquals(MediaKind.PDF, MediaTypeDetector.detect(PDF))
        val docx = zip("[Content_Types].xml", "word/document.xml")
        assertEquals(MediaKind.DOCX, MediaTypeDetector.detect(docx) { MediaTypeDetector.zipHasDocument(docx.inputStream()) })
        val otherZip = zip("readme.txt")                                  // просто архів — не DOCX
        assertNull(MediaTypeDetector.detect(otherZip) { MediaTypeDetector.zipHasDocument(otherZip.inputStream()) })
        assertNull(MediaTypeDetector.detect("Це не PDF".toByteArray()))  // текст із розширенням .pdf
        assertNull(MediaTypeDetector.detect(ByteArray(0)))

        assertEquals(8, ImageSampling.inSampleSize(4000, 3000, 256, 256))
        assertEquals(1, ImageSampling.inSampleSize(200, 200, 256, 256))
        assertEquals(1, ImageSampling.inSampleSize(0, 0, 256, 256))

        assertEquals("Назва не може бути порожньою", MediaNames.validate("  ", MediaKind.PDF, emptyList(), null))
        assertTrue(MediaNames.validate("акт:2025", MediaKind.PDF, emptyList(), null)!!.startsWith("Недопустимі"))
        assertEquals("Не довше 60 символів", MediaNames.validate("а".repeat(61), MediaKind.PDF, emptyList(), null))
        assertNull(MediaNames.validate("Акт огляду", MediaKind.PDF, emptyList(), null))
        assertEquals("Огляд 13.12.2026 02:23", MediaNames.baseName("Огляд 13.12.2026 02:23"))   // крапки дати — не розширення
        assertEquals("Акт.v2", MediaNames.baseName("Акт.v2.docx"))

        val xml = "<w:body><w:p><w:r><w:t>Рівень </w:t></w:r><w:r><w:t xml:space=\"preserve\">81 &lt; ФПР &amp; НПР</w:t></w:r></w:p><w:p/>" +
            "<w:p w:rsidR=\"1\"><w:r><w:t>Другий абзац</w:t></w:r></w:p></w:body>"
        assertEquals(listOf("Рівень 81 < ФПР & НПР", "Другий абзац"), DocxText.paragraphs(xml))
    }

    @Test
    fun `пакетний імпорт відхиляє підробки, порожні й завеликі файли, а назви, сортування, перейменування й видалення зберігаються між запусками`() = runTest {
        val root = tmp.newFolder("media")
        val io = UnconfinedTestDispatcher(testScheduler)
        var now = 1_000L
        val vm = MediaLibraryViewModel(FileMediaVault(root, probeImage = { 1600 to 1200 }, clock = { now++ }, io = io))

        vm.importFiles(
            listOf(
                PendingFile("Гребля.jpg") { JPEG.inputStream() },
                PendingFile("Гребля.jpg") { JPEG.inputStream() },             // та сама назва → «Гребля (2).jpg»
                PendingFile("Схема") { PNG.inputStream() },                    // без розширення — тип із сигнатури
                PendingFile("Паспорт ГА-3.pdf") { PDF.inputStream() },
                PendingFile("Акт.docx") { zip("word/document.xml").inputStream() },
                PendingFile("Рахунок.pdf") { "Це не PDF".byteInputStream() },
                PendingFile("Порожній.jpg") { ByteArray(0).inputStream() },
                PendingFile("Відео.jpg") { zeros(MediaTypeDetector.MAX_BYTES + 1) }
            )
        )
        val s = vm.uiState.value
        assertEquals(5, s.items.size)
        assertEquals(3, s.rejected.size)
        assertEquals("Додано 5, відхилено 3", s.message)
        assertTrue(s.items.any { it.displayName == "Гребля (2).jpg" })
        assertTrue(s.items.any { it.displayName == "Схема.png" && it.width == 1600 })
        assertEquals(mapOf(MediaGroup.PHOTO to 3, MediaGroup.PDF to 1, MediaGroup.DOCX to 1), s.counts)

        vm.toggleGroup(MediaGroup.PHOTO)
        vm.setSort(MediaSort.NAME)
        assertEquals(listOf("Гребля (2).jpg", "Гребля.jpg", "Схема.png"), vm.uiState.value.visible.map { it.displayName })
        vm.toggleGroup(MediaGroup.PHOTO)

        val pdf = vm.uiState.value.items.first { it.kind == MediaKind.PDF }
        vm.startRename(pdf)
        vm.rename("Акт")                                                      // «Акт.pdf» ≠ «Акт.docx» — дозволено
        assertNull(vm.uiState.value.renameError)
        vm.startRename(vm.uiState.value.items.first { it.displayName == "Гребля (2).jpg" })
        vm.rename("гребля")                                                   // регістр не важливий
        assertEquals("Файл з такою назвою вже є", vm.uiState.value.renameError)
        vm.startRename(null)

        val photo = vm.uiState.value.items.first { it.displayName == "Гребля.jpg" }
        vm.delete(photo)
        assertFalse(java.io.File(java.io.File(root, photo.objectId), photo.fileName).exists())

        // Новий екземпляр (перезапуск застосунку) читає index.json: назви та видалення збережені.
        val restarted = MediaLibraryViewModel(FileMediaVault(root, io = io))
        assertEquals(4, restarted.uiState.value.items.size)
        assertTrue(restarted.uiState.value.items.any { it.displayName == "Акт.pdf" })
        restarted.selectObject(0)
        assertTrue(restarted.uiState.value.items.isEmpty())                   // файли прив'язані до свого об'єкта
    }
}
