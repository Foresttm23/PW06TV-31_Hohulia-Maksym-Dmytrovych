package com.example.mse.logic

import com.example.mse.model.MediaGroup
import com.example.mse.model.MediaItem
import com.example.mse.model.MediaKind
import com.example.mse.model.MediaQuery
import com.example.mse.model.MediaSort
import com.example.mse.model.group
import java.util.zip.ZipInputStream

object MediaTypeDetector {
    // Тип визначаємо за сигнатурою вмісту («магічними байтами»), а не за розширенням чи MIME від провайдера:
    // перейменований .exe → .pdf не пройде, а фото без розширення з месенджера — пройде.
    // zipHasDocument викликається лише для ZIP: тоді потрібен весь архів, а не перші байти.
    fun detect(head: ByteArray, zipHasDocument: () -> Boolean = { false }): MediaKind? = when {
        head.startsWith(0xFF, 0xD8, 0xFF) -> MediaKind.PHOTO_JPEG
        head.startsWith(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> MediaKind.PHOTO_PNG
        head.size >= 12 && head.startsWith(0x52, 0x49, 0x46, 0x46) && String(head, 8, 4, Charsets.US_ASCII) == "WEBP" -> MediaKind.PHOTO_WEBP
        head.startsWith(0x25, 0x50, 0x44, 0x46, 0x2D) -> MediaKind.PDF
        // DOCX — це ZIP; відрізняємо від будь-якого іншого архіву за наявністю word/document.xml.
        head.startsWith(0x50, 0x4B, 0x03, 0x04) && zipHasDocument() -> MediaKind.DOCX
        else -> null
    }

    fun zipHasDocument(stream: java.io.InputStream): Boolean = runCatching {
        ZipInputStream(stream).use { zip -> generateSequence { zip.nextEntry }.any { it.name == "word/document.xml" } }
    }.getOrDefault(false)

    private fun ByteArray.startsWith(vararg sig: Int) = size >= sig.size && sig.indices.all { (this[it].toInt() and 0xFF) == sig[it] }

    const val MAX_BYTES = 25L * 1024 * 1024
}

object MediaNames {
    private val forbidden = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")

    // Розширенням вважаємо лише короткий суфікс з літер/цифр: у «Фото 13.12.2026 02:23» крапки — частина дати.
    fun baseName(name: String): String {
        val ext = name.substringAfterLast('.', "")
        return (if (ext.length in 1..5 && ext.all { it.isLetterOrDigit() }) name.substringBeforeLast('.') else name).trim()
    }

    // Повертає текст помилки або null; розширення додається автоматично з типу, тож користувач його не редагує.
    fun validate(newBase: String, kind: MediaKind, others: List<MediaItem>, selfId: String?): String? {
        val base = newBase.trim()
        return when {
            base.isEmpty() -> "Назва не може бути порожньою"
            base.length > 60 -> "Не довше 60 символів"
            forbidden.containsMatchIn(base) -> "Недопустимі символи: \\ / : * ? \" < > |"
            base.startsWith(".") -> "Назва не може починатися з крапки"
            others.any { it.id != selfId && it.displayName.equals("$base.${kind.extension}", ignoreCase = true) } -> "Файл з такою назвою вже є"
            else -> null
        }
    }

    // «Фото.jpg», «Фото (2).jpg», … — як у файлових менеджерах, щоб імпорт однакових назв не перезаписував файли.
    fun unique(base: String, kind: MediaKind, others: List<MediaItem>): String {
        val clean = base.replace(forbidden, "_").trim().ifEmpty { "Файл" }.take(60)
        var candidate = "$clean.${kind.extension}"
        var n = 2
        while (others.any { it.displayName.equals(candidate, ignoreCase = true) }) candidate = "$clean (${n++}).${kind.extension}"
        return candidate
    }
}

object ImageSampling {
    // Найбільша степінь двійки, за якої зображення все ще не менше за потрібний розмір:
    // фото 4000×3000 для мініатюри 256 px декодується з inSampleSize = 8 (у 64 рази менше пам'яті).
    fun inSampleSize(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Int {
        if (width <= 0 || height <= 0 || reqWidth <= 0 || reqHeight <= 0) return 1
        var sample = 1
        while (width / (sample * 2) >= reqWidth && height / (sample * 2) >= reqHeight) sample *= 2
        return sample
    }
}

object DocxText {
    // Текст DOCX живе в word/document.xml: абзаци — <w:p>, фрагменти тексту — <w:t>. Для попереднього
    // перегляду достатньо склеїти <w:t> всередині кожного абзацу.
    private val paragraph = Regex("<w:p[ >].*?</w:p>|<w:p/>", RegexOption.DOT_MATCHES_ALL)
    private val run = Regex("<w:t(?: [^>]*)?>(.*?)</w:t>", RegexOption.DOT_MATCHES_ALL)

    fun paragraphs(documentXml: String): List<String> = paragraph.findAll(documentXml)
        .map { p -> run.findAll(p.value).joinToString("") { unescape(it.groupValues[1]) } }
        .filter { it.isNotBlank() }
        .toList()

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}

object MediaQueries {
    fun apply(items: List<MediaItem>, q: MediaQuery): List<MediaItem> {
        val filtered = items.filter {
            (q.groups.isEmpty() || it.kind.group in q.groups) && (q.search.isBlank() || it.displayName.contains(q.search.trim(), ignoreCase = true))
        }
        val cmp: Comparator<MediaItem> = when (q.sort) {
            MediaSort.DATE -> compareBy { it.addedAtMs }
            MediaSort.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayName }
            MediaSort.TYPE -> compareBy<MediaItem> { it.kind.group.ordinal }.thenByDescending { it.addedAtMs }
            MediaSort.SIZE -> compareBy { it.sizeBytes }
        }
        return filtered.sortedWith(if (q.descending) cmp.reversed() else cmp)
    }

    fun counts(items: List<MediaItem>): Map<MediaGroup, Int> = MediaGroup.entries.associateWith { g -> items.count { it.kind.group == g } }
}
