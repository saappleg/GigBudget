package com.steven.nightlybudget.ui

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AccountKind
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Settings
import com.steven.nightlybudget.ui.theme.NightlyBudgetTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * The account dialogs on a real Compose surface: adding with a suggestion, renaming, removing an
 * account that still holds money, and saving an auto-transfer rule. These run on the emulator with
 * the rest of the instrumented tests; the JVM tests cover the rules behind them.
 */
class AccountDialogsTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun addAccountDialog_rejectsDuplicateName_andReturnsTidiedNameAndKind() {
        var added: Pair<String, AccountKind>? = null
        compose.setContent {
            NightlyBudgetTheme {
                AddAccountDialog(
                    existingLabels = listOf("Bank", "Chase"),
                    onDismiss = {},
                    onAdd = { label, kind ->
                        added = label to kind
                        true
                    },
                )
            }
        }
        compose.onNode(hasSetTextAction()).performTextInput("chase")
        compose.onNodeWithText("That name is already used.").assertExists()
        compose.onNodeWithText("Add").assertIsNotEnabled()

        compose.onNode(hasSetTextAction()).performTextReplacement("My Savings")
        compose.onNodeWithText("Gig app").performClick()
        compose.onNodeWithText("Add").assertIsEnabled()
        compose.onNodeWithText("Add").performClick()
        assertEquals("My Savings" to AccountKind.GIG, added)
    }

    @Test
    fun addAccountDialog_offersCommonGigAppsOnlyForGigKind() {
        var added: Pair<String, AccountKind>? = null
        compose.setContent {
            NightlyBudgetTheme {
                AddAccountDialog(
                    existingLabels = listOf("Bank"),
                    suggestions = listOf("Instacart", "Shipt"),
                    onDismiss = {},
                    onAdd = { label, kind ->
                        added = label to kind
                        true
                    },
                )
            }
        }
        compose.onNodeWithText("Instacart").assertDoesNotExist()
        compose.onNodeWithText("Gig app").performClick()
        compose.onNodeWithText("Shipt").performScrollTo().performClick()
        compose.onNodeWithText("Shipt").assertExists()
        compose.onNodeWithText("Add").performClick()
        assertEquals("Shipt" to AccountKind.GIG, added)
    }

    @Test
    fun addAccountDialog_startsFilledFromPlaidSuggestion() {
        var added: Pair<String, AccountKind>? = null
        compose.setContent {
            NightlyBudgetTheme {
                AddAccountDialog(
                    existingLabels = listOf("Bank"),
                    initialName = "Chase Checking",
                    onDismiss = {},
                    onAdd = { label, kind ->
                        added = label to kind
                        true
                    },
                )
            }
        }
        compose.onNodeWithText("Chase Checking").assertExists()
        compose.onNodeWithText("Add").performClick()
        assertEquals("Chase Checking" to AccountKind.BANK, added)
    }

    @Test
    fun renameAccountDialog_refusesDuplicate_andSavesNewName() {
        val chase = Account("CUSTOM_1", "Chase", AccountKind.BANK, false, "Chase", "1234")
        var renamed: String? = null
        compose.setContent {
            NightlyBudgetTheme {
                RenameAccountDialog(
                    account = chase,
                    existingLabels = listOf("Bank", "Chase", "Savings"),
                    onDismiss = {},
                    onRename = { label ->
                        renamed = label
                        true
                    },
                )
            }
        }
        compose.onNode(hasSetTextAction()).performTextReplacement("savings")
        compose.onNodeWithText("That name is already used.").assertExists()
        compose.onNodeWithText("Save name").assertIsNotEnabled()

        compose.onNode(hasSetTextAction()).performTextReplacement("Chase Checking")
        compose.onNodeWithText("Save name").assertIsEnabled()
        compose.onNodeWithText("Save name").performClick()
        assertEquals("Chase Checking", renamed)
    }

    @Test
    fun closeAccountDialog_movesBalanceToPickedAccount() {
        val savings = Account("CUSTOM_1", "Savings", AccountKind.BANK, false, "Chase", "1234")
        var chosen: Account? = null
        compose.setContent {
            NightlyBudgetTheme {
                CloseAccountDialog(
                    account = savings,
                    balanceCents = 2_500L,
                    destinations = listOf(Account.BANK, Account.CASH),
                    onDismiss = {},
                    onConfirm = { chosen = it },
                )
            }
        }
        compose.onNodeWithText("Remove Savings?").assertExists()
        compose.onNodeWithText("Move \$25.00 and remove").assertIsEnabled()
        compose.onNodeWithText("Cash").performClick()
        compose.onNodeWithText("Move \$25.00 and remove").performClick()
        assertEquals(Account.CASH, chosen)
    }

    @Test
    fun autoTransferDialog_picksAddedGigAppDestinationAndShare() {
        val instacart = Account("CUSTOM_1", "Instacart", AccountKind.GIG)
        var saved: Triple<Account, Account, Int>? = null
        compose.setContent {
            NightlyBudgetTheme {
                AutoTransferDialog(
                    accounts = Account.BUILT_INS + instacart,
                    rule = null,
                    onDismiss = {},
                    onSave = { from, to, percent ->
                        saved = Triple(from, to, percent)
                        true
                    },
                )
            }
        }
        // Instacart starts as both a source choice and a destination; the source row comes first.
        compose.onAllNodesWithText("Instacart")[0].performScrollTo().performClick()
        compose.onNodeWithText("Bank").performScrollTo().performClick()
        compose.onNodeWithText("25%").performScrollTo().performClick()
        compose.onNodeWithText("Save rule").performClick()
        assertEquals(Triple(instacart, Account.BANK, 25), saved)
    }

    @Test
    fun repaymentDialog_defaultsToWithheldFromPendingPayout() {
        val state = AppState(
            balances = mapOf(Account.UBER to 25_000L, Account.BANK to 5_000L),
            pending = mapOf(Account.UBER to 20_000L),
            backupBalanceOwed = mapOf(Account.UBER to 5_000L),
            settings = Settings(backupBalanceLimits = mapOf(Account.UBER to 5_000L)),
        )
        var outcome: Triple<Account?, Long, Boolean>? = null
        compose.setContent {
            NightlyBudgetTheme {
                BackupRepaymentDialog(
                    state = state,
                    platform = Account.UBER,
                    onDismiss = {},
                    onSubmit = { paidFrom, cents, withheld ->
                        outcome = Triple(paidFrom, cents, withheld)
                    },
                )
            }
        }
        compose.onNodeWithText("Withheld from the Uber payout").assertIsOn()
        compose.onNodeWithText("Already reflected in Money").assertDoesNotExist()
        compose.onNodeWithText("Repayment · up to \$50.00").assertExists()
        compose.onNode(hasSetTextAction()).performTextInput("50")
        compose.onNodeWithText("Record repayment").performClick()
        assertEquals(Triple(null, 5_000L, true), outcome)
    }

    @Test
    fun advanceDialog_depositsToPlatformAndRecordsTheAdvance() {
        val state = AppState(
            balances = mapOf(Account.UBER to 2_000L),
            settings = Settings(backupBalanceLimits = mapOf(Account.UBER to 10_000L)),
        )
        var outcome: Pair<Account?, Long>? = null
        compose.setContent {
            NightlyBudgetTheme {
                BackupAdvanceDialog(
                    state = state,
                    platform = Account.UBER,
                    onDismiss = {},
                    onSubmit = { depositedTo, cents -> outcome = depositedTo to cents },
                )
            }
        }
        compose.onNodeWithText("No, add the cash and record the debt").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("50")
        compose.onNodeWithText("Record advance").performClick()
        assertEquals(Account.UBER to 5_000L, outcome)
    }
}
