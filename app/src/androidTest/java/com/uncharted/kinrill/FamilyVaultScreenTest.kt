package com.uncharted.kinrill

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.uncharted.kinrill.data.MarketPrices
import com.uncharted.kinrill.data.MonthlySpending
import com.uncharted.kinrill.domain.FamilyLink
import com.uncharted.kinrill.domain.FamilyAction
import com.uncharted.kinrill.domain.FamilyReceipt
import com.uncharted.kinrill.domain.SavingsEarnings
import com.uncharted.kinrill.domain.SolHistory
import com.uncharted.kinrill.domain.SolPriceSample
import com.uncharted.kinrill.ui.FamilyVaultScreen
import com.uncharted.kinrill.ui.theme.FamilyVaultTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigInteger

@RunWith(AndroidJUnit4::class)
class FamilyVaultScreenTest {
    @get:Rule val compose = createComposeRule()

    private val state = mutableStateOf(WalletUiState(admin = true, family = "family"))
    private var review: Pair<FamilyAction, Map<String, String>>? = null

    @Test
    fun householdBudgetUsesConfirmedMonthlySpendAndTheRemainingFundingNeed() {
        val month = MonthlySpending(1_796_083_200, BigInteger.valueOf(386_500_000))
        state.value = WalletUiState(admin = true, family = "family", budget = BigInteger.valueOf(1_000_000_000),
            spending = BigInteger.valueOf(280_000_000), monthlySpending = month)
        openScreen()
        compose.onNodeWithText("386.50 USDC").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("613.50 USDC left in the plan").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("333.50 USDC still needed in Spending").performScrollTo().assertIsDisplayed()

        compose.runOnIdle {
            state.value = state.value.copy(monthlySpending = month.copy(spend = BigInteger.valueOf(1_025_000_000)))
        }
        compose.onNodeWithText("25.00 USDC over the plan").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("still needed in Spending", substring = true).assertDoesNotExist()

        compose.runOnIdle { state.value = state.value.copy(monthlySpending = null) }
        compose.onNodeWithText("Monthly spending is unavailable").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun borrowingRequiresUsablePricesAndPositiveCapacity() {
        openScreen()
        compose.onNodeWithText("SOL-backed USDC").performClick()
        compose.onNodeWithText("Borrow", substring = false).assertIsNotEnabled()

        val market = JSONObject().put("oraclePrices", JSONObject().put("SOL", 60).put("USDC", 1))
        compose.runOnIdle { state.value = state.value.copy(market = market) }
        compose.onNodeWithText("Borrow", substring = false).assertIsNotEnabled()

        compose.runOnIdle {
            state.value = state.value.copy(market = JSONObject(market.toString()).put("maxBorrow", "250000"))
        }
        compose.onNodeWithText("0.25 USDC").assertExists()
        compose.onNodeWithText("Borrow", substring = false).assertIsEnabled().performClick()
        compose.onNodeWithText("Amount in USDC").performTextInput("0.25")
        compose.onNodeWithText("Review").performClick()
        compose.runOnIdle { assertEquals(FamilyAction.Borrow to mapOf("amount" to "0.25"), review) }
    }

    @Test
    fun savingsSolFundingSelectsTheSavingsVault() {
        openScreen()
        compose.onNodeWithText("Kamino Lend", substring = false).performClick()
        compose.onNodeWithText("Add SOL for rent").performClick()
        compose.onNodeWithText("Amount in SOL").performTextInput("0.05")
        compose.onNodeWithText("Review").performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.FundSol to mapOf("amount" to "0.05", "vault" to "savings"), review)
        }
    }

    @Test
    fun memberActivityShowsTheirPaymentAndPendingReceipt() {
        state.value = WalletUiState(
            address = "wallet-a",
            family = "family",
            receipts = listOf(
                FamilyReceipt("one", "Your payment", "Confirmed", null, member = "wallet-a"),
                FamilyReceipt("two", "Another member's payment", "Confirmed", null, member = "wallet-b"),
                FamilyReceipt("three", "Your vault deposit", "Confirmed", null, feePayer = "wallet-a"),
            ),
            pendingReceipts = listOf(FamilyReceipt("four", "Submitted payment", "Awaiting confirmation", null)),
        )
        openScreen()
        compose.onNodeWithText("Activity", substring = false).performClick()
        compose.onNodeWithText("Your payment").assertExists()
        compose.onNodeWithText("Your vault deposit").assertExists()
        compose.onNodeWithText("Submitted payment").assertExists()
        compose.onNodeWithText("Another member's payment").assertDoesNotExist()
    }

    @Test
    fun scannedPaymentUsesTheConnectedAdministratorsPaymentFlow() {
        val recipient = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        state.value = WalletUiState(admin = true, family = "family", incoming = FamilyLink(FamilyLink.Kind.Pay, recipient, "1.25"))
        openScreen()
        compose.onNodeWithText("Review", substring = false).performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.DirectPay to mapOf("recipient" to recipient, "amount" to "1.25"), review)
        }
    }

    @Test
    fun devnetPaymentRejectionIsVisibleWithoutScrolling() {
        val rejection = "Devnet rejected this payment in simulation. Spending limit exceeded."
        openScreen()
        compose.runOnIdle { state.value = state.value.copy(message = rejection) }
        compose.onNodeWithText(rejection).assertIsDisplayed()
    }

    @Test
    fun earningsSharingRequiresVerifiedFundsAndStartsAnAdminProposal() {
        val earnings = SavingsEarnings(false, null, null, null, emptyList())
        state.value = WalletUiState(admin = true, family = "family", earnings = earnings)
        openScreen()
        compose.onNodeWithText("Earn", substring = false).performClick()
        compose.onNodeWithText("Share earnings").performScrollTo().assertIsNotEnabled()

        compose.runOnIdle {
            val amount = BigInteger.valueOf(250_000)
            state.value = state.value.copy(earnings = earnings.copy(complete = true, available = amount, realized = amount))
        }
        compose.onNodeWithText("Share earnings").performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithText("Review").performClick()
        compose.runOnIdle { assertEquals(FamilyAction.ShareYield to mapOf("amount" to "0.25"), review) }
    }

    @Test
    fun appliesObservedMarketDeclineToTheCreditPosition() {
        val peak = SolPriceSample(1_800_000_000_000, "100".toBigDecimal())
        val trough = SolPriceSample(1_800_003_600_000, "65".toBigDecimal())
        state.value = WalletUiState(
            family = "family",
            collateral = BigInteger("20000000000"),
            debt = BigInteger("400000000"),
            market = JSONObject().put("liquidationLtv", 0.8).put("borrowFactor", 1.25).put("borrowApy", 0.12),
            priceSnapshot = MarketPrices(mapOf("SOL" to "100".toBigDecimal(), "USDC" to "1".toBigDecimal()), trough.at, false),
            solHistory = SolHistory(listOf(peak, trough), trough.at, false, "0.35".toBigDecimal(), peak, trough),
        )
        openScreen()
        compose.onNodeWithText("SOL-backed USDC", substring = false).performClick()
        compose.onNodeWithText("$1,400.00").performScrollTo().assertExists()
        compose.onNodeWithText("Largest 30-day decline", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("$1,300.00").performScrollTo().assertExists()
        compose.onNodeWithText("Risk-adjusted LTV after shock", substring = true).assertExists()
    }

    private fun openScreen() {
        compose.setContent {
            FamilyVaultTheme {
                FamilyVaultScreen(
                    state = state.value, onConnect = {}, onDisconnect = {}, onSwitchWallet = {},
                    onRefresh = {}, onDismissMessage = {}, onBudget = {}, onScanCode = {}, onOpenCode = {},
                    onPrepare = { action, fields -> review = action to fields }, onApprove = {},
                    onCancelReview = {}, onClearIncoming = {}, onRequestApproval = {},
                    onDismissApprovals = {}, onAlerts = {},
                )
            }
        }
    }
}
