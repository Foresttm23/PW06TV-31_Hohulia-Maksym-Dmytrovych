package com.example.mse.ui.screens.task24

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mse.data.source.ReportWriter
import com.example.mse.logic.EnergyDemoData
import com.example.mse.logic.ReportBuilder
import com.example.mse.model.EnergyRecord
import com.example.mse.model.GeneratedReport
import com.example.mse.model.ReportRequest
import com.example.mse.model.ReportSection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ReportUiState(
    val request: ReportRequest = ReportRequest(),
    val titleError: String? = null,
    val authorError: String? = null,
    val sectionsError: String? = null,
    val dataLabel: String = "",
    val progress: Pair<Int, Int>? = null,
    val generating: Boolean = false,
    val reports: List<GeneratedReport> = emptyList(),
    val preview: GeneratedReport? = null,
    val message: String? = null
)

// Дані для звіту — записи з журналу Task 22; якщо журнал порожній, звіт будується на демо-даних (це видно в UI).
class PdfReportViewModel(
    private val loadRecords: suspend () -> List<EnergyRecord>,
    private val writer: ReportWriter,
    private val dir: File,
    private val pageCounter: (File) -> Int = { 0 },
    private val clock: () -> Long = System::currentTimeMillis,
    private val worker: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {
    private val _state = MutableStateFlow(ReportUiState())
    val uiState: StateFlow<ReportUiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        refreshList()
        viewModelScope.launch {
            val n = loadRecords().size
            _state.update { it.copy(dataLabel = if (n > 0) "Журнал генерації (Task 22): $n записів" else "Журнал порожній — буде використано демо-дані за 90 діб") }
        }
    }

    fun edit(t: (ReportRequest) -> ReportRequest) = _state.update { it.copy(request = t(it.request), titleError = null, authorError = null, sectionsError = null) }

    fun toggleSection(s: ReportSection) = edit { r -> r.copy(sections = if (s in r.sections) r.sections - s else r.sections + s) }

    fun toggleStation(name: String) = edit { r -> r.copy(stations = if (name in r.stations) r.stations - name else r.stations + name) }

    private fun validate(r: ReportRequest): Boolean {
        val title = when {
            r.title.isBlank() -> "Вкажіть назву звіту"
            r.title.length > 80 -> "Не довше 80 символів"
            else -> null
        }
        val author = if (r.author.isBlank()) "Вкажіть, хто формує звіт" else null
        val sections = if (r.sections.isEmpty()) "Оберіть хоча б один розділ" else null
        _state.update { it.copy(titleError = title, authorError = author, sectionsError = sections) }
        return title == null && author == null && sections == null
    }

    fun generate() {
        val request = _state.value.request
        if (_state.value.generating || !validate(request)) return
        val now = clock()
        val file = File(dir, fileName(request.title, now))
        job = viewModelScope.launch {
            _state.update { it.copy(generating = true, progress = 0 to 0) }
            try {
                // Розкладка й малювання — на фоновому диспетчері: UI лишається чуйним навіть на сотнях сторінок.
                val pages = withContext(worker) {
                    val records = loadRecords().ifEmpty { EnergyDemoData.generate(90, now) }
                    val plan = ReportBuilder.build(request, records, now, writer::measure)
                    writer.write(plan, file, now) { p, t -> _state.update { s -> s.copy(progress = p to t) } }
                    plan.totalPages
                }
                _state.update { it.copy(message = "Звіт збережено: ${file.name} ($pages стор.)") }
            } catch (e: CancellationException) {
                file.delete()
                File(file.path + ".part").delete()
                _state.update { it.copy(message = "Генерацію скасовано") }
                throw e
            } catch (e: Exception) {
                file.delete()
                _state.update { it.copy(message = "Помилка генерації: ${e.message}") }
            } finally {
                _state.update { it.copy(generating = false, progress = null) }
                refreshList()
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    fun refreshList() = _state.update { s ->
        s.copy(reports = dir.listFiles { f -> f.extension == "pdf" }.orEmpty()
            .sortedByDescending { it.lastModified() }
            .map { GeneratedReport(it.name, it.path, it.length(), it.lastModified(), pageCounter(it)) })
    }

    fun delete(r: GeneratedReport) {
        File(r.path).delete()
        _state.update { it.copy(preview = null, message = "Видалено ${r.name}") }
        refreshList()
    }

    fun open(r: GeneratedReport?) = _state.update { it.copy(preview = r) }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    companion object {
        fun fileName(title: String, nowMs: Long): String {
            val slug = title.trim().replace(Regex("[\\\\/:*?\"<>|]"), "").replace(Regex("\\s+"), "_").take(40).ifEmpty { "Звіт" }
            return "${slug}_${SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date(nowMs))}.pdf"
        }
    }
}
