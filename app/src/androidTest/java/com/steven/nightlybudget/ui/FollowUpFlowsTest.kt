package com.steven.nightlybudget.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AccountKind
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Entitlements
import com.steven.nightlybudget.domain.PayoutForecast
import com.steven.nightlybudget.domain.PayoutTiming
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.domain.Shift
import com.steven.nightlybudget.domain.Tier
import com.steven.nightlybudget.ui.theme.NightlyBudgetTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Emulator smoke tests for the follow-up flows that only Compose can confirm draw and react:
 * the gated quarterly tax pack beside the free 1099-K fields for every gig app, and the per-app
 * payout forecast. The calculations behind both are covered on the JVM.
 */
class FollowUpFlowsTest {

    @get:Rule
    val compose = createComposeRule()

    private val today: LocalDate = LocalDate.of(2026, 12, 28)

    private val instacart = Account("CUSTOM_1", "Instacart", AccountKind.GIG)

    private fun state(tier: Tier = Tier.FREE) = AppState(
        settings = Settings(
            tier = tier,
            pendingEnabled = true,
            payoutDay = DayOfWeek.MONDAY,
            payoutDays = mapOf(Account.LYFT to DayOfWeek.THURSDAY),
            payoutTimings = mapOf(
                Account.UBER to PayoutTiming.WEEKLY,
                Account.LYFT to PayoutTiming.WEEKLY,
            ),
            customAccounts = listOf(instacart),
        ),
        pending = mapOf(Account.UBER to 10_000L, Account.LYFT to 20_000L),
        shifts = listOf(
            Shift(
                id = "s1",
                date = "2026-12-01",
                uberCents = 50_000L,
                gigCents = mapOf(instacart to 8_000L),
            ),
        ),
    )

    @Test
    fun taxPackCard_freeLocksQuarterlyExport_andStillChecksEveryGigApp() {
        var upgradeTaps = 0
        compose.setContent {
            NightlyBudgetTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    TaxPackCard(
                        state = state(),
                        today = today,
                        onRecordTaxPayment = {},
                        entitlements = Entitlements(tier = Tier.FREE),
                        onUpgrade = { upgradeTaps++ },
                    )
                }
            }
        }

        // The export panel shows the Pro card, not the CSV buttons.
        compose.onNodeWithText("Quarterly tax export").performScrollTo().assertExists()
        compose.onNodeWithText("See options").performScrollTo().performClick()
        assertTrue(upgradeTaps == 1)

        // The closing rows stay free, and every gig app has its own form field.
        compose.onNodeWithText("Record a tax payment").performScrollTo().assertExists()
        compose.onNodeWithText("1099-K check").performScrollTo().assertExists()
        compose.onNodeWithText("Instacart 1099-K").performScrollTo().assertExists()
        compose.onNodeWithText("Uber 1099-K").performScrollTo().assertExists()
    }

    @Test
    fun taxPackCard_proShowsQuarterlyExport() {
        compose.setContent {
            NightlyBudgetTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    TaxPackCard(
                        state = state(tier = Tier.PRO),
                        today = today,
                        onRecordTaxPayment = {},
                        entitlements = Entitlements(tier = Tier.PRO),
                        onUpgrade = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Quarterly tax pack").assertExists()
        compose.onNodeWithText("Save CSV").performScrollTo().assertExists()
        compose.onNodeWithText("See options").assertDoesNotExist()
    }

    @Test
    fun payoutForecastCard_listsEachAppOnItsOwnPayoutDay() {
        val forecast = PayoutForecast.read(state(), today)
        compose.setContent {
            NightlyBudgetTheme {
                PayoutForecastCard(forecast = forecast)
            }
        }

        compose.onNodeWithText("Uber").assertExists()
        compose.onNodeWithText("Lyft").assertExists()
        // Uber pays Monday (today), Lyft on its own Thursday. Other weekly apps share Monday,
        // so match each expected date to its own app row instead of expecting a unique node.
        compose.onNode(
            hasText("Uber") and hasAnySibling(hasText("Expected ${Dates.short(today)}")),
        ).assertExists()
        compose.onNode(
            hasText("Lyft") and
                hasAnySibling(hasText("Expected ${Dates.short(LocalDate.of(2026, 12, 31))}")),
        ).assertExists()
    }
}
