package com.example.mse.ui.screens.task27

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.mse.data.source.AppSmokeChecks
import com.example.mse.logic.CheckStatus
import com.example.mse.ui.components.LabeledValue
import com.example.mse.ui.components.SectionTitle
import com.example.mse.ui.components.StateColors
import com.example.mse.ui.components.StatusPill

private fun deviceInfo(context: Context): List<Pair<String, String>> {
    val cfg = context.resources.configuration
    val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
    return listOf(
        "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "Пристрій" to "${Build.MANUFACTURER} ${Build.MODEL}",
        "ABI" to Build.SUPPORTED_ABIS.joinToString(),
        "Екран" to "${cfg.screenWidthDp}×${cfg.screenHeightDp} dp, ${context.resources.displayMetrics.densityDpi} dpi",
        "minSdk / targetSdk" to "${context.applicationInfo.minSdkVersion} / ${context.applicationInfo.targetSdkVersion}",
        "Пакет" to pkg.packageName
    )
}

@Composable
fun ReleaseScreen() {
    val context = LocalContext.current
    val vm: ReleaseViewModel = viewModel(
        factory = viewModelFactory {
            initializer { ReleaseViewModel(AppSmokeChecks.buildFacts(context), deviceInfo(context), { AppSmokeChecks.checks(context.applicationContext) }) }
        }
    )
    val s by vm.uiState.collectAsStateWithLifecycle()

    LazyVerticalGrid(
        columns = GridCells.Adaptive(340.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        fullSpan { SectionTitle("Реліз і перевірка збірки", "APK/AAB, підпис keystore, R8, build flavors, самоперевірка функцій") }
        item {
            Panel("Збірка") {
                val f = s.facts
                Row {
                    LabeledValue("Версія", "${f.versionName} (${f.versionCode})", Modifier.weight(1f))
                    LabeledValue("Варіант", "${f.flavor}${f.buildType.replaceFirstChar { it.uppercase() }}", Modifier.weight(1f))
                }
                Row {
                    LabeledValue("R8", if (f.minified) "увімкнено" else "вимкнено", Modifier.weight(1f), valueColor = if (f.minified) StateColors.Ok else StateColors.Warning)
                    LabeledValue("Debuggable", if (f.debuggable) "так" else "ні", Modifier.weight(1f), valueColor = if (f.debuggable) StateColors.Warning else StateColors.Ok)
                }
                Text("Сертифікат підпису", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(f.certSubject ?: "невідомо", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                Text("SHA-256: ${f.certSha256?.take(47) ?: "—"}…", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
            }
        }
        item {
            Panel("Чек-лист релізу (${s.checklist.count { it.ok }}/${s.checklist.size})") {
                s.checklist.forEach { c ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            if (c.ok) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null,
                            tint = if (c.ok) StateColors.Ok else StateColors.Warning, modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(c.title, style = MaterialTheme.typography.bodyMedium)
                            if (!c.ok) Text(c.hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        item {
            Panel("Тестовий пристрій") {
                s.device.forEach { (k, v) -> LabeledValue(k, v) }
            }
        }
        item {
            Panel("Самоперевірка ключових функцій") {
                Button(onClick = vm::runChecks, enabled = !s.running, modifier = Modifier.fillMaxWidth()) {
                    Text(if (s.running) "Виконується…" else if (s.runs == 0) "Запустити перевірку" else "Повторити перевірку")
                }
                if (s.results.isNotEmpty()) {
                    val color = if (s.failed > 0) StateColors.Danger else if (s.running) StateColors.Info else StateColors.Ok
                    StatusPill("Пройдено ${s.passed} з ${s.results.size}" + if (s.failed > 0) ", помилок ${s.failed}" else "", color)
                }
                s.results.forEach { r ->
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        when (r.status) {
                            CheckStatus.RUNNING -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            CheckStatus.PASSED -> Icon(Icons.Default.CheckCircle, null, tint = StateColors.Ok, modifier = Modifier.size(20.dp))
                            CheckStatus.FAILED -> Icon(Icons.Default.Error, null, tint = StateColors.Danger, modifier = Modifier.size(20.dp))
                            CheckStatus.PENDING -> Icon(Icons.Default.HourglassEmpty, null, tint = StateColors.Neutral, modifier = Modifier.size(20.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(r.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            if (r.details.isNotEmpty()) Text(r.details, style = MaterialTheme.typography.labelSmall)
                        }
                        if (r.status == CheckStatus.PASSED || r.status == CheckStatus.FAILED) Text("${r.durationMs} мс", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

private fun LazyGridScope.fullSpan(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
private fun Panel(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            content()
        }
    }
}
