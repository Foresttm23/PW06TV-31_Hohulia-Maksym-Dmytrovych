package com.example.mse.ui.screens.task22

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mse.data.repository.EnergyFileRepository
import com.example.mse.data.repository.LoadResult
import com.example.mse.logic.EnergyDemoData
import com.example.mse.logic.RecordAnalytics
import com.example.mse.logic.RecordValidator
import com.example.mse.model.Cascade
import com.example.mse.model.EnergyRecord
import com.example.mse.model.FileFormat
import com.example.mse.model.PeriodPreset
import com.example.mse.model.RecordQuery
import com.example.mse.model.RecordSort
import com.example.mse.model.RecordStatus
import com.example.mse.model.RecordSummary
import com.example.mse.model.StationKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class RecordForm(
    val station: String = Cascade.stations.first().first,
    val dateMs: Long? = null,
    val generation: String = "",
    val level: String = "",
    val status: RecordStatus = RecordStatus.NORMAL,
    val generationError: String? = null,
    val levelError: String? = null,
    val dateError: String? = null
)

data class FilesUiState(
    val format: FileFormat = FileFormat.CSV,
    val records: List<EnergyRecord> = emptyList(),
    val query: RecordQuery = RecordQuery(),
    val visible: List<EnergyRecord> = emptyList(),
    val summary: RecordSummary = RecordAnalytics.summary(emptyList()),
    val loading: Boolean = false,
    val fileMissing: Boolean = false,
    val fileBytes: Int = 0,
    val parseErrors: List<String> = emptyList(),
    val message: String? = null,
    val form: RecordForm = RecordForm(),
    val formOpen: Boolean = false
)

class EnergyFilesViewModel(
    private val repo: EnergyFileRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {
    private val _state = MutableStateFlow(FilesUiState())
    val uiState: StateFlow<FilesUiState> = _state.asStateFlow()

    init {
        reload()
    }

    // Похідні дані (відфільтрований список і підсумки) перераховуються в одному місці при будь-якій зміні.
    private fun FilesUiState.recompute(): FilesUiState {
        val visible = RecordAnalytics.apply(records, query, clock())
        return copy(visible = visible, summary = RecordAnalytics.summary(visible))
    }

    fun reload() = viewModelScope.launch {
        _state.update { it.copy(loading = true) }
        val format = _state.value.format
        when (val r = repo.load(format)) {
            is LoadResult.Loaded -> _state.update {
                it.copy(
                    records = r.report.records, loading = false, fileMissing = false, fileBytes = r.bytes,
                    parseErrors = EnergyFileRepository.describe(r.report.errors, format),
                    message = if (r.report.errors.isEmpty()) "Завантажено ${r.report.records.size} записів з ${format.fileName}"
                    else "Завантажено ${r.report.records.size}, пропущено ${r.report.errors.size} пошкоджених"
                ).recompute()
            }
            LoadResult.Missing -> _state.update {
                it.copy(records = emptyList(), loading = false, fileMissing = true, fileBytes = 0, parseErrors = emptyList()).recompute()
            }
            is LoadResult.Failed -> _state.update { it.copy(loading = false, message = r.message) }
        }
    }

    fun setFormat(f: FileFormat) {
        if (f == _state.value.format) return
        _state.update { it.copy(format = f) }
        reload()
    }

    private fun persist(records: List<EnergyRecord>, success: String, errors: List<String> = emptyList()) = viewModelScope.launch {
        val format = _state.value.format
        repo.save(format, records)
            .onSuccess { bytes ->
                _state.update {
                    it.copy(records = records, fileMissing = false, fileBytes = bytes, parseErrors = errors, message = success).recompute()
                }
            }
            .onFailure { e -> _state.update { it.copy(message = "Не вдалося зберегти: ${e.message}") } }
    }

    fun generateDemo(days: Int = 90) =
        persist(EnergyDemoData.generate(days, clock()), "Згенеровано ${days * Cascade.stations.size} записів за $days діб")

    // Конвертація зберігає поточні записи в інший формат і перемикається на нього.
    fun convertTo(target: FileFormat) = viewModelScope.launch {
        val records = _state.value.records
        repo.save(target, records).onSuccess {
            _state.update { it.copy(format = target, message = "Записи збережено у ${target.fileName}") }
            reload()
        }.onFailure { e -> _state.update { it.copy(message = "Помилка конвертації: ${e.message}") } }
    }

    fun corruptFile() = viewModelScope.launch {
        repo.corrupt(_state.value.format)
        reload()
    }

    fun clearFile() = viewModelScope.launch {
        repo.clear(_state.value.format)
        reload()
    }

    fun deleteRecord(id: String) = persist(_state.value.records.filterNot { it.id == id }, "Запис видалено")

    fun export(write: (String) -> Unit) = viewModelScope.launch {
        val s = _state.value
        val text = repo.encode(s.format, s.visible)
        runCatching { withContext(io) { write(text) } }
            .onSuccess { _state.update { it.copy(message = "Експортовано ${s.visible.size} записів (${s.format.title})") } }
            .onFailure { e -> _state.update { it.copy(message = "Помилка експорту: ${e.message}") } }
    }

    fun import(read: () -> String) = viewModelScope.launch {
        val text = runCatching { withContext(io) { read() } }.getOrElse { e ->
            _state.update { it.copy(message = "Не вдалося прочитати файл: ${e.message}") }
            return@launch
        }
        val format = repo.detect(text)
        val report = repo.decode(format, text)
        if (report.records.isEmpty()) {
            _state.update { it.copy(message = "У файлі немає валідних записів", parseErrors = EnergyFileRepository.describe(report.errors, format)) }
            return@launch
        }
        val merged = RecordAnalytics.merge(_state.value.records, report.records)
        persist(merged, "Імпортовано ${report.records.size} (${format.title}), пропущено ${report.errors.size}", EnergyFileRepository.describe(report.errors, format))
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun updateQuery(t: (RecordQuery) -> RecordQuery) = _state.update { it.copy(query = t(it.query)).recompute() }

    fun setPeriod(p: PeriodPreset) = updateQuery { it.copy(period = p) }

    fun setCustomRange(fromMs: Long?, toMs: Long?) = updateQuery { it.copy(period = PeriodPreset.CUSTOM, customFromMs = fromMs, customToMs = toMs) }

    fun toggleKind(k: StationKind) = updateQuery { it.copy(kinds = it.kinds.toggle(k)) }

    fun toggleStation(s: String) = updateQuery { it.copy(stations = it.stations.toggle(s)) }

    fun toggleStatus(s: RecordStatus) = updateQuery { it.copy(statuses = it.statuses.toggle(s)) }

    fun setSort(sort: RecordSort) = updateQuery { if (it.sort == sort) it.copy(descending = !it.descending) else it.copy(sort = sort, descending = true) }

    fun resetFilters() = updateQuery { RecordQuery(sort = it.sort, descending = it.descending) }

    fun openForm(open: Boolean) = _state.update { it.copy(formOpen = open, form = if (open) RecordForm(dateMs = clock()) else it.form) }

    fun editForm(t: (RecordForm) -> RecordForm) = _state.update { it.copy(form = t(it.form)) }

    fun submitForm(): Boolean {
        val f = _state.value.form
        val gen = f.generation.replace(',', '.').toDoubleOrNull()
        val lvl = f.level.replace(',', '.').toDoubleOrNull()
        val checked = f.copy(
            generationError = when {
                gen == null -> "Введіть число"
                gen < 0 -> "Не може бути від'ємним"
                else -> null
            },
            levelError = if (lvl == null) "Введіть число" else null,
            dateError = if (f.dateMs == null) "Оберіть дату" else if (f.dateMs > clock() + RecordAnalytics.DAY_MS) "Дата в майбутньому" else null
        )
        val record = if (checked.generationError == null && checked.levelError == null && checked.dateError == null) EnergyRecord(
            UUID.randomUUID().toString().take(8), f.station, Cascade.kindOf(f.station) ?: StationKind.HPP, f.dateMs!!, gen!!, lvl!!, f.status
        ) else null
        val modelError = record?.let(RecordValidator::validate)
        if (record == null || modelError != null) {
            _state.update { it.copy(form = checked.copy(levelError = checked.levelError ?: modelError?.takeIf { e -> "рівень" in e }, generationError = checked.generationError ?: modelError?.takeIf { e -> "генерація" in e })) }
            return false
        }
        _state.update { it.copy(formOpen = false, form = RecordForm()) }
        persist(_state.value.records + record, "Запис «${record.station}» збережено у ${_state.value.format.fileName}")
        return true
    }
}

private fun <T> Set<T>.toggle(v: T) = if (v in this) this - v else this + v
