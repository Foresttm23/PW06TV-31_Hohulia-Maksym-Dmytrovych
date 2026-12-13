package com.example.mse.ui.screens.task25

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mse.data.remote.LevelSource
import com.example.mse.data.remote.LevelSourceException
import com.example.mse.logic.RegimeCalculator
import com.example.mse.logic.RegimeField
import com.example.mse.logic.RegimeResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.Locale

data class RegimeUiState(
    val fields: Map<RegimeField, String> = mapOf(
        RegimeField.UPSTREAM to "80.6", RegimeField.DOWNSTREAM to "63.6", RegimeField.FLOW to "700", RegimeField.EFFICIENCY to "0.92"
    ),
    val errors: Map<RegimeField, String> = emptyMap(),
    val result: RegimeResult? = null,
    val loading: Boolean = false,
    val loadError: String? = null,
    val syncedAtMs: Long? = null
)

class RegimeViewModel(
    private val source: LevelSource,
    private val timeoutMs: Long = 3_000,
    private val clock: () -> Long = System::currentTimeMillis
) : ViewModel() {
    private val _state = MutableStateFlow(RegimeUiState())
    val uiState: StateFlow<RegimeUiState> = _state.asStateFlow()
    private var loadJob: Job? = null

    fun edit(field: RegimeField, value: String) = _state.update { it.copy(fields = it.fields + (field to value), errors = it.errors - field) }

    fun calculate(): Boolean {
        val f = _state.value.fields
        val (input, errors) = RegimeCalculator.validate(
            f.getValue(RegimeField.UPSTREAM), f.getValue(RegimeField.DOWNSTREAM), f.getValue(RegimeField.FLOW), f.getValue(RegimeField.EFFICIENCY)
        )
        _state.update { it.copy(errors = errors, result = input?.let(RegimeCalculator::compute)) }
        return input != null
    }

    // Повторне натискання скасовує попередній запит: у полях завжди дані з останньої відповіді, а не з тієї,
    // що випадково прийшла пізніше.
    fun loadFromScada() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, loadError = null) }
            try {
                val dto = withTimeout(timeoutMs) { source.current("GA-3") }
                _state.update {
                    it.copy(
                        loading = false, syncedAtMs = clock(), errors = emptyMap(),
                        fields = it.fields + mapOf(
                            RegimeField.UPSTREAM to "%.2f".format(Locale.US, dto.upstreamM),
                            RegimeField.DOWNSTREAM to "%.2f".format(Locale.US, dto.downstreamM),
                            RegimeField.FLOW to "%.0f".format(Locale.US, dto.flowM3s)
                        )
                    )
                }
            } catch (e: TimeoutCancellationException) {
                _state.update { it.copy(loading = false, loadError = "SCADA не відповіла за ${timeoutMs / 1000} с") }
            } catch (e: LevelSourceException) {
                _state.update { it.copy(loading = false, loadError = e.message) }
            }
        }
    }
}
