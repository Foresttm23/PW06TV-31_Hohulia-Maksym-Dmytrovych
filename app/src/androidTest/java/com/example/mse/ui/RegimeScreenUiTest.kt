package com.example.mse.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.mse.data.remote.LevelSource
import com.example.mse.data.remote.LevelSourceException
import com.example.mse.data.remote.LevelsDto
import com.example.mse.logic.RegimeField
import com.example.mse.ui.screens.task25.RegimeCheckScreen
import com.example.mse.ui.screens.task25.RegimeTags
import com.example.mse.ui.screens.task25.RegimeViewModel
import com.example.mse.ui.theme.MSETheme
import kotlinx.coroutines.delay
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Mocked SCADA: відповідь із затримкою, щоб UI-тест бачив проміжний стан завантаження.
private class FakeLevels(private val fail: Boolean = false) : LevelSource {
    override suspend fun current(unit: String): LevelsDto {
        delay(600)
        if (fail) throw LevelSourceException("SCADA відповіла 503 — спробуйте ще раз")
        return LevelsDto(unit, 81.25, 63.5, 640.0, 0)
    }
}

@RunWith(AndroidJUnit4::class)
class RegimeScreenUiTest {
    @get:Rule val compose = createComposeRule()

    private fun show(source: LevelSource = FakeLevels()) = compose.setContent { MSETheme { RegimeCheckScreen(RegimeViewModel(source)) } }

    @Test
    fun invalidInputShowsErrorsAndStaysOnForm() {
        show()
        compose.onNodeWithTag(RegimeTags.field(RegimeField.FLOW)).performTextReplacement("900")
        compose.onNodeWithTag(RegimeTags.field(RegimeField.DOWNSTREAM)).performTextReplacement("85")
        compose.onNodeWithTag(RegimeTags.CALCULATE).performClick()
        compose.onNodeWithText("Більше пропускної здатності 800 м³/с").assertIsDisplayed()
        compose.onNodeWithText("НБ має бути нижче ВБ").assertIsDisplayed()
        compose.onNodeWithTag(RegimeTags.POWER).assertDoesNotExist()
    }

    @Test
    fun validInputNavigatesToResultAndBack() {
        show()
        compose.onNodeWithTag(RegimeTags.field(RegimeField.UPSTREAM)).performTextReplacement("80,6")
        compose.onNodeWithTag(RegimeTags.field(RegimeField.DOWNSTREAM)).performTextReplacement("63.6")
        compose.onNodeWithTag(RegimeTags.field(RegimeField.FLOW)).performTextReplacement("790")
        compose.onNodeWithTag(RegimeTags.field(RegimeField.EFFICIENCY)).performTextReplacement("0.9")
        compose.onNodeWithTag(RegimeTags.CALCULATE).performClick()
        compose.onNodeWithTag(RegimeTags.POWER).assertTextContains("118.6 МВт")
        compose.onNodeWithTag(RegimeTags.REGIME, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Оптимальний режим").assertIsDisplayed()
        compose.onNodeWithTag(RegimeTags.BACK).performClick()
        compose.onNodeWithTag(RegimeTags.CALCULATE).assertIsDisplayed()
    }

    @Test
    fun scadaLoadShowsProgressThenFillsFields() {
        show()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(RegimeTags.SCADA).performClick()
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithTag(RegimeTags.LOADING).assertExists()
        compose.mainClock.autoAdvance = true
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(RegimeTags.LOADING).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag(RegimeTags.field(RegimeField.UPSTREAM)).assertTextContains("81.25")
        compose.onNodeWithTag(RegimeTags.CALCULATE).performClick()
        compose.onNodeWithText("Рівень ВБ вище НПР — збільшити скид").assertIsDisplayed()
    }

    @Test
    fun scadaFailureIsReportedWithoutLosingInput() {
        show(FakeLevels(fail = true))
        compose.onNodeWithTag(RegimeTags.SCADA).performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(RegimeTags.LOAD_ERROR).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(RegimeTags.LOAD_ERROR).assertTextContains("503", substring = true)
        compose.onNodeWithTag(RegimeTags.field(RegimeField.UPSTREAM)).assertTextContains("80.6")
    }
}
