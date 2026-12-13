package com.example.mse.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mse.data.repository.EnergyFileRepository
import com.example.mse.data.source.InternalFileStore
import com.example.mse.ui.screens.task22.EnergyFilesScreen
import com.example.mse.ui.screens.task22.EnergyFilesViewModel
import com.example.mse.ui.theme.MSETheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class EnergyFilesUiTest {
    @get:Rule val compose = createComposeRule()

    // Кожен тест — у власному порожньому каталозі, щоб не залежати від файлів, створених вручну на пристрої.
    private val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "ui_files_${System.nanoTime()}")

    @After fun cleanUp() { dir.deleteRecursively() }

    private fun show() = compose.setContent {
        MSETheme { EnergyFilesScreen(EnergyFilesViewModel(EnergyFileRepository(InternalFileStore(dir)))) }
    }

    @Test
    fun emptyStorageThenDemoDataAppearsInListAndFile() {
        show()
        compose.onNodeWithText("файл ще не створено", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Демо-дані 90 діб").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("810 записів", substring = true).fetchSemanticsNodes().isNotEmpty() }
        check(File(dir, "energy_records.csv").readText().startsWith("id,station,kind,time"))
    }

    @Test
    fun formValidationShowsErrorsForEmptyFields() {
        show()
        compose.onNodeWithText("Новий запис", useUnmergedTree = true).performClick()   // текст FAB лежить у дочірньому вузлі
        compose.onNodeWithText("Зберегти").performClick()
        compose.onAllNodesWithText("Введіть число").assertCountEquals(2)
        compose.onNodeWithText("Скасувати").performClick()
        compose.onNodeWithText("Новий запис генерації").assertDoesNotExist()
    }
}
