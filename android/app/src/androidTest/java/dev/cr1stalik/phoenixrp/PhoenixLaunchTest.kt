package dev.cr1stalik.phoenixrp

import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhoenixLaunchTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainLibraryAndThemeSettingsAreReachable() {
        composeRule.onNodeWithText("PHOENIX RP").assertExists()
        composeRule.onNodeWithText("Твои истории").assertExists()

        composeRule.onNodeWithText("Оформление").performClick()
        composeRule.onNodeWithText("Оформление Phoenix RP").assertExists()
        composeRule.onNodeWithText("Светлая").assertExists()
        composeRule.onNodeWithText("Синий").assertExists()
        composeRule.onNodeWithText("Готово").performClick()

        composeRule.onNodeWithText("Герои").performClick()
        composeRule.onNodeWithText("Персонажи").assertExists()
    }
}
