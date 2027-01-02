package com.steven.nightlybudget.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.SettingsSearch
import com.steven.nightlybudget.ui.theme.NightlyBudgetTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SettingsNavigationFlowTest {
    @get:Rule val compose = createComposeRule()

    @Test fun proRequestIsConsumedAndCanBeOpenedAgain() {
        var request by mutableIntStateOf(1)
        var handled = 0
        compose.setContent {
            NightlyBudgetTheme {
                SettingsScreen(AppState(), NoopActions, {}, optionsRequest = request,
                    onOptionsRequestHandled = { handled++; request = 0 })
            }
        }
        compose.onNodeWithTag("settings-control-options").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, handled) }
        compose.onNode(hasScrollAction()).performScrollToIndex(0)
        compose.onNodeWithText("All settings").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Gig Budget Pro"))
        compose.onNodeWithText("Gig Budget Pro").performClick()
        compose.onNodeWithTag("settings-control-options").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, handled) }
    }

    @Test fun everySearchResultOpensItsControl() {
        compose.setContent {
            NightlyBudgetTheme { SettingsScreen(AppState(), NoopActions, {}) }
        }
        for (result in SettingsSearch.all()) {
            compose.onNode(hasScrollAction()).performScrollToIndex(0)
            compose.onNodeWithTag("settings-search").performTextReplacement(result.title)
            compose.onNodeWithTag("settings-result-${result.title}").performScrollTo().performClick()
            compose.onNodeWithTag("settings-control-${result.itemKey}").assertIsDisplayed()
        }
    }
}
