package com.example.mse.logic

import com.example.mse.model.EnergyRecord
import com.example.mse.model.LineError
import com.example.mse.model.ParseReport
import com.example.mse.model.RecordStatus
import com.example.mse.model.StationKind
import com.google.gson.GsonBuilder
import com.google.gson.JsonParseException
import com.google.gson.annotations.SerializedName
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

object IsoTime {
    // Час у файлах — завжди UTC ISO-8601: файл, записаний на телефоні в Києві, однаково читається будь-де.
    // SimpleDateFormat не потокобезпечний, тому новий екземпляр на кожен виклик.
    private fun fmt() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC"); isLenient = false }

    fun format(ms: Long): String = fmt().format(ms)

    fun parse(text: String): Long? = runCatching { fmt().parse(text.trim())?.time }.getOrNull()
}

class RecordValidationException(message: String) : Exception(message)

object RecordValidator {
    fun validate(r: EnergyRecord): String? = when {
        r.id.isBlank() -> "порожній id"
        r.station.isBlank() -> "порожня назва станції"
        !r.generationMwh.isFinite() || r.generationMwh < 0 -> "генерація має бути ≥ 0"
        r.generationMwh > 200_000 -> "генерація понад 200 000 МВт·год за добу нереальна"
        !r.levelM.isFinite() || r.levelM !in 0.0..300.0 -> "рівень поза діапазоном 0…300 м"
        else -> null
    }
}

object CsvCodec {
    val HEADER = listOf("id", "station", "kind", "time", "generation_mwh", "level_m", "status")

    // RFC 4180: поле в лапках, якщо містить кому, лапки чи перенос; лапки всередині подвоюються.
    fun escape(field: String): String =
        if (field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + field.replace("\"", "\"\"") + "\"" else field

    // Без округлення й без експоненти (1.0E7): CSV має читатися назад рівно в ті самі значення.
    private fun plain(v: Double): String = java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()

    fun encode(records: List<EnergyRecord>): String = buildString {
        append(HEADER.joinToString(",")).append("\r\n")
        records.forEach { r ->
            append(
                listOf(
                    r.id, r.station, r.kind.name, IsoTime.format(r.timestampMs),
                    plain(r.generationMwh), plain(r.levelM), r.status.name
                ).joinToString(",") { escape(it) }
            ).append("\r\n")
        }
    }

    // Розбір посимвольно: поле в лапках може містити кому й навіть перенос рядка, тому split(",") не годиться.
    // Повертає записи з номером першого фізичного рядка запису (для повідомлень про помилки).
    fun splitRecords(text: String): List<Pair<Int, List<String>>> {
        val out = mutableListOf<Pair<Int, List<String>>>()
        val fields = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var line = 1
        var recordLine = 1
        var i = if (text.startsWith("\uFEFF")) 1 else 0
        fun endRecord() {
            fields += cur.toString(); cur.clear()
            if (!(fields.size == 1 && fields[0].isEmpty())) out += recordLine to fields.toList()
            fields.clear()
        }
        while (i < text.length) {
            val c = text[i]
            when {
                inQuotes && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { cur.append('"'); i++ }
                c == '"' && (inQuotes || cur.isEmpty()) -> inQuotes = !inQuotes
                !inQuotes && c == ',' -> { fields += cur.toString(); cur.clear() }
                !inQuotes && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    endRecord(); line++; recordLine = line
                }
                else -> { if (c == '\n') line++; cur.append(c) }
            }
            i++
        }
        // Незакриті лапки «з'їдають» усе до кінця файла — такий хвіст повідомляємо однією помилкою.
        if (inQuotes) out += recordLine to listOf("\u0000unterminated")
        else if (cur.isNotEmpty() || fields.isNotEmpty()) endRecord()
        return out
    }

    fun decode(text: String): ParseReport {
        val rows = splitRecords(text)
        if (rows.isEmpty()) return ParseReport(emptyList(), listOf(LineError(1, "файл порожній")))
        val (headerLine, header) = rows.first()
        val idx = HEADER.associateWith { name -> header.indexOfFirst { it.trim().equals(name, ignoreCase = true) } }
        val missing = idx.filterValues { it < 0 }.keys
        if (missing.isNotEmpty()) return ParseReport(emptyList(), listOf(LineError(headerLine, "немає стовпців: ${missing.joinToString()}")))

        val records = mutableListOf<EnergyRecord>()
        val errors = mutableListOf<LineError>()
        rows.drop(1).forEach { (line, f) ->
            if (f.singleOrNull() == "\u0000unterminated") { errors += LineError(line, "незакриті лапки"); return@forEach }
            if (f.size != header.size) { errors += LineError(line, "очікувалось ${header.size} полів, отримано ${f.size}"); return@forEach }
            fun get(n: String) = f[idx.getValue(n)].trim()
            try {
                val rec = EnergyRecord(
                    id = get("id"),
                    station = get("station"),
                    kind = enumOrThrow<StationKind>(get("kind"), "kind"),
                    timestampMs = IsoTime.parse(get("time")) ?: throw RecordValidationException("некоректний час «${get("time")}»"),
                    generationMwh = get("generation_mwh").toDoubleOrNull() ?: throw RecordValidationException("генерація не число"),
                    levelM = get("level_m").toDoubleOrNull() ?: throw RecordValidationException("рівень не число"),
                    status = enumOrThrow<RecordStatus>(get("status"), "status")
                )
                RecordValidator.validate(rec)?.let { throw RecordValidationException(it) }
                records += rec
            } catch (e: RecordValidationException) {
                errors += LineError(line, e.message ?: "некоректний рядок")
            }
        }
        return ParseReport(records, errors)
    }
}

private inline fun <reified T : Enum<T>> enumOrThrow(value: String, field: String): T =
    enumValues<T>().firstOrNull { it.name == value } ?: throw RecordValidationException("невідоме значення $field «$value»")

object JsonCodec {
    const val SCHEMA = "hpp-energy/1"

    // DTO з nullable-полями: Gson не перевіряє обов'язковість, тож відсутні поля ловимо вручну й повідомляємо індекс запису.
    private data class FileDto(
        val schema: String? = null,
        @SerializedName("exported_at") val exportedAt: String? = null,
        val count: Int? = null,
        val records: List<RecordDto?>? = null
    )

    private data class RecordDto(
        val id: String? = null,
        val station: String? = null,
        val kind: String? = null,
        val time: String? = null,
        @SerializedName("generation_mwh") val generationMwh: Double? = null,
        @SerializedName("level_m") val levelM: Double? = null,
        val status: String? = null
    )

    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeSpecialFloatingPointValues().create()

    fun encode(records: List<EnergyRecord>, nowMs: Long = System.currentTimeMillis()): String = gson.toJson(
        FileDto(
            SCHEMA, IsoTime.format(nowMs), records.size,
            records.map { RecordDto(it.id, it.station, it.kind.name, IsoTime.format(it.timestampMs), it.generationMwh, it.levelM, it.status.name) }
        )
    )

    fun decode(text: String): ParseReport {
        val dto = try {
            gson.fromJson(text, FileDto::class.java)
        } catch (e: JsonParseException) {
            return ParseReport(emptyList(), listOf(LineError(0, "JSON пошкоджено: ${e.cause?.message ?: e.message}")))
        } ?: return ParseReport(emptyList(), listOf(LineError(0, "файл порожній")))
        if (dto.schema != SCHEMA) return ParseReport(emptyList(), listOf(LineError(0, "невідома схема «${dto.schema}»")))
        val errors = mutableListOf<LineError>()
        val records = dto.records.orEmpty().mapIndexedNotNull { i, r ->
            try {
                r ?: throw RecordValidationException("порожній запис")
                val rec = EnergyRecord(
                    id = r.id ?: throw RecordValidationException("немає поля id"),
                    station = r.station ?: throw RecordValidationException("немає поля station"),
                    kind = enumOrThrow(r.kind ?: "", "kind"),
                    timestampMs = r.time?.let(IsoTime::parse) ?: throw RecordValidationException("некоректний час «${r.time}»"),
                    generationMwh = r.generationMwh ?: throw RecordValidationException("немає generation_mwh"),
                    levelM = r.levelM ?: throw RecordValidationException("немає level_m"),
                    status = enumOrThrow(r.status ?: "", "status")
                )
                RecordValidator.validate(rec)?.let { throw RecordValidationException(it) }
                rec
            } catch (e: RecordValidationException) {
                errors += LineError(i + 1, e.message ?: "некоректний запис"); null
            }
        }
        if (dto.count != null && dto.count != dto.records.orEmpty().size) {
            errors += LineError(0, "лічильник count=${dto.count}, а записів ${dto.records.orEmpty().size} — файл, ймовірно, обрізано")
        }
        return ParseReport(records, errors)
    }
}
