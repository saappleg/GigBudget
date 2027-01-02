package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.steven.nightlybudget.domain.Blank
import com.steven.nightlybudget.ui.theme.NightlyBudgetTheme
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

class LargeTextNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun destinationsRemainAvailableAtLargeTextSize() {
        val state = Blank.state().let { it.copy(settings = it.settings.copy(onboarded = true)) }
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 2f)) {
                NightlyBudgetTheme {
                    Box(Modifier.width(360.dp).fillMaxHeight()) {
                        BudgetApp(
                            state = state,
                            actions = NoopActions,
                            todayOverride = LocalDate.of(2027, 1, 2),
                        )
                    }
                }
            }
        }

        compose.onNodeWithContentDescription("Open navigation, Tonight").performClick()
        compose.onNodeWithText("Bills").performClick()
        compose.onNodeWithContentDescription("Open navigation, Bills").assertIsDisplayed()
    }
}
