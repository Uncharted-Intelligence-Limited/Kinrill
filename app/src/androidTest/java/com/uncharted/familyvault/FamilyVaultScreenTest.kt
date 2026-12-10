package com.uncharted.familyvault

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.uncharted.familyvault.domain.FamilyAction
import com.uncharted.familyvault.domain.FamilyReceipt
import com.uncharted.familyvault.domain.SavingsEarnings
import com.uncharted.familyvault.ui.FamilyVaultScreen
import com.uncharted.familyvault.ui.theme.FamilyVaultTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigInteger

@RunWith(AndroidJUnit4::class)
class FamilyVaultScreenTest {
    @get:Rule val compose = createComposeRule()

    private val state = mutableStateOf(WalletUiState(admin = true))
    private var review: Pair<FamilyAction, Map<String, String>>? = null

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
