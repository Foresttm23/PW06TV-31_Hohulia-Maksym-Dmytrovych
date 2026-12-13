package com.example.mse.ui.screens.task26

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mse.data.source.ResourceProbes
import com.example.mse.data.source.ThemeStore
import com.example.mse.logic.DashboardMath
import com.example.mse.logic.ResourceMath
import com.example.mse.model.BatterySample
import com.example.mse.model.CoreFreq
import com.example.mse.model.MemorySample
import com.example.mse.model.ResourceAlert
import com.example.mse.model.ResourceKind
import com.example.mse.model.ResourceLevel
import com.example.mse.model.StorageSample
import com.example.mse.model.ThemeMode
import com.example.mse.model.ThemePrefs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.math.sqrt

data class MonitorUiState(
    val intervalMs: Long = 1000,
    val paused: Boolean = false,
    val samples: Int = 0,
    val cores: Int = 1,
    val cpuPercent: Double = 0.0,
    val cpuHistory: List<Double> = emptyList(),
    val coreFreqs: List<CoreFreq> = emptyList(),
    val threads: Int = 0,
    val memory: MemorySample? = null,
    val memoryHistory: List<Double> = emptyList(),
    val battery: BatterySample? = null,
    val batteryHistory: List<Double> = emptyList(),
    val network: String = "—",
    val rxPerSec: Double = 0.0,
    val txPerSec: Double = 0.0,
    val rxHistory: List<Double> = emptyList(),
    val txHistory: List<Double> = emptyList(),
    val storage: StorageSample? = null,
    val alerts: List<ResourceAlert> = emptyList(),
    val stressWorkers: Int = 0,
    val ballastMb: Int = 0,
    val theme: ThemePrefs = ThemePrefs(),
    val expanded: ResourceKind? = null
) {
    val cpuLevel get() = ResourceMath.level(cpuPercent, 50.0, 80.0)
    val memoryLevel get() = memory?.let { if (it.lowMemory) ResourceLevel.CRITICAL else ResourceMath.level(it.usedPercent, 75.0, 90.0) } ?: ResourceLevel.OK
    val batteryLevel get() = battery?.let { ResourceMath.batteryLevel(it.levelPercent, it.charging) } ?: ResourceLevel.OK
    val storageLevel get() = storage?.let { ResourceMath.level(it.usedPercent, 85.0, 95.0) } ?: ResourceLevel.OK
}

class ResourceMonitorViewModel(
    private val probes: ResourceProbes,
    private val themeStore: ThemeStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val cpuDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {
    private val _state = MutableStateFlow(MonitorUiState(cores = probes.cores))
    val uiState: StateFlow<MonitorUiState> = _state.asStateFlow()

    private var prevTicks: Long? = null
    private var prevTraffic: Pair<Long, Long>? = null
    private var prevAt = 0L
    private var stressJob: Job? = null
    private val ballast = mutableListOf<ByteArray>()

    init {
        viewModelScope.launch {
            while (isActive) {
                if (!_state.value.paused) sample()
                delay(_state.value.intervalMs)
            }
        }
        viewModelScope.launch {
            probes.battery().catch { }.collect { b ->
                _state.update { it.copy(battery = b, batteryHistory = DashboardMath.appendCapped(it.batteryHistory, b.levelPercent.toDouble(), HISTORY)).withAlerts() }
            }
        }
        viewModelScope.launch { themeStore.prefs.collect { p -> _state.update { it.copy(theme = p) } } }
    }

    // Виміри йдуть паралельно на різних диспетчерах (CPU/пам'ять — Default, файли й мережа — IO), а в UI
    // потрапляє один узгоджений знімок через єдиний update — жодних «півоновлених» кадрів.
    private suspend fun sample() = coroutineScope {
        val now = clock()
        val cpu = async(cpuDispatcher) { Triple(probes.cpuTicks(), probes.coreFreqs(), probes.threads()) }
        val mem = async(cpuDispatcher) { probes.memory() }
        val net = async(ioDispatcher) { probes.traffic() }
        val storage = if (_state.value.samples % STORAGE_EVERY == 0) async(ioDispatcher) { probes.storage() } else null
        val (ticks, freqs, threads) = cpu.await()
        val m = mem.await()
        val t = net.await()
        val st = storage?.await()
        val elapsed = now - prevAt
        val cpuPct = prevTicks?.let { ResourceMath.cpuPercent(it, ticks, elapsed, probes.cores) }
        val rx = prevTraffic?.let { ResourceMath.ratePerSecond(it.first, t.rxBytes, elapsed) } ?: 0.0
        val tx = prevTraffic?.let { ResourceMath.ratePerSecond(it.second, t.txBytes, elapsed) } ?: 0.0
        prevTicks = ticks
        prevTraffic = t.rxBytes to t.txBytes
        prevAt = now
        _state.update { s ->
            val smoothed = cpuPct?.let { ResourceMath.ema(s.cpuHistory.lastOrNull(), it) }
            s.copy(
                samples = s.samples + 1,
                cpuPercent = smoothed ?: s.cpuPercent,
                cpuHistory = smoothed?.let { DashboardMath.appendCapped(s.cpuHistory, it, HISTORY) } ?: s.cpuHistory,
                coreFreqs = freqs, threads = threads,
                memory = m, memoryHistory = DashboardMath.appendCapped(s.memoryHistory, m.usedPercent, HISTORY),
                network = t.network, rxPerSec = rx, txPerSec = tx,
                rxHistory = DashboardMath.appendCapped(s.rxHistory, rx, HISTORY),
                txHistory = DashboardMath.appendCapped(s.txHistory, tx, HISTORY),
                storage = st ?: s.storage
            ).withAlerts()
        }
    }

    private fun MonitorUiState.withAlerts(): MonitorUiState {
        val list = buildList {
            if (ResourceMath.sustained(cpuHistory, 80.0, 3)) add(ResourceAlert(ResourceKind.CPU, "CPU понад 80 % три виміри поспіль", ResourceLevel.CRITICAL))
            memory?.let {
                if (it.lowMemory) add(ResourceAlert(ResourceKind.MEMORY, "Система повідомляє про нестачу пам'яті", ResourceLevel.CRITICAL))
                else if (it.heapPercent >= 75) add(ResourceAlert(ResourceKind.MEMORY, "Heap застосунку заповнено на ${it.heapPercent.toInt()} %", ResourceLevel.WARN))
            }
            battery?.let {
                if (batteryLevel != ResourceLevel.OK) add(ResourceAlert(ResourceKind.BATTERY, "Низький заряд: ${it.levelPercent} %", batteryLevel))
                if (it.temperatureC >= 42) add(ResourceAlert(ResourceKind.BATTERY, "Перегрів батареї: ${it.temperatureC} °C", ResourceLevel.CRITICAL))
            }
            if (storageLevel != ResourceLevel.OK) add(ResourceAlert(ResourceKind.STORAGE, "Сховище заповнене на ${storage!!.usedPercent.toInt()} %", storageLevel))
        }
        return copy(alerts = list)
    }

    fun setInterval(ms: Long) = _state.update { it.copy(intervalMs = ms.coerceIn(250, 10_000)) }

    fun togglePause() = _state.update { it.copy(paused = !it.paused) }

    fun toggleExpanded(kind: ResourceKind) = _state.update { it.copy(expanded = if (it.expanded == kind) null else kind) }

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { themeStore.setMode(mode) }

    fun setDynamicColor(enabled: Boolean) = viewModelScope.launch { themeStore.setDynamicColor(enabled) }

    // Стрес-тест: по одному обчислювальному потоку на ядро у ВЛАСНОМУ пулі. На Dispatchers.Default ці цикли
    // зайняли б усі потоки, і виміри самого монітора (теж на Default) чекали б у черзі до кінця тесту.
    fun toggleStress(durationMs: Long = 20_000) {
        if (stressJob?.isActive == true) {
            stressJob?.cancel()
            return
        }
        val workers = probes.cores
        stressJob = viewModelScope.launch {
            _state.update { it.copy(stressWorkers = workers) }
            val pool = Executors.newFixedThreadPool(workers).asCoroutineDispatcher()
            try {
                val end = clock() + durationMs
                coroutineScope {
                    repeat(workers) {
                        launch(pool) {
                            var x = 0.0
                            while (clock() < end) {
                                ensureActive()
                                for (i in 1..50_000) x += sqrt(i.toDouble())
                            }
                            if (x < 0) println(x)   // не дає JIT викинути «марний» цикл
                        }
                    }
                }
            } finally {
                pool.close()
                _state.update { it.copy(stressWorkers = 0) }
            }
        }
    }

    // Баласт тримається у ViewModel, тож heap справді росте; кожну сторінку масиву «торкаємось», щоб пам'ять виділилась фізично.
    fun addBallast(mb: Int = 32) = viewModelScope.launch {
        val ok = withContext(cpuDispatcher) {
            runCatching { ByteArray(mb * 1024 * 1024).also { a -> for (i in a.indices step 4096) a[i] = 1 } }.getOrNull()
        }
        if (ok != null) ballast += ok
        _state.update { it.copy(ballastMb = ballast.size * mb) }
    }

    fun releaseBallast() {
        ballast.clear()
        System.gc()
        _state.update { it.copy(ballastMb = 0) }
    }

    override fun onCleared() {
        ballast.clear()
    }

    companion object {
        const val HISTORY = 60
        const val STORAGE_EVERY = 10
    }
}
