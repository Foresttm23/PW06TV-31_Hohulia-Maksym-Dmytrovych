package com.example.mse.ui.screens.task25

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.mse.data.remote.RemoteLevelSource
import com.example.mse.data.remote.mock.MockLevelsServer
import com.example.mse.logic.Regime
import com.example.mse.logic.RegimeCalculator
import com.example.mse.logic.RegimeField
import com.example.mse.ui.components.LabeledValue
import com.example.mse.ui.components.SectionTitle
import com.example.mse.ui.components.StateColors
import com.example.mse.ui.components.StatusPill
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val labels = mapOf(
    RegimeField.UPSTREAM to "Рівень верхнього б'єфа, м",
    RegimeField.DOWNSTREAM to "Рівень нижнього б'єфа, м",
    RegimeField.FLOW to "Витрата через турбіну, м³/с",
    RegimeField.EFFICIENCY to "ККД агрегату (0,5…0,97)"
)

fun regimeColor(r: Regime) = when (r) {
    Regime.IDLE -> StateColors.Warning
    Regime.PARTIAL -> StateColors.Info
    Regime.OPTIMAL -> StateColors.Ok
    Regime.OVERLOAD -> StateColors.Danger
}

// Тестові теги — стабільні ідентифікатори вузлів для UI-тестів (тексти можуть змінюватись при локалізації).
object RegimeTags {
    fun field(f: RegimeField) = "field_${f.name.lowercase()}"
    const val CALCULATE = "btn_calculate"
    const val SCADA = "btn_scada"
    const val LOADING = "scada_loading"
    const val LOAD_ERROR = "scada_error"
    const val POWER = "result_power"
    const val REGIME = "result_regime"
    const val BACK = "btn_back"
}

@Composable
fun RegimeCheckScreen(viewModel: RegimeViewModel? = null) {
    val vm: RegimeViewModel = viewModel ?: viewModel(
        factory = viewModelFactory { initializer { RegimeViewModel(RemoteLevelSource.create(MockLevelsServer())) } }
    )
    val nav = rememberNavController()
    NavHost(nav, startDestination = "form", modifier = Modifier.fillMaxSize()) {
        composable("form") { FormPage(vm, onResult = { nav.navigate("result") }) }
        composable("result") { ResultPage(vm, onBack = { nav.popBackStack() }) }
    }
}

@Composable
private fun FormPage(vm: RegimeViewModel, onResult: () -> Unit) {
    val s by vm.uiState.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("Режим гідроагрегату ГА-3", "Екран під тестами: unit, інтеграційні та UI-тести (Task 25)")
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = vm::loadFromScada, enabled = !s.loading, modifier = Modifier.fillMaxWidth().testTag(RegimeTags.SCADA)) {
                        if (s.loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Default.CloudDownload, null)
                        Text("  Отримати рівні з SCADA")
                    }
                    if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth().testTag(RegimeTags.LOADING))
                    s.loadError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag(RegimeTags.LOAD_ERROR)) }
                    s.syncedAtMs?.let {
                        Text("Синхронізовано о ${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(it))}", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            RegimeField.entries.forEach { f ->
                OutlinedTextField(
                    value = s.fields.getValue(f), onValueChange = { vm.edit(f, it) },
                    label = { Text(labels.getValue(f)) }, singleLine = true,
                    isError = f in s.errors, supportingText = s.errors[f]?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag(RegimeTags.field(f))
                )
            }
            Button(onClick = { if (vm.calculate()) onResult() }, modifier = Modifier.fillMaxWidth().testTag(RegimeTags.CALCULATE)) { Text("Розрахувати режим") }
        }
    }
}

@Composable
private fun ResultPage(vm: RegimeViewModel, onBack: () -> Unit) {
    val s by vm.uiState.collectAsStateWithLifecycle()
    val r = s.result ?: return
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(onClick = onBack, modifier = Modifier.testTag(RegimeTags.BACK)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                Text(" До параметрів")
            }
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Потужність агрегату", style = MaterialTheme.typography.labelMedium)
                    Text(
                        "%.1f МВт".format(Locale.US, r.powerMw), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag(RegimeTags.POWER)
                    )
                    StatusPill(r.regime.title, regimeColor(r.regime), Modifier.testTag(RegimeTags.REGIME))
                    LinearProgressIndicator({ (r.loadPercent / 110).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = regimeColor(r.regime))
                    Row {
                        LabeledValue("Напір", "%.2f м".format(Locale.US, r.headM), Modifier.weight(1f))
                        LabeledValue("Завантаження", "%.0f %% Nном".format(Locale.US, r.loadPercent), Modifier.weight(1f))
                        LabeledValue("Nном", "${RegimeCalculator.RATED_MW.toInt()} МВт", Modifier.weight(1f))
                    }
                }
            }
            if (r.warnings.isEmpty()) Text("Зауважень немає", color = StateColors.Ok)
            r.warnings.forEach {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        }
    }
}
