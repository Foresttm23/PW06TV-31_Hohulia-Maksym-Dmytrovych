package com.example.mse.data.repository

import com.example.mse.data.source.FileStore
import com.example.mse.logic.CsvCodec
import com.example.mse.logic.JsonCodec
import com.example.mse.model.EnergyRecord
import com.example.mse.model.FileFormat
import com.example.mse.model.LineError
import com.example.mse.model.ParseReport
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface LoadResult {
    data class Loaded(val report: ParseReport, val bytes: Int) : LoadResult
    data object Missing : LoadResult
    data class Failed(val message: String) : LoadResult
}

class EnergyFileRepository(private val store: FileStore, private val io: CoroutineDispatcher = Dispatchers.IO) {

    fun encode(format: FileFormat, records: List<EnergyRecord>): String =
        if (format == FileFormat.CSV) CsvCodec.encode(records) else JsonCodec.encode(records)

    fun decode(format: FileFormat, text: String): ParseReport =
        if (format == FileFormat.CSV) CsvCodec.decode(text) else JsonCodec.decode(text)

    // Формат імпортованого файла визначаємо за вмістом, а не за розширенням: провайдери (Drive, Downloads)
    // часто віддають ім'я без розширення.
    fun detect(text: String): FileFormat = if (text.trimStart('\uFEFF', ' ', '\n', '\r', '\t').startsWith("{")) FileFormat.JSON else FileFormat.CSV

    suspend fun load(format: FileFormat): LoadResult = withContext(io) {
        if (!store.exists(format.fileName)) return@withContext LoadResult.Missing
        try {
            val text = store.read(format.fileName)
            LoadResult.Loaded(decode(format, text), text.toByteArray().size)
        } catch (e: IOException) {
            LoadResult.Failed("Помилка читання ${format.fileName}: ${e.message}")
        } catch (e: OutOfMemoryError) {
            LoadResult.Failed("Файл завеликий для завантаження")
        }
    }

    suspend fun save(format: FileFormat, records: List<EnergyRecord>): Result<Int> = withContext(io) {
        runCatching {
            val text = encode(format, records)
            store.write(format.fileName, text)
            text.toByteArray().size
        }
    }

    // Лише для демонстрації обробки помилок: дописує зламані рядки / обрізає JSON.
    suspend fun corrupt(format: FileFormat) = withContext(io) {
        if (!store.exists(format.fileName)) return@withContext
        val text = store.read(format.fileName)
        store.write(
            format.fileName,
            if (format == FileFormat.CSV) text + "bad-1,Київська ГЕС,HPP,вчора,12,80,NORMAL\r\nbad-2,Канівська ГЕС,HPP\r\n" +
                "bad-3,Дніпровська ГЕС,HPP,2026-12-01T00:00:00Z,-5,51.4,NORMAL\r\n\"bad-4,Кременчуцька ГЕС\r\n"
            else text.substring(0, text.length * 2 / 3)
        )
    }

    suspend fun clear(format: FileFormat) = withContext(io) { store.delete(format.fileName) }

    companion object {
        fun describe(errors: List<LineError>, format: FileFormat): List<String> = errors.map {
            when {
                it.line == 0 -> it.message
                format == FileFormat.CSV -> "Рядок ${it.line}: ${it.message}"
                else -> "Запис №${it.line}: ${it.message}"
            }
        }
    }
}
