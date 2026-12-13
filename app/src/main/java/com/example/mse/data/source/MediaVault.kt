package com.example.mse.data.source

import com.example.mse.logic.MediaNames
import com.example.mse.logic.MediaTypeDetector
import com.example.mse.model.MediaItem
import com.example.mse.model.MediaRejectedException
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.UUID

interface MediaVault {
    suspend fun list(objectId: String): List<MediaItem>
    suspend fun import(objectId: String, originalName: String, open: () -> InputStream): MediaItem
    suspend fun rename(id: String, newBase: String): MediaItem
    suspend fun delete(id: String)
    fun fileOf(item: MediaItem): File
}

// Файли лежать у filesDir/media/<об'єкт>/<id>.<розш>, а метадані (назва, тип, дата) — в index.json.
// Фізичне ім'я файла не залежить від назви користувача, тому перейменування — це лише зміна індексу.
class FileMediaVault(
    private val root: File,
    private val probeImage: (File) -> Pair<Int, Int>? = { null },
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO
) : MediaVault {
    private val gson = Gson()
    private val indexFile get() = File(root, "index.json")
    private val lock = Mutex()
    private var cache: MutableList<MediaItem>? = null

    private fun index(): MutableList<MediaItem> = cache ?: run {
        val loaded: List<MediaItem> = if (indexFile.exists()) {
            runCatching { gson.fromJson<List<MediaItem>>(indexFile.readText(), object : TypeToken<List<MediaItem>>() {}.type) }.getOrNull().orEmpty()
        } else emptyList()
        // Записи, чиї файли зникли (очистили дані вручну), не показуємо — інакше галерея мала б «биті» картки.
        loaded.filter { fileOf(it).exists() }.toMutableList().also { cache = it }
    }

    private fun saveIndex() {
        root.mkdirs()
        val tmp = File(root, "index.json.tmp")
        tmp.writeText(gson.toJson(index()))
        if (!tmp.renameTo(indexFile)) { indexFile.delete(); tmp.renameTo(indexFile) }
    }

    override fun fileOf(item: MediaItem) = File(File(root, item.objectId), item.fileName)

    override suspend fun list(objectId: String) = withContext(io) { lock.withLock { index().filter { it.objectId == objectId } } }

    override suspend fun import(objectId: String, originalName: String, open: () -> InputStream): MediaItem = withContext(io) {
        val tmpDir = File(root, "incoming").apply { mkdirs() }
        val tmp = File(tmpDir, UUID.randomUUID().toString())
        try {
            // Копіюємо з лімітом розміру: InputStream від провайдера може бути нескінченним або дуже великим.
            var total = 0L
            open().use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MediaTypeDetector.MAX_BYTES) throw MediaRejectedException("«$originalName» більший за 25 МБ")
                        out.write(buf, 0, n)
                    }
                }
            }
            if (total == 0L) throw MediaRejectedException("«$originalName» порожній")
            val head = tmp.inputStream().use { s -> ByteArray(16).let { b -> b.copyOf(s.read(b).coerceAtLeast(0)) } }
            val kind = MediaTypeDetector.detect(head) { tmp.inputStream().use(MediaTypeDetector::zipHasDocument) }
                ?: throw MediaRejectedException("«$originalName»: формат не підтримується (лише JPEG, PNG, WebP, PDF, DOCX)")

            lock.withLock {
                val id = UUID.randomUUID().toString().take(12)
                val dir = File(root, objectId).apply { mkdirs() }
                val target = File(dir, "$id.${kind.extension}")
                if (!tmp.renameTo(target)) { tmp.copyTo(target, overwrite = true); tmp.delete() }
                val dims = if (kind.isPhoto) probeImage(target) else null
                val siblings = index().filter { it.objectId == objectId }
                val item = MediaItem(
                    id, objectId, MediaNames.unique(MediaNames.baseName(originalName), kind, siblings), target.name, kind,
                    total, clock(), dims?.first, dims?.second
                )
                index().add(item)
                saveIndex()
                item
            }
        } finally {
            tmp.delete()
        }
    }

    override suspend fun rename(id: String, newBase: String): MediaItem = withContext(io) {
        lock.withLock {
            val items = index()
            val i = items.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: throw MediaRejectedException("Файл не знайдено")
            val item = items[i]
            MediaNames.validate(newBase, item.kind, items.filter { it.objectId == item.objectId }, id)?.let { throw MediaRejectedException(it) }
            items[i] = item.copy(displayName = "${newBase.trim()}.${item.kind.extension}")
            saveIndex()
            items[i]
        }
    }

    override suspend fun delete(id: String) = withContext(io) {
        lock.withLock {
            val item = index().firstOrNull { it.id == id } ?: return@withLock
            fileOf(item).delete()
            index().remove(item)
            saveIndex()
        }
    }
}
