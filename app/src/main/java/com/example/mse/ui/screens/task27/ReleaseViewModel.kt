package com.example.mse.ui.screens.task27

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mse.logic.BuildFacts
import com.example.mse.logic.CheckResult
import com.example.mse.logic.CheckStatus
import com.example.mse.logic.ChecklistItem
import com.example.mse.logic.ReleaseInfo
import com.example.mse.logic.SmokeCheck
import com.example.mse.logic.SmokeRunner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReleaseUiState(
    val facts: BuildFacts,
    val checklist: List<ChecklistItem>,
    val device: List<Pair<String, String>>,
    val results: List<CheckResult> = emptyList(),
    val running: Boolean = false,
    val runs: Int = 0
) {
    val passed get() = results.count { it.status == CheckStatus.PASSED }
    val failed get() = results.count { it.status == CheckStatus.FAILED }
}

class ReleaseViewModel(
    facts: BuildFacts,
    device: List<Pair<String, String>>,
    private val checks: () -> List<SmokeCheck>,
    private val runner: SmokeRunner = SmokeRunner()
) : ViewModel() {
    private val _state = MutableStateFlow(ReleaseUiState(facts, ReleaseInfo.checklist(facts), device))
    val uiState: StateFlow<ReleaseUiState> = _state.asStateFlow()

    fun runChecks() {
        // Прапорець ставиться синхронно, до запуску корутини: друге швидке натискання вже бачить running = true.
        if (_state.value.running) return
        _state.update { it.copy(running = true) }
        viewModelScope.launch {
            runner.run(checks()) { r -> _state.update { it.copy(results = r) } }
            _state.update { it.copy(running = false, runs = it.runs + 1) }
        }
    }
}
