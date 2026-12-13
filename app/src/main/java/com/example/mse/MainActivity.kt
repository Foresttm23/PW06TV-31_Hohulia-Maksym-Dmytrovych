package com.example.mse

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DoorSliding
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Water
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.example.mse.ui.screens.task1.HydroForecastScreen
import com.example.mse.ui.screens.task2.HydroConfigScreen
import com.example.mse.ui.screens.task3.HydroDashboardScreen
import com.example.mse.ui.screens.task4.AuthRegistrationScreen
import com.example.mse.ui.screens.task5.HydroNavMenuScreen
import com.example.mse.ui.screens.task6.HydroWaterControlScreen
import com.example.mse.ui.screens.task7.HydroSpillwayControlScreen
import com.example.mse.ui.screens.task8.HydroOperationsCenterScreen
import com.example.mse.ui.screens.task9.ReservoirJournalScreen
import com.example.mse.ui.screens.task10.CascadeForecastScreen
import com.example.mse.ui.screens.task11.SecureAccessScreen
import com.example.mse.ui.screens.task12.NetworkErrorsScreen
import com.example.mse.ui.screens.task13.SensorStreamsScreen
import com.example.mse.ui.screens.task14.HydroObjectListScreen
import com.example.mse.ui.screens.task15.HydroObjectSearchScreen
import com.example.mse.ui.screens.task16.HydroMapScreen
import com.example.mse.ui.screens.task17.SensorPanelScreen
import com.example.mse.ui.screens.task18.NotificationsScreen
import com.example.mse.ui.screens.task19.EnergyChartsScreen
import com.example.mse.ui.screens.task20.TiltScreen
import com.example.mse.ui.screens.task21.AnimatedDashboardScreen
import com.example.mse.ui.screens.task22.EnergyFilesScreen
import com.example.mse.ui.screens.task23.MediaLibraryScreen
import com.example.mse.ui.screens.task24.PdfReportScreen
import com.example.mse.ui.screens.task25.RegimeCheckScreen
import com.example.mse.ui.screens.task26.ResourceMonitorScreen
import com.example.mse.ui.screens.task27.ReleaseScreen
import com.example.mse.data.notify.EXTRA_ALERT_ID
import com.example.mse.ui.theme.MSETheme
import com.example.mse.data.source.DataStoreThemeStore
import com.example.mse.model.ThemeMode
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState

class MainActivity : ComponentActivity() {
    // singleTop + onNewIntent: тап по сповіщенню, коли застосунок уже відкритий, переключає вкладку без нового екземпляра.
    private val launchIntent = mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        launchIntent.value = intent
        val themeStore = DataStoreThemeStore.get(this)
        setContent {
            // Тема з Task 26 застосовується до всього застосунку; null — ще не прочитано з DataStore.
            val prefs by themeStore.prefs.collectAsState(initial = null)
            val dark = when (prefs?.mode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                else -> isSystemInDarkTheme()
            }
            MSETheme(darkTheme = dark, dynamicColor = prefs?.dynamicColor ?: true) {
                val i = launchIntent.value
                MainAppScreen(
                    initialTab = i?.getIntExtra("tab", 0) ?: 0,
                    alertId = i?.getIntExtra(EXTRA_ALERT_ID, -1)?.takeIf { it >= 0 },
                    intentToken = i
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launchIntent.value = intent
    }
}

data class NavigationTab(
    val title: String,
    val icon: ImageVector,
    val screen: @Composable () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScreen(initialTab: Int = 0, alertId: Int? = null, intentToken: Any? = null) {
    var selectedTabIndex by remember { mutableIntStateOf(initialTab) }
    // Новий інтент (тап по сповіщенню) знову виставляє вкладку, навіть якщо користувач встиг її змінити.
    LaunchedEffect(intentToken) { selectedTabIndex = initialTab }

    val tabs = listOf(
        NavigationTab(
            title = "Task 1: Рівень",
            icon = Icons.Default.Water,
            screen = { HydroForecastScreen() }
        ),
        NavigationTab(
            title = "Task 2: Калькулятор",
            icon = Icons.Default.Calculate,
            screen = { HydroConfigScreen() }
        ),
        NavigationTab(
            title = "Task 3: Дашборд",
            icon = Icons.Default.Dashboard,
            screen = { HydroDashboardScreen() }
        ),
        NavigationTab(
            title = "Task 4: Авторизація",
            icon = Icons.Default.Lock,
            screen = { AuthRegistrationScreen() }
        ),
        NavigationTab(
            title = "Task 5: Навігація",
            icon = Icons.Default.Explore,
            screen = { HydroNavMenuScreen() }
        ),
        NavigationTab(
            title = "Task 6: Баланс води",
            icon = Icons.Default.Analytics,
            screen = { HydroWaterControlScreen() }
        ),
        NavigationTab(
            title = "Task 7: Затвори",
            icon = Icons.Default.DoorSliding,
            screen = { HydroSpillwayControlScreen() }
        ),
        NavigationTab(
            title = "Task 8: Диспетчер",
            icon = Icons.Default.Computer,
            screen = { HydroOperationsCenterScreen() }
        ),
        NavigationTab(
            title = "Task 9: Repository",
            icon = Icons.Default.Storage,
            screen = { ReservoirJournalScreen() }
        ),
        NavigationTab(
            title = "Task 10: REST API",
            icon = Icons.Default.CloudDownload,
            screen = { CascadeForecastScreen() }
        ),
        NavigationTab(
            title = "Task 11: Токен і ролі",
            icon = Icons.Default.VerifiedUser,
            screen = { SecureAccessScreen() }
        ),
        NavigationTab(
            title = "Task 12: Помилки мережі",
            icon = Icons.Default.ReportProblem,
            screen = { NetworkErrorsScreen() }
        ),
        NavigationTab(
            title = "Task 13: Flow датчиків",
            icon = Icons.Default.Sensors,
            screen = { SensorStreamsScreen() }
        ),
        NavigationTab(
            title = "Task 14: Список і мапа",
            icon = Icons.Default.ViewList,
            screen = { HydroObjectListScreen() }
        ),
        NavigationTab(
            title = "Task 15: Пошук і фільтри",
            icon = Icons.Default.FilterAlt,
            screen = { HydroObjectSearchScreen() }
        ),
        NavigationTab(
            title = "Task 16: GPS і мапа",
            icon = Icons.Default.Map,
            screen = { HydroMapScreen() }
        ),
        NavigationTab(
            title = "Task 17: Панель датчиків",
            icon = Icons.Default.Speed,
            screen = { SensorPanelScreen() }
        ),
        NavigationTab(
            title = "Task 18: Сповіщення",
            icon = Icons.Default.Notifications,
            screen = { NotificationsScreen(alertId) }
        ),
        NavigationTab(
            title = "Task 19: Графіки",
            icon = Icons.Default.BarChart,
            screen = { EnergyChartsScreen() }
        ),
        NavigationTab(
            title = "Task 20: Нахил",
            icon = Icons.Default.ScreenRotation,
            screen = { TiltScreen() }
        ),
        NavigationTab(
            title = "Task 21: Анімації",
            icon = Icons.Default.Animation,
            screen = { AnimatedDashboardScreen() }
        ),
        NavigationTab(
            title = "Task 22: CSV і JSON",
            icon = Icons.Default.TableChart,
            screen = { EnergyFilesScreen() }
        ),
        NavigationTab(
            title = "Task 23: Фото й документи",
            icon = Icons.Default.PhotoLibrary,
            screen = { MediaLibraryScreen() }
        ),
        NavigationTab(
            title = "Task 24: PDF-звіти",
            icon = Icons.Default.PictureAsPdf,
            screen = { PdfReportScreen() }
        ),
        NavigationTab(
            title = "Task 25: Тестування",
            icon = Icons.Default.Science,
            screen = { RegimeCheckScreen() }
        ),
        NavigationTab(
            title = "Task 26: Ресурси",
            icon = Icons.Default.Memory,
            screen = { ResourceMonitorScreen() }
        ),
        NavigationTab(
            title = "Task 27: Реліз",
            icon = Icons.Default.RocketLaunch,
            screen = { ReleaseScreen() }
        )
    )

    selectedTabIndex = selectedTabIndex.coerceIn(0, tabs.lastIndex)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            PrimaryScrollableTabRow(
                selectedTabIndex = selectedTabIndex,
                modifier = Modifier.statusBarsPadding(),
                edgePadding = 16.dp
            ) {
                tabs.forEachIndexed { index, tab ->
                    Tab(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        text = { Text(tab.title) },
                        icon = { Icon(imageVector = tab.icon, contentDescription = tab.title) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            tabs[selectedTabIndex].screen()
        }
    }
}
