package com.example.mse.data.source

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.pdf.PdfDocument
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Демо-файли для об'єкта: згенеровані на пристрої фото, PDF і DOCX проходять той самий шлях імпорту,
// що й файли з провідника (сигнатура, ліміт розміру, копіювання у внутрішнє сховище).
object DemoMediaFactory {
    fun create(context: Context, station: String): List<Pair<String, File>> {
        val dir = File(context.cacheDir, "demo_media").apply { mkdirs() }
        fun f(name: String) = File(dir, name)
        val out = mutableListOf<Pair<String, File>>()

        f("dam.jpg").also { photo(it, station, night = false, Bitmap.CompressFormat.JPEG); out += "Гребля — вид з нижнього б'єфа.jpg" to it }
        f("hall.png").also { photo(it, station, night = true, Bitmap.CompressFormat.PNG); out += "Машинний зал, огляд ГА-3.png" to it }
        f("passport.pdf").also { pdf(it, station); out += "Паспорт гідроагрегату ГА-3.pdf" to it }
        f("act.docx").also { docx(it, station); out += "Акт огляду водозливу.docx" to it }
        // Текстовий файл, що видає себе за PDF, — перевірка сигнатур має його відхилити.
        f("fake.pdf").also { it.writeText("Це не PDF, а звичайний текст"); out += "Рахунок (підозрілий).pdf" to it }
        return out
    }

    private fun photo(file: File, station: String, night: Boolean, format: Bitmap.CompressFormat) {
        val w = 1600
        val h = 1200
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, h * 0.55f, if (night) 0xFF1A237E.toInt() else 0xFF64B5F6.toInt(), if (night) 0xFF3949AB.toInt() else 0xFFE3F2FD.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h * 0.55f, p)
        p.shader = LinearGradient(0f, h * 0.55f, 0f, h.toFloat(), 0xFF1565C0.toInt(), 0xFF0D47A1.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, h * 0.55f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        p.color = 0xFF9E9E9E.toInt()
        c.drawPath(Path().apply { moveTo(0f, h * 0.38f); lineTo(w.toFloat(), h * 0.38f); lineTo(w.toFloat(), h * 0.62f); lineTo(0f, h * 0.62f); close() }, p)
        p.color = 0xFF616161.toInt()
        for (i in 0 until 12) c.drawRect(60f + i * 125f, h * 0.44f, 140f + i * 125f, h * 0.62f, p)
        p.color = 0xFFE3F2FD.toInt()
        for (i in 0 until 12) c.drawRect(70f + i * 125f, h * 0.62f, 130f + i * 125f, h * 0.66f + (i % 3) * 20f, p)
        p.color = if (night) 0xFFFFF59D.toInt() else 0xFFFFFFFF.toInt()
        p.textSize = 64f
        c.drawText(station, 60f, 110f, p)
        p.textSize = 40f
        c.drawText(if (night) "Машинний зал · ГА-3" else "Водозливна гребля · 12 прольотів", 60f, 170f, p)
        file.outputStream().use { bmp.compress(format, 90, it) }
        bmp.recycle()
    }

    private fun pdf(file: File, station: String) {
        val doc = PdfDocument()
        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 20f; isFakeBoldText = true }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f }
        listOf(
            listOf("Технічний паспорт гідроагрегату ГА-3", station, "", "Тип турбіни: поворотно-лопатева ПЛ-30", "Номінальна потужність: 117 МВт",
                "Розрахунковий напір: 17 м", "Витрата при Nном: 790 м³/с", "Рік введення: 1960, реконструкція 2019"),
            listOf("Журнал ремонтів", "", "2019 — заміна робочого колеса", "2022 — капітальний ремонт генератора", "2025 — модернізація АСК ТП")
        ).forEachIndexed { i, lines ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, i + 1).create())
            var y = 70f
            lines.forEachIndexed { n, l -> page.canvas.drawText(l, 50f, y, if (n == 0) title else body); y += if (n == 0) 34f else 20f }
            page.canvas.drawText("Сторінка ${i + 1} з 2", 480f, 810f, body)
            doc.finishPage(page)
        }
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
    }

    private fun docx(file: File, station: String) {
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val paragraphs = listOf(
            "АКТ огляду водозливної греблі", station,
            "Комісія у складі чергового інженера та майстра ГТС провела огляд затворів прольотів 1–12.",
            "Виявлено: незначна фільтрація в прольоті 7, корозія ущільнень затвора №4.",
            "Рішення: замінити ущільнення під час планового ремонту; посилити контроль п'єзометрів.",
            "Рівень верхнього б'єфа на момент огляду: 80,62 м (НПР 81,0 м)."
        )
        val document = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>${
            paragraphs.joinToString("") { "<w:p><w:r><w:t xml:space=\"preserve\">${esc(it)}</w:t></w:r></w:p>" }
        }</w:body></w:document>"""
        ZipOutputStream(file.outputStream()).use { z ->
            fun put(name: String, text: String) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>"""
            )
            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>"""
            )
            put("word/document.xml", document)
        }
    }
}
