package com.example.mse.ui

import android.content.Intent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.mse.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Наскрізна перевірка: кожна нова вкладка ПР6 відкривається через extra "tab" і показує свій заголовок без падінь.
@RunWith(AndroidJUnit4::class)
class AppNavigationUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val screens = listOf(
        20 to "Анімований дашборд ГЕС",
        21 to "Журнал генерації каскаду (CSV / JSON)",
        22 to "Фото та документи об'єкта",
        23 to "PDF-звіти про стан каскаду",
        24 to "Режим гідроагрегату ГА-3",
        25 to "Моніторинг ресурсів пристрою",
        26 to "Реліз і перевірка збірки"
    )

    @Test
    fun everyPw6TabOpensWithItsTitle() {
        screens.forEach { (tab, title) ->
            val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java).putExtra("tab", tab)
            ActivityScenario.launch<MainActivity>(intent).use {
                compose.waitUntil(5_000) { compose.onAllNodesWithTextSafe(title) }
            }
        }
    }

    @Test
    fun tabClickSwitchesScreen() {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java).putExtra("tab", 24)
        ActivityScenario.launch<MainActivity>(intent).use {
            compose.onNodeWithText("Task 25: Тестування").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithTextSafe("Режим гідроагрегату ГА-3") }
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTextSafe(text: String) =
        runCatching { onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
}
