package com.uncharted.kinrill

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.uncharted.kinrill.data.MarketPrices
import com.uncharted.kinrill.data.LiquiditySource
import com.uncharted.kinrill.data.MonthlySpending
import com.uncharted.kinrill.data.ReserveLiquidity
import com.uncharted.kinrill.data.ReservePool
import com.uncharted.kinrill.data.WalletFunds
import com.uncharted.kinrill.domain.AllowancePaymentFailure
import com.uncharted.kinrill.data.SavedFamily
import com.uncharted.kinrill.domain.FamilyLink
import com.uncharted.kinrill.domain.FamilyAlertPage
import com.uncharted.kinrill.domain.FamilyAction
import com.uncharted.kinrill.domain.FamilyProposal
import com.uncharted.kinrill.domain.ReceiptAsset
import com.uncharted.kinrill.domain.SettlementContribution
import com.uncharted.kinrill.domain.SettlementContributions
import com.uncharted.kinrill.domain.FamilyReceipt
import com.uncharted.kinrill.domain.DevnetUsdcMint
import com.uncharted.kinrill.domain.IncomingLink
import com.uncharted.kinrill.domain.PaymentApproval
import com.uncharted.kinrill.domain.PaymentRequestPhase
import com.uncharted.kinrill.domain.PaymentRequestStatus
import com.uncharted.kinrill.domain.ReceivedPaymentRequest
import com.uncharted.kinrill.domain.SentPaymentCheck
import com.uncharted.kinrill.domain.SentPaymentRequest
import com.uncharted.kinrill.domain.SavingsEarnings
import com.uncharted.kinrill.domain.SolHistory
import com.uncharted.kinrill.domain.SolPriceSample
import com.uncharted.kinrill.domain.SpendingLimit
import com.uncharted.kinrill.domain.SpendingPeriod
import com.uncharted.kinrill.domain.TransactionReview
import com.uncharted.kinrill.ui.FamilyVaultScreen
import com.uncharted.kinrill.ui.theme.FamilyVaultTheme
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigInteger

@RunWith(AndroidJUnit4::class)
class FamilyVaultScreenTest {
    @get:Rule val compose = createComposeRule()

    private val state = mutableStateOf(WalletUiState(admin = true, family = "family"))
    private var review: Pair<FamilyAction, Map<String, String>>? = null
    private var olderActivityLoads = 0
    private var paymentRequest: Map<String, String>? = null
    private var scanRequested = false
    private var familySelection: String? = null
    private var familyRename: String? = null
    private var archiveRequested = false
    private var liquidityRefreshes = 0
    private var walletBalanceRefreshes = 0
    private var budgetRequest: Pair<String, Long>? = null
    private var earningsSplitRequest: Pair<Int?, Long>? = null
    private var nextRequestPhase = PaymentRequestPhase.Waiting
    private var withdrawnRequest: String? = null
    private var declinedRequest: String? = null
    private var sharedRequest: String? = null
    private var inboxActions = 0

    @Test
    fun narrowScreenAtLargeFontKeepsTheWalletAndAllPagesReachable() {
        state.value = state.value.copy(address = "DcZ27rcLV2VfNGkFtKCMRANA3Th36P6yGaZbY7R93syK", spending = 60_000_000.toBigInteger())
        openScreen(DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 700.dp)) then DeviceConfigurationOverride.FontScale(2f))
        compose.onNodeWithText("Kinrill").assertIsDisplayed()
        compose.onNodeWithText("Wallet").assertIsEnabled()
        compose.onNodeWithText("60.00 USDC").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Navigate").performClick()
        compose.onNodeWithText("Activity").performScrollTo().performClick()
        compose.onNodeWithText("Receipts on Solana Devnet").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun expandedScreenAtLargeFontKeepsTheNavigationBesideTheContent() {
        openScreen(DeviceConfigurationOverride.ForcedSize(DpSize(900.dp, 700.dp)) then DeviceConfigurationOverride.FontScale(2f))

        val activity = compose.onNode(hasText("Activity") and hasClickAction()).assertIsDisplayed()
        val appTitle = compose.onNodeWithText("Kinrill").assertIsDisplayed()
        assertTrue(activity.getUnclippedBoundsInRoot().right < appTitle.getUnclippedBoundsInRoot().left)
        activity.performClick().assertIsSelected()
        compose.onNodeWithText("Receipts on Solana Devnet").assertIsDisplayed()
        compose.onNodeWithText("Wallet").assertIsEnabled()
    }

    @Test
    fun mediumTabletKeepsNavigationBesideTheContent() {
        openScreen(DeviceConfigurationOverride.ForcedSize(DpSize(700.dp, 500.dp)))

        val activity = compose.onNode(hasText("Activity") and hasClickAction()).assertIsDisplayed()
        val appTitle = compose.onNodeWithText("Kinrill").assertIsDisplayed()
        assertTrue(activity.getUnclippedBoundsInRoot().right < appTitle.getUnclippedBoundsInRoot().left)
        activity.performClick().assertIsSelected()
        compose.onNodeWithText("Receipts on Solana Devnet").assertIsDisplayed()
    }

    @Test
    fun transactionReviewShowsTheSimulatedWalletChangeSeparatelyFromTheNetworkFee() {
        val payment = TransactionReview(FamilyAction.Pay, "member", "family", "", 5_000.toBigInteger(),
            "Pay 1.00 USDC", 0, null, 1, feePayerLamportChange = (-2_044_280).toBigInteger())
        state.value = WalletUiState(address = "member", family = "family", review = payment)
        openScreen()

        compose.onNodeWithText("Network fee 0.000005 SOL").assertIsDisplayed()
        compose.onNodeWithText("Estimated wallet debit 0.00204428 SOL").assertIsDisplayed()
        compose.onNodeWithText("Sign with wallet").assertIsEnabled()

        compose.runOnIdle { state.value = state.value.copy(review = payment.copy(feePayerLamportChange = 2_034_280.toBigInteger())) }
        compose.onNodeWithText("Estimated wallet credit 0.00203428 SOL").assertIsDisplayed()

        compose.runOnIdle { state.value = state.value.copy(review = payment.copy(feePayerLamportChange = null)) }
        compose.onNodeWithText("Account rent and program fees may also apply.").assertIsDisplayed()
        compose.onNodeWithText("Sign with wallet").assertIsEnabled()
    }

    @Test
    fun longPaymentReviewKeepsTheFeePayerAndBothActionsReachable() {
        val member = "4yDrrpMKLd6FGErY3k4TB5m3JAk5FCBGJ3kptm4TAmnj"
        val family = "82jJLZirPEqVoJBxC2iJmSQHaYmKjDws62afukYLd9Ez"
        val recipient = "ETs955ed5AFCsBRmbQ8dKdTE9csdmBJkuJYxpqyc3rdh"
        val payment = TransactionReview(FamilyAction.Pay, member, family, "", 5_000.toBigInteger(),
            "Pay from allowance\nAmount: 2.50 USDC\nRecipient: $recipient", 0, null, 1)
        state.value = WalletUiState(address = member, family = family, review = payment)
        openScreen()

        compose.onNodeWithText("Recipient: $recipient", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Fee payer $member").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Network fee 0.000005 SOL").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("Sign with wallet").assertIsDisplayed().assertIsEnabled()
    }

    @Test
    fun proposalApprovalUsesTheReviewedSnapshotAndRequiresCompleteDetails() {
        val reviewHash = "a1".repeat(32)
        val proposal = FamilyProposal("7", "Active", setOf("first-admin"),
            "Set spending allowance from Spending vault\n0.75 USDC · Every 7 days", reviewHash = reviewHash)
        state.value = state.value.copy(address = "second-admin", proposals = listOf(proposal), approvalThreshold = 2)
        openScreen()
        compose.onNodeWithText("Review pending proposals").performClick()
        compose.onNodeWithText("0.75 USDC · Every 7 days", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Review approval").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.Approve to mapOf("index" to "7", "reviewHash" to reviewHash), review)
            state.value = state.value.copy(proposals = listOf(proposal.copy(reviewHash = null)))
        }
        compose.onNodeWithText("Review approval").assertDoesNotExist()
        compose.onNodeWithText("Review rejection").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(proposals = listOf(proposal.copy(rejected = setOf("second-admin")))) }
        compose.onNodeWithText("You voted to reject").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Review rejection").assertDoesNotExist()
        compose.onNodeWithText("Review approval").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(proposals = listOf(proposal.copy(status = "Approved", reviewHash = null))) }
        compose.onNodeWithText("Review execution").assertDoesNotExist()
        compose.onNodeWithText("Review cancellation").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun activityAndReceiptUseSolAndShowExactCollateralAmounts() {
        val signature = "4".repeat(87)
        val receipt = FamilyReceipt(signature, "Released SOL collateral", "Confirmed", 15_001_234.toBigInteger(), asset = ReceiptAsset.SOL)
        state.value = state.value.copy(receipts = listOf(receipt))
        openScreen()
        compose.onNodeWithText("Activity", substring = false).performClick()
        compose.onNodeWithText("Confirmed · 0.015001234 SOL").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Released SOL collateral").performScrollTo().performClick()
        compose.onNodeWithText("0.015001234 SOL").assertIsDisplayed()
        compose.onNodeWithText(signature).assertExists()
        compose.onNodeWithText("Share receipt").assertDoesNotExist()
    }

    @Test
    fun loadsOlderReceiptsAndShowsOverlappingSignaturesOnce() {
        state.value = state.value.copy(activityCursor = "next", receipts = listOf(
            FamilyReceipt("latest", "Recent payment", "Confirmed", null, timestampSeconds = 2),
        ))
        openScreen()
        compose.onNodeWithText("Activity", substring = false).performClick()
        compose.onNodeWithText("Load older activity").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, olderActivityLoads) }
        compose.onNodeWithText("Older payment").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Recent payment").assertCountEquals(1)
        compose.onNodeWithText("Load older activity").assertDoesNotExist()
    }

    @Test
    fun administratorCanReviewAnExactDepositForTheAllowanceShortfall() {
        val grant = SpendingLimit("shared", "member", emptySet(), 30_000_000.toBigInteger(), 15_123_456.toBigInteger(),
            SpendingPeriod.OneTime, 100)
        state.value = state.value.copy(address = "admin", spending = 10_000_000.toBigInteger(),
            limits = listOf(grant, grant.copy(member = "other-member")))
        openScreen()
        compose.onNodeWithText("Family", substring = false).performClick()
        compose.onNodeWithText("10.00 of 15.123456 USDC funded").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("5.123456 USDC needed").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Fund shortfall").performScrollTo().performClick()
        compose.onNodeWithText("Add USDC to Spending").assertIsDisplayed()
        compose.onNodeWithText("Review", substring = false).performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.Fund to mapOf("amount" to "5.123456", "vault" to "spending"), review)
            state.value = state.value.copy(address = "member", admin = false, spending = null, limits = listOf(grant))
        }
        compose.onNodeWithText("Allowance funding").assertDoesNotExist()
    }

    @Test
    fun sharedInboxShowsDeliveredRequestsWithoutOpeningAQRCode() {
        val approval = PaymentApproval("family", "member", "recipient", 12_500_000.toBigInteger(), sharedWithAdmins = true)
        state.value = state.value.copy(address = "admin", spending = 20_000_000.toBigInteger())
        openScreen()
        compose.onNodeWithText("Family", substring = false).performClick()
        compose.onNodeWithText("Open shared inbox").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, inboxActions)
            state.value = state.value.copy(paymentInboxEnabled = true, paymentRequests = listOf(ReceivedPaymentRequest(approval.id(), approval)))
        }
        compose.onNodeWithText("Refresh requests").assertExists()
        compose.onNodeWithText("12.50 USDC ·", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Requested family payment").assertIsDisplayed()
        compose.onNodeWithText("Review payment").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(FamilyAction.DirectPay to mapOf("approvalId" to approval.id()), review) }
    }

    @Test
    fun administratorCanFilterActivityIncludingAContributionByWallet() {
        val owner = "owner"
        val member = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        val former = "7u3HeHxYDLhnCoErrtycNokbQYbWGzLs6JSDqGAv5PfF"
        val limit = SpendingLimit("limit", member, emptySet(), 15_000_000.toBigInteger(),
            10_000_000.toBigInteger(), SpendingPeriod.Month, 1_800_000_000)
        state.value = state.value.copy(address = owner, limits = listOf(limit), receipts = listOf(
            FamilyReceipt("request-signature", "Approved payment request", "Confirmed", -5_000_000.toBigInteger(), member),
            FamilyReceipt("allowance-signature", "Allowance payment", "Confirmed", -2_000_000.toBigInteger(), former),
            FamilyReceipt("contribution", "Credit vault funded", "Confirmed", 3_000_000.toBigInteger(), contributor = member),
            FamilyReceipt("fund-signature", "Spending vault funded", "Confirmed", 20_000_000.toBigInteger(), feePayer = owner),
        ))
        openScreen()
        compose.onNodeWithText("Activity", substring = false).performClick()
        compose.onNodeWithText("${member.take(5)}…${member.takeLast(4)}").performClick()
        compose.onNodeWithText("Approved payment request").assertIsDisplayed()
        compose.onNodeWithText("Allowance payment").assertDoesNotExist()
        compose.onNodeWithText("Spending vault funded").assertDoesNotExist()
        compose.onNodeWithText("Credit vault funded").performScrollTo().performClick()
        compose.onNodeWithText("Contributing wallet").assertIsDisplayed()
        compose.onNodeWithText(member).assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()

        compose.onNodeWithText("${former.take(5)}…${former.takeLast(4)}").performClick()
        compose.onNodeWithText("Allowance payment").assertIsDisplayed()
        compose.onNodeWithText("Approved payment request").assertDoesNotExist()
        compose.onNodeWithText("Credit vault funded").assertDoesNotExist()
        compose.onNodeWithText("All activity").performClick()
        compose.onNodeWithText("Spending vault funded").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun administratorCanTraceOneAllowanceAcrossPaymentAndRevocation() {
        val member = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        val allowance = "2UXuPqCFrAz2YNVTEEeiYid7qVvV7qow7QSWdzWByMXC"
        val otherAllowance = "7u3HeHxYDLhnCoErrtycNokbQYbWGzLs6JSDqGAv5PfF"
        val grant = SpendingLimit(allowance, member, emptySet(), 5_000_000.toBigInteger(),
            5_000_000.toBigInteger(), SpendingPeriod.Month, 100)
        state.value = state.value.copy(address = "admin", limits = listOf(grant), receipts = listOf(
            FamilyReceipt("first-payment", "Payment from this allowance", "Confirmed", -2_000_000.toBigInteger(), member, allowance = allowance),
            FamilyReceipt("other-payment", "Payment from another allowance", "Confirmed", -3_000_000.toBigInteger(), member, allowance = otherAllowance),
            FamilyReceipt("revocation", "Spending allowances revoked", "Confirmed", amount = null, allowances = listOf(allowance, otherAllowance)),
        ))
        openScreen()
        compose.onNodeWithText("Family", substring = false).performClick()
        compose.onNodeWithText("View allowance activity").performScrollTo().performClick()
        compose.onNodeWithText("Payment from this allowance").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Spending allowances revoked").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Payment from another allowance").assertDoesNotExist()
        compose.onNodeWithText("Payment from this allowance").performScrollTo().performClick()
        compose.onNodeWithText("Spending allowance account").assertIsDisplayed()
        compose.onNodeWithText(allowance).assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("All activity").performScrollTo().performClick()
        compose.onNodeWithText("Payment from another allowance").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun memberCanShareTheOriginalRequestAndDistinguishApprovalFromPayment() {
        val member = "member"
        val recipient = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        val sent = SentPaymentRequest("request", PaymentApproval("family", member, recipient, 12_500_000.toBigInteger()))
        state.value = WalletUiState(address = member, family = "family", sentPaymentRequests = listOf(sent))
        openScreen()
        compose.onNodeWithText("Sent requests · 1").performScrollTo().performClick()
        compose.onNodeWithText("12.50 USDC").performScrollTo().performClick()
        compose.onNodeWithText("Waiting for a proposal").assertIsDisplayed()
        compose.onNodeWithText("Share original request").performClick()
        compose.runOnIdle { assertEquals(sent.id, sharedRequest) }

        compose.onNodeWithText("12.50 USDC").performClick()
        compose.runOnIdle { nextRequestPhase = PaymentRequestPhase.Approved }
        compose.onNodeWithText("Refresh status").performClick()
        compose.onNodeWithText("Approved · awaiting payment").assertIsDisplayed()
        compose.onNodeWithText("Payment confirmed on Devnet").assertDoesNotExist()
        compose.onNodeWithText("Share original request").assertDoesNotExist()
        compose.onNodeWithText("Withdraw request").assertDoesNotExist()
        compose.runOnIdle { nextRequestPhase = PaymentRequestPhase.Paid }
        compose.onNodeWithText("Refresh status").performClick()
        compose.onNodeWithText("Payment confirmed on Devnet").assertIsDisplayed()
    }

    @Test
    fun administratorCanConfirmDeclineAndTheSenderSeesTheClosedRequest() {
        val approval = PaymentApproval("family", "member", "recipient", 2_500_000.toBigInteger(), sharedWithAdmins = true)
        val entry = ReceivedPaymentRequest(approval.id(), approval)
        state.value = state.value.copy(address = "administrator", spending = 20_000_000.toBigInteger(),
            paymentRequests = listOf(entry), paymentInboxEnabled = true)
        openScreen()

        compose.onNodeWithText("Family", substring = false).performClick()
        compose.onNodeWithText("2.50 USDC ·", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Decline request").performScrollTo().performClick()
        compose.onNodeWithText("Keep request").performClick()
        compose.runOnIdle { assertEquals(null, declinedRequest) }
        compose.onNodeWithText("Decline request").performScrollTo().performClick()
        compose.onNodeWithText("Sign decline").performClick()
        compose.runOnIdle { assertEquals(entry.id, declinedRequest) }
        compose.onNodeWithText("No payment requests are waiting.").performScrollTo().assertIsDisplayed()

        compose.runOnIdle {
            nextRequestPhase = PaymentRequestPhase.Declined
            state.value = WalletUiState(address = approval.requester, family = approval.family,
                sentPaymentRequests = listOf(SentPaymentRequest(entry.id, approval, inboxDelivered = true)))
        }
        compose.onNodeWithText("Home", substring = false).performClick()
        compose.onNodeWithText("Sent requests · 1").performScrollTo().performClick()
        compose.onNodeWithText("2.50 USDC").performScrollTo().performClick()
        compose.onNodeWithText("Declined by a family administrator").assertIsDisplayed()
        compose.onNodeWithText("Share original request").assertDoesNotExist()
        compose.onNodeWithText("Withdraw request").assertDoesNotExist()
    }

    @Test
    fun memberConfirmsWithdrawalAndSeesTheRequestClosed() {
        val request = SentPaymentRequest("request", PaymentApproval("family", "member",
            "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr", 12_500_000.toBigInteger(), sharedWithAdmins = true))
        state.value = WalletUiState(address = "member", family = "family", sentPaymentRequests = listOf(request))
        openScreen()
        compose.onNodeWithText("Sent requests · 1").performScrollTo().performClick()
        compose.onNodeWithText("12.50 USDC").performScrollTo().performClick()
        compose.onNodeWithText("Withdraw request").performScrollTo().performClick()
        compose.onNodeWithText("Withdraw payment request?").assertIsDisplayed()
        compose.onNodeWithText("Keep request").performClick()
        compose.runOnIdle { assertEquals(null, withdrawnRequest) }
        compose.onNodeWithText("Withdraw request").performScrollTo().performClick()
        compose.onNodeWithText("Sign withdrawal").performClick()
        compose.runOnIdle { assertEquals(request.id, withdrawnRequest) }
        compose.onNodeWithText("Request withdrawn").assertIsDisplayed()
        compose.onNodeWithText("Share original request").assertDoesNotExist()
        compose.onNodeWithText("Retry inbox delivery").assertDoesNotExist()
    }

    @Test
    fun alertsOpenCreditBudgetFamilyRequestsOrProposals() {
        state.value = state.value.copy(address = "administrator", alertPage = FamilyAlertPage.Credit)
        openScreen()
        compose.onNodeWithText("SOL-backed USDC borrowing").assertIsDisplayed()
        compose.runOnIdle { assertEquals(null, state.value.alertPage) }
        compose.runOnIdle { state.value = state.value.copy(alertPage = FamilyAlertPage.Budget) }
        compose.onNodeWithText("Household budget").assertIsDisplayed()
        compose.onNodeWithText("Monthly plan").assertIsDisplayed()
        compose.runOnIdle { assertEquals(null, state.value.alertPage) }
        compose.runOnIdle { state.value = state.value.copy(alertPage = FamilyAlertPage.PaymentRequests) }
        compose.onNodeWithText("Payment requests", substring = false).assertIsDisplayed()
        compose.onNodeWithText("Open shared inbox").assertIsDisplayed()
        compose.runOnIdle { assertEquals(null, state.value.alertPage) }
        compose.onNodeWithText("Credit", substring = false).performClick()
        compose.runOnIdle {
            state.value = state.value.copy(alertPage = FamilyAlertPage.Proposals,
                proposals = listOf(FamilyProposal("7", "Active", setOf("co-administrator"), "Transfer 0.50 USDC")))
        }
        compose.onNodeWithText("Pending proposals").assertIsDisplayed()
        compose.onNodeWithText("Transfer 0.50 USDC").assertIsDisplayed()
        compose.runOnIdle { assertEquals(null, state.value.alertPage) }
        compose.runOnIdle {
            state.value = state.value.copy(pendingLink = PendingLinkUi(
                "Family alert", "Switch to a current administrator wallet.", retryable = true,
            ))
        }
        compose.onNodeWithText("Switch to a current administrator wallet.").assertIsDisplayed()
    }

    @Test
    fun walletSetupGuideKeepsThePendingInvitationAfterClosing() {
        state.value = WalletUiState(walletSetupRequired = true, pendingLink = PendingLinkUi(
            "Family invitation", "Connect a wallet to continue.", connecting = true,
        ))
        openScreen()
        compose.onNodeWithText("Set up a Devnet wallet").assertIsDisplayed()
        compose.onNodeWithText("Wallet setup guide").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Set up a Devnet wallet").assertDoesNotExist()
        compose.onNodeWithText("Family invitation").assertIsDisplayed()
    }

    @Test
    fun memberCanShowTheirWalletFromAnInviteWithoutStartingATransaction() {
        val member = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        val family = "2z8RWK6y8K2HHa7Foa8EvasnuyMMcXzRmpxyeaxxFBDX"
        state.value = WalletUiState(address = member, pendingLink = PendingLinkUi(
            "Family invitation", "Share your wallet with the family administrator.", retryable = true,
            memberReply = FamilyLink(FamilyLink.Kind.Member, member, targetFamily = family),
        ))
        openScreen()

        compose.onNodeWithText("Show wallet code").performClick()
        compose.onNodeWithContentDescription("Wallet for family invitation").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Try again").assertIsDisplayed()
        compose.runOnIdle { assertEquals(null, review) }
    }

    @Test
    fun invitationReplyKeepsTheWalletAndFamilyInTheAllowanceDraft() {
        val member = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        val family = "2z8RWK6y8K2HHa7Foa8EvasnuyMMcXzRmpxyeaxxFBDX"
        val recipient = "11111111111111111111111111111111"
        state.value = WalletUiState(admin = true, family = family, incoming =
            FamilyLink(FamilyLink.Kind.Member, member, targetFamily = family))
        openScreen()

        compose.onNodeWithText("Family vault 2z8RW…FBDX").assertIsDisplayed()
        compose.onNodeWithText(member).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
        compose.onNodeWithText("Approved recipient wallets").performTextInput(recipient)
        compose.onNodeWithText("Amount in USDC").performScrollTo().performTextInput("8.50")
        compose.onNodeWithText("Review").performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.Limit to mapOf(
                "member" to member, "family" to family, "recipients" to recipient, "period" to "Month", "amount" to "8.50",
            ), review)
        }
    }

    @Test
    fun budgetEditorKeepsTheRevisionTheAdministratorOpened() {
        state.value = state.value.copy(address = "administrator", budgetRevision = 5)
        openScreen()
        compose.onNodeWithText("Shared monthly plan").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Edit budget").performScrollTo().performClick()
        compose.onNodeWithText("Budget in USDC").performTextReplacement("425.50")
        compose.runOnIdle { state.value = state.value.copy(budgetRevision = 6) }
        compose.onNodeWithText("Sign and save").performClick()
        compose.runOnIdle { assertEquals("425.50" to 5L, budgetRequest) }
    }

    @Test
    fun jointAdministratorsReviewRemovalAndThresholdChangesSeparately() {
        val owner = "7u3HeHxYDLhnCoErrtycNokbQYbWGzLs6JSDqGAv5PfF"
        val coAdmin = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        state.value = state.value.copy(address = owner, administrators = listOf(owner, coAdmin), approvalThreshold = 2)
        openScreen()
        compose.onNodeWithText("Family", substring = false).performClick()
        compose.onNodeWithText("Manage administrators").performScrollTo().performClick()
        compose.onNodeWithText("Current approvals required").assertIsDisplayed()
        compose.onNodeWithText("Remove ${coAdmin.take(5)}…${coAdmin.takeLast(4)}").performScrollTo().performClick()
        compose.onNodeWithText("After removal · 1", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Review removal").performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.RemoveAdministrator to mapOf("member" to coAdmin, "currentThreshold" to "2", "newThreshold" to "1"), review)
        }
        compose.onNodeWithText("Manage administrators").performScrollTo().performClick()
        compose.onNodeWithText("Review approval change").assertIsNotEnabled()
        compose.onNodeWithText("New required approvals").performScrollTo().performTextReplacement("3")
        compose.onNodeWithText("Review approval change").assertIsNotEnabled()
        compose.onNodeWithText("New required approvals").performTextReplacement("1")
        compose.onNodeWithText("Review approval change").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.SetApprovalThreshold to mapOf("currentThreshold" to "2", "newThreshold" to "1"), review)
        }
    }

    @Test
    fun settlementSplitsExactUsdcUnitsAndSubmitsBothRecipientsForReview() {
        val first = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        val second = "7u3HeHxYDLhnCoErrtycNokbQYbWGzLs6JSDqGAv5PfF"
        state.value = state.value.copy(address = "wallet", spending = BigInteger.valueOf(50_000_001))
        openScreen()
        compose.onNodeWithText("Family", substring = false).performClick()
        compose.onNodeWithText("Settle balance").performScrollTo().performClick()
        compose.onNodeWithText("Recipient 1 wallet").performScrollTo().performTextInput(first)
        compose.onNodeWithText("Recipient 2 wallet").performScrollTo().performTextInput(second)
        compose.onNodeWithText("Split balance evenly").performScrollTo().performClick()
        compose.onNodeWithText("Review settlement").assertIsEnabled().performClick()
        compose.runOnIdle {
            val (action, fields) = requireNotNull(review)
            assertEquals(FamilyAction.Settle, action)
            val payments = JSONArray(fields.getValue("settlement"))
            assertEquals(2, payments.length())
            assertEquals(first, payments.getJSONObject(0).getString("recipient"))
            assertEquals("25.000001", payments.getJSONObject(0).getString("amount"))
            assertEquals(second, payments.getJSONObject(1).getString("recipient"))
            assertEquals("25.000000", payments.getJSONObject(1).getString("amount"))
        }
    }

    @Test
    fun settlementPrefillsVerifiedContributorsAndAllocatesEveryUsdcBaseUnit() {
        val first = "7u3HeHxYDLhnCoErrtycNokbQYbWGzLs6JSDqGAv5PfF"
        val second = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        state.value = state.value.copy(address = first, spending = 50_000_001.toBigInteger(),
            settlementContributions = SettlementContributions(true, listOf(
                SettlementContribution(first, 90_000_000.toBigInteger()), SettlementContribution(second, 30_000_000.toBigInteger()),
            )))
        openScreen()
        compose.onNodeWithText("Family", substring = false).performClick()
        compose.onNodeWithText("Settle balance").performScrollTo().performClick()
        compose.onNodeWithText("Direct USDC contributions").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Split by contributions").performScrollTo().performClick()
        compose.onNodeWithText("37.500001").assertExists()
        compose.onNodeWithText("12.5", substring = false).assertExists()
        compose.onNodeWithText("Review settlement").performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.Settle, review?.first)
            val payments = org.json.JSONArray(review?.second?.getValue("settlement"))
            assertEquals(listOf(first to "37.500001", second to "12.500000"), List(payments.length()) { index ->
                payments.getJSONObject(index).let { it.getString("recipient") to it.getString("amount") }
            })
        }
    }

    @Test
    fun archiveRequiresConfirmationAndSolWithdrawalUsesTheSelectedVault() {
        val destination = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        state.value = state.value.copy(address = "wallet", liquidSol = BigInteger.valueOf(8_000_001), savingsSol = BigInteger.ZERO,
            creditSol = BigInteger.valueOf(3_000_001), savedFamilies = listOf(SavedFamily("family", "Trip")))
        openScreen()
        compose.onNodeWithText("Family", substring = false).performClick()
        compose.onNodeWithText("Withdraw SOL", substring = false).performScrollTo().performClick()
        compose.onNode(hasText("Credit") and hasAnyAncestor(isDialog())).performScrollTo().performClick()
        compose.onNodeWithText("Use available SOL").performScrollTo().performClick()
        compose.onNodeWithText("Recipient wallet").performScrollTo().performTextInput(destination)
        compose.onNodeWithText("Review", substring = false).performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.WithdrawSol to mapOf("amount" to "0.003000001", "vault" to "credit", "recipient" to destination), review)
        }
        compose.onNodeWithText("Manage vaults").performScrollTo().performClick()
        compose.onNodeWithText("Archive current vault").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(false, archiveRequested) }
        compose.onNodeWithText("Archive on this device").performClick()
        compose.runOnIdle { assertEquals(true, archiveRequested) }
    }

    @Test
    fun canMoveSpendingUsdcToCreditAndCannotReviewMoreThanTheAvailableBalance() {
        state.value = state.value.copy(address = "wallet", spending = 40_000_000.toBigInteger())
        openScreen()
        compose.onNodeWithText("Family", substring = false).performClick()
        compose.onNodeWithText("Move USDC").performScrollTo().performClick()
        compose.onNodeWithText("Available in Spending").assertIsDisplayed()
        compose.onNode(hasText("Savings") and hasAnyAncestor(isDialog())).assertIsSelected()
        compose.onNode(hasText("Credit") and hasAnyAncestor(isDialog())).performClick().assertIsSelected()
        compose.onNodeWithText("Amount in USDC").performTextInput("41")
        compose.onNodeWithText("This amount exceeds the available USDC.").assertExists()
        compose.onNodeWithText("Review", substring = false).assertIsNotEnabled()
        compose.onNodeWithText("Amount in USDC").performTextReplacement("39.000001")
        compose.onNodeWithText("Review", substring = false).performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.Move to mapOf("amount" to "39.000001", "vault" to "spending", "toVault" to "credit"), review)
        }
    }

    @Test
    fun keepsASignedRequestAcrossSavingsAndCreditFundingUntilItCanBePaid() {
        val request = PaymentApproval("family", "member", "recipient", BigInteger.valueOf(100_000_000))
        val selected = ReceivedPaymentRequest("first", request)
        state.value = state.value.copy(spending = 40_000_000.toBigInteger(), creditUsdc = 20_000_000.toBigInteger(),
            savings = 15_000_000.toBigInteger(), savingsSupplied = 80_000_000.toBigInteger(),
            paymentRequests = listOf(selected, ReceivedPaymentRequest("different", request.copy(amount = BigInteger.valueOf(10_000_000)))),
            market = JSONObject().put("oraclePrices", JSONObject().put("SOL", 60).put("USDC", 1))
                .put("maxBorrow", "80000000").put("vaultLiquidity", "12000001"))
        openScreen()
        compose.onNodeWithText("Payment requests · 2").performScrollTo().performClick()
        compose.onNodeWithText("100.00 USDC ·", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("60.00 USDC needed in Spending").assertIsDisplayed()
        compose.onNodeWithText("Review payment").assertDoesNotExist()
        compose.onNodeWithText("Plan funding").performScrollTo().performClick()
        compose.onNodeWithText("Fund requested payment").assertIsDisplayed()
        compose.onNodeWithText("15.00 USDC available to move from Savings").assertExists()
        compose.onNodeWithText("20.00 USDC available to move from Credit").assertExists()
        compose.onNodeWithText("Up to 12.000001 USDC to request from Kamino Savings").assertExists()
        compose.onNodeWithText("25.00 USDC available to borrow for this request").assertExists()

        compose.onNodeWithText("Review redemption").performScrollTo().performClick()
        compose.onNodeWithText("Review", substring = false).performClick()
        compose.runOnIdle { assertEquals(FamilyAction.Redeem to mapOf("amount" to "12.000001"), review) }

        compose.onNodeWithText("Move from Savings").performScrollTo().performClick()
        compose.onNodeWithText("Review", substring = false).performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.Move to mapOf("amount" to "15", "vault" to "savings", "toVault" to "spending"), review)
            state.value = state.value.copy(spending = 55_000_000.toBigInteger(), savings = BigInteger.ZERO)
        }

        compose.onNodeWithText("Review borrowing").performScrollTo().performClick()
        compose.onNodeWithText("Review", substring = false).performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.Borrow to mapOf("amount" to "25"), review)
            state.value = state.value.copy(creditUsdc = 45_000_000.toBigInteger())
        }

        compose.onNodeWithText("Move from Credit").performScrollTo().performClick()
        compose.onNodeWithText("Review", substring = false).performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.Move to mapOf("amount" to "45", "vault" to "credit", "toVault" to "spending"), review)
            state.value = state.value.copy(spending = 100_000_000.toBigInteger(), creditUsdc = BigInteger.ZERO)
        }

        compose.onNodeWithText("Review payment").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(FamilyAction.DirectPay to mapOf("approvalId" to selected.id), review) }
        compose.runOnIdle { state.value = state.value.copy(pendingPaymentRequestIds = setOf(selected.id)) }
        compose.onNodeWithText("Awaiting proposal confirmation").assertIsDisplayed()
        compose.onNodeWithText("Review payment").assertDoesNotExist()
    }

    @Test
    fun managesTwoVaultsWithTheSameWallet() {
        state.value = state.value.copy(address = "wallet", family = "first-vault", savedFamilies = listOf(
            SavedFamily("first-vault", "Household"), SavedFamily("second-vault", "Travel budget"),
        ))
        openScreen()
        compose.onNodeWithText("Household").assertIsDisplayed()
        compose.onNodeWithText("Family", substring = false).performClick()
        compose.onNodeWithText("Manage vaults").performScrollTo().performClick()
        compose.onNodeWithText("Current").assertExists()
        compose.onNodeWithText("Rename current vault").performScrollTo().performClick()
        compose.onNodeWithText("Vault name").performTextReplacement("Household savings")
        compose.onNodeWithText("Save name").performClick()
        compose.runOnIdle { assertEquals("Household savings", familyRename) }
        compose.onNodeWithText("Travel budget").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("second-vault", familySelection) }

        compose.onNodeWithText("Manage vaults").performScrollTo().performClick()
        compose.onNodeWithText("Create another vault").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(FamilyAction.Create to emptyMap<String, String>(), review) }
    }

    @Test
    fun reserveScenarioChangesQuotedCoverageAndKeepsTheUsdcGap() {
        state.value = state.value.copy(priceSnapshot = MarketPrices(
            mapOf("SOL" to "100".toBigDecimal(), "SKR" to "0.02".toBigDecimal(), "USDC" to "1".toBigDecimal()),
            System.currentTimeMillis(), false,
        ))
        openScreen()
        compose.onNodeWithText("Test reserve coverage").performScrollTo().performClick()
        compose.onNodeWithText("Use example amounts").performScrollTo().performClick()
        compose.onNodeWithText("2.33 months of reserve coverage").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("2 SOL to cover the gap").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("SOL price change").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) {
            it(-30f)
        }
        compose.onNodeWithContentDescription("SKR price change").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) {
            it(-50f)
        }
        compose.onNodeWithText("1.67 months of reserve coverage").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("200.00 USDC funding gap").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("100.00 USDC ready to spend").assertExists()
        compose.onNodeWithText("2.857142858 SOL to cover the gap").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("50.00 USDC from available SKR").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun reserveLiquidityKeepsMissingAndSavedPoolsSeparateFromTheFundingGap() {
        val now = System.currentTimeMillis()
        state.value = state.value.copy(priceSnapshot = MarketPrices(mapOf("SOL" to "100".toBigDecimal(),
            "SKR" to "0.02".toBigDecimal(), "USDC" to "1".toBigDecimal()), now, false), reserveLiquidity = mapOf(
            "SOL" to ReserveLiquidity(ReservePool("A".repeat(44), "1000000".toBigDecimal(), "42000".toBigDecimal(), "Orca"),
                now, false, LiquiditySource.GeckoTerminal),
            "SKR" to ReserveLiquidity(null, now, true, LiquiditySource.GeckoTerminal),
        ))
        openScreen()
        compose.onNodeWithText("Test reserve coverage").performScrollTo().performClick()
        compose.onNodeWithText("Use example amounts").performScrollTo().performClick()
        compose.onNodeWithText("Mainnet USDC pools").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("$1,000,000.00").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("$42,000.00 traded in 24 hours").assertExists()
        compose.onNodeWithText("SKR / USDC").assertExists()
        compose.onNodeWithText("No direct USDC pool in these results.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Saved pool data", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Pool data by GeckoTerminal").assertExists()
        compose.onNodeWithText("Refresh pools").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(2, liquidityRefreshes) }
        compose.onNodeWithText("200.00 USDC funding gap").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun earningsPlannerUsesThePositionAndKeepsThePlanOutOfWalletReview() {
        state.value = state.value.copy(savingsSupplied = BigInteger.valueOf(20_000_000_000L), market = JSONObject().put("supplyApy", 0.05))
        openScreen()
        compose.onNodeWithText("Earn", substring = false).performClick()
        compose.onNodeWithText("Plan earnings sharing").performScrollTo().performClick()
        compose.onNodeWithText("50.00 USDC").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("600.00 USDC").assertExists()
        compose.onNodeWithText("400.00 USDC").assertExists()
        compose.onNodeWithContentDescription("Earnings share").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) {
            it(25f)
        }
        compose.onNodeWithText("20.83 USDC").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("250.00 USDC").assertExists()
        compose.onNodeWithText("750.00 USDC").assertExists()
        compose.onNodeWithText("Done").performClick()
        compose.runOnIdle { assertEquals(null, review) }
    }

    @Test
    fun memberHomeOffersTheirAllowanceScanAndPaymentRequest() {
        val wallet = "member-a"
        val recipient = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        val limit = SpendingLimit("limit", wallet, setOf(recipient), BigInteger.valueOf(300_000_000),
            BigInteger.valueOf(172_000_000), SpendingPeriod.Month, 1_800_000_000)
        state.value = WalletUiState(address = wallet, family = "family", spending = BigInteger.valueOf(999_000_000),
            debt = BigInteger.valueOf(100_000_000), chainTime = 1_800_086_400,
            limits = listOf(limit, limit.copy(member = "member-b", remaining = BigInteger.valueOf(19_000_000))),
            receipts = listOf(
                FamilyReceipt("one", "Your confirmed payment", "Confirmed", BigInteger.valueOf(-5_500_000), member = wallet),
                FamilyReceipt("two", "Another member's payment", "Confirmed", null, member = "member-b"),
            ))
        openScreen()
        compose.onNodeWithText("172.00 USDC").assertIsDisplayed()
        compose.onNodeWithText("19.00 USDC").assertDoesNotExist()
        compose.onNodeWithText("Earn", substring = false).assertDoesNotExist()
        compose.onNodeWithText("Credit", substring = false).assertDoesNotExist()
        compose.onNodeWithText("Estimated net assets").assertDoesNotExist()
        compose.onNodeWithText("Your confirmed payment").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Another member's payment").assertDoesNotExist()
        compose.onNodeWithText("Scan to pay").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(true, scanRequested) }

        compose.onNodeWithText("Request payment").performClick()
        compose.onNodeWithText("Recipient wallet").performTextInput(recipient)
        compose.onNodeWithText("Amount in USDC").performTextInput("12")
        compose.onNodeWithText("Sign and send").performClick()
        compose.runOnIdle {
            assertEquals(mapOf("amount" to "12", "recipient" to recipient), paymentRequest)
            assertEquals(null, review)
        }
    }

    @Test
    fun switchingFromAnAdministratorToAMemberClosesTheCreditPage() {
        openScreen()
        compose.onNodeWithText("SOL-backed USDC", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("USDC debt").assertExists()
        compose.runOnIdle { state.value = state.value.copy(address = "member", admin = false) }
        compose.onNodeWithText("Your spending allowance").assertIsDisplayed()
        compose.onNodeWithText("USDC debt").assertDoesNotExist()
        compose.onNodeWithText("Credit", substring = false).assertDoesNotExist()
    }

    @Test
    fun walletWithoutAFamilyCanExploreSavingsAndCreditBeforeCreatingOne() {
        state.value = WalletUiState(address = "new-wallet")
        openScreen()
        compose.onNodeWithText("Kamino Lend", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("Create a family to supply USDC to Kamino Lend.").assertIsDisplayed()
        compose.onNodeWithText("Create family").assertIsEnabled()
        compose.onNodeWithText("Supply", substring = false).assertDoesNotExist()

        compose.onNodeWithText("Home", substring = false).performClick()
        compose.onNodeWithText("SOL-backed USDC", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("SOL price stress test").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("USDC debt").assertDoesNotExist()
        compose.onNodeWithText("Test planned borrowing").performScrollTo().performClick()
        compose.onNodeWithText("Example market inputs").assertIsDisplayed()
        compose.runOnIdle { assertEquals(null, review) }
    }

    @Test
    fun householdBudgetUsesConfirmedMonthlySpendAndTheRemainingFundingNeed() {
        val month = MonthlySpending(1_796_083_200, BigInteger.valueOf(386_500_000))
        val livePrices = MarketPrices(mapOf("SOL" to "120".toBigDecimal(), "USDC" to "1".toBigDecimal()), 1, false)
        state.value = WalletUiState(admin = true, family = "family", budget = BigInteger.valueOf(1_000_000_000),
            spending = BigInteger.valueOf(280_000_000), monthlySpending = month, savings = BigInteger.valueOf(200_000_000),
            debt = BigInteger.ZERO, liquidSol = BigInteger.valueOf(5_000_000_000), collateral = BigInteger.ZERO,
            savingsSupplied = BigInteger.ZERO, creditUsdc = BigInteger.ZERO, priceSnapshot = livePrices)
        openScreen()
        compose.onNodeWithText("386.50 USDC").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("613.50 USDC left in the plan").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("333.50 USDC still needed in Spending").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Estimated reserves cover the rest of this month’s plan.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Net reserves cover less than a full month.").assertDoesNotExist()

        val afterPriceDrop = livePrices.copy(prices = livePrices.prices + ("SOL" to "1".toBigDecimal()))
        compose.runOnIdle { state.value = state.value.copy(priceSnapshot = afterPriceDrop) }
        compose.onNodeWithText("Net reserves cover less than a full month.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Estimated reserves cover the rest of this month’s plan.").assertDoesNotExist()
        compose.onNodeWithText("333.50 USDC still needed in Spending").performScrollTo().assertIsDisplayed()

        compose.runOnIdle { state.value = state.value.copy(priceSnapshot = afterPriceDrop.copy(stale = true)) }
        compose.onNodeWithText("Net reserves cover less than a full month.").assertDoesNotExist()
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
        compose.onNodeWithText("SOL-backed USDC").performScrollTo().performClick()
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
    fun repaymentShowsTheFundingGapAndDistinguishesAnExactPaymentFromFullDebt() {
        state.value = WalletUiState(admin = true, family = "family", debt = BigInteger.valueOf(1_234_567),
            creditUsdc = BigInteger.valueOf(400_000))
        openScreen()
        compose.onNodeWithText("SOL-backed USDC").performScrollTo().performClick()
        compose.onNodeWithText("Repay", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("0.834567 USDC more needed to repay the full debt.").assertIsDisplayed()
        compose.onNodeWithText("Use full debt").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Amount in USDC").performScrollTo().performTextReplacement("1")
        compose.onNodeWithText("This amount exceeds the USDC in Credit.").assertExists()
        compose.onNodeWithText("Review", substring = false).assertIsNotEnabled()
        compose.onNodeWithText("Use available USDC").performScrollTo().performClick()
        compose.onNodeWithText("Review", substring = false).performClick()
        compose.runOnIdle { assertEquals(FamilyAction.Repay to mapOf("amount" to "0.4"), review) }

        compose.runOnIdle { state.value = state.value.copy(creditUsdc = BigInteger.valueOf(2_000_000)) }
        compose.onNodeWithText("Repay", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("Use full debt").performScrollTo().performClick()
        compose.onNodeWithText("Estimated now.", substring = true).assertExists()
        compose.onNodeWithText("Review", substring = false).performClick()
        compose.runOnIdle { assertEquals(FamilyAction.Repay to mapOf("amount" to "all"), review) }
    }

    @Test
    fun savingsSolFundingSelectsTheSavingsVault() {
        openScreen()
        compose.onNodeWithText("Kamino Lend", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("Add SOL for rent").performClick()
        compose.onNodeWithText("Add SOL to Savings").assertIsDisplayed()
        compose.onNodeWithText("Amount in SOL").performTextInput("0.05")
        compose.onNodeWithText("Review").performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.FundSol to mapOf("amount" to "0.05", "vault" to "savings"), review)
        }
    }

    @Test
    fun showsAndSharesOnlyConfirmedReceiptsWithAVerifiedRecipient() {
        val recipient = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        val member = "member-a"
        val confirmed = FamilyReceipt("2".repeat(88), "Allowance payment", "Confirmed", -5_500_000.toBigInteger(),
            member = member, recipient = recipient)
        val pending = FamilyReceipt("3".repeat(88), "Submitted payment", "Awaiting confirmation", null)
        state.value = WalletUiState(address = member, family = "family", receipts = listOf(confirmed), submittedReceipts = listOf(pending))
        openScreen()

        compose.onNodeWithText("Allowance payment").performScrollTo().performClick()
        compose.onNodeWithText("Confirmed · Solana Devnet").assertIsDisplayed()
        compose.onNodeWithText(recipient).assertIsDisplayed()
        compose.onNodeWithText(requireNotNull(confirmed.signature)).assertIsDisplayed()
        compose.onNodeWithText("Open Solana Explorer").assertExists()
        compose.onNodeWithText("Share receipt").assertIsEnabled()
        compose.onNodeWithText("Close").performClick()

        compose.onNodeWithText("Activity", substring = false).performClick()
        compose.onNodeWithText("Submitted payment").performScrollTo().performClick()
        compose.onNodeWithText("Awaiting confirmation · Solana Devnet").assertIsDisplayed()
        compose.onNodeWithText("Share receipt").assertDoesNotExist()
        compose.onNodeWithText("Recipient wallet").assertDoesNotExist()
    }

    @Test
    fun administratorCanOpenTheConfirmedAllowanceRevocationReceipt() {
        val allowance = "7u3HeHxYDLhnCoErrtycNokbQYbWGzLs6JSDqGAv5PfF"
        val signature = "3".repeat(88)
        state.value = state.value.copy(address = "admin", receipts = listOf(
            FamilyReceipt(signature, "Spending allowance revoked", "Confirmed", amount = null, allowance = allowance),
        ))
        openScreen()
        compose.onNodeWithText("Activity", substring = false).performClick()
        compose.onNodeWithText("Spending allowance revoked").performScrollTo().performClick()
        compose.onNodeWithText("Confirmed · Solana Devnet").assertIsDisplayed()
        compose.onNodeWithText("Spending allowance account").assertIsDisplayed()
        compose.onNodeWithText(allowance).assertIsDisplayed()
        compose.onNodeWithText(signature).assertIsDisplayed()
        compose.onNodeWithText("Open Solana Explorer").assertIsEnabled()
        compose.onNodeWithText("Share receipt").assertDoesNotExist()
    }

    @Test
    fun memberActivityShowsTheirPaymentAndPendingReceipt() {
        state.value = WalletUiState(
            address = "wallet-a",
            family = "family",
            receipts = listOf(
                FamilyReceipt("one", "Your payment", "Confirmed", null, member = "wallet-a"),
                FamilyReceipt("two", "Another member's payment", "Confirmed", null, member = "wallet-b"),
                FamilyReceipt("three", "Your vault deposit", "Confirmed", 1_000_000.toBigInteger(), contributor = "wallet-a", feePayer = "sponsor"),
            ),
            submittedReceipts = listOf(FamilyReceipt("four", "Submitted payment", "Awaiting confirmation", null)),
        )
        openScreen()
        compose.onNodeWithText("Your payment").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Your vault deposit").assertDoesNotExist()
        compose.onNodeWithText("Activity", substring = false).performClick()
        compose.onNodeWithText("Your payment").assertExists()
        compose.onNodeWithText("Your vault deposit").assertExists()
        compose.onNodeWithText("Submitted payment").assertExists()
        compose.onNodeWithText("Another member's payment").assertDoesNotExist()
    }

    @Test
    fun recoveryReceiptShowsTheMatchingChainReceiptWithoutInventingASignature() {
        val matchingSignature = "4".repeat(88)
        val pending = FamilyReceipt(null, "Pay from allowance", "Checking wallet submission", null, localId = "message")
        state.value = WalletUiState(address = "wallet-a", family = "family", submittedReceipts = listOf(pending))
        openScreen()
        compose.onNodeWithText("Activity", substring = false).performClick()
        compose.onNodeWithText("Pay from allowance").performClick()
        compose.onNodeWithText("Waiting to confirm whether the wallet submitted this transaction.").assertIsDisplayed()
        compose.onNodeWithText("Transaction signature").assertDoesNotExist()
        compose.onNodeWithText("Open Solana Explorer").assertDoesNotExist()

        compose.runOnIdle {
            state.value = state.value.copy(
                receipts = listOf(FamilyReceipt(matchingSignature, "Confirmed family payment", "Confirmed", null, feePayer = "wallet-a")),
                submittedReceipts = listOf(pending.copy(signature = matchingSignature, status = "Confirmed")),
            )
        }
        compose.onNodeWithText("Open Solana Explorer").assertIsDisplayed()
        compose.onNodeWithText(matchingSignature).assertIsDisplayed()
    }

    @Test
    fun activityKeepsLocalOutcomesAndPrefersTheVerifiedChainReceipt() {
        val paid = "3".repeat(88)
        val expired = "4".repeat(88)
        state.value = WalletUiState(address = "wallet-a", family = "family",
            receipts = listOf(FamilyReceipt(paid, "Confirmed family payment", "Confirmed", null, feePayer = "wallet-a")),
            submittedReceipts = listOf(
                FamilyReceipt(paid, "Submitted payment", "Confirmed", null),
                FamilyReceipt(expired, "Expired vault deposit", "Expired", null, submittedAtSeconds = 1_800_000_000),
            ),
        )
        openScreen()
        compose.onNodeWithText("Activity", substring = false).performClick()
        compose.onNodeWithText("Confirmed family payment").assertIsDisplayed()
        compose.onNodeWithText("Submitted payment").assertDoesNotExist()
        compose.onNodeWithText("Expired vault deposit").performClick()
        compose.onNodeWithText("Expired · Solana Devnet").assertIsDisplayed()
        compose.onNodeWithText(expired).assertIsDisplayed()
        compose.onNodeWithText("Open Solana Explorer").assertDoesNotExist()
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
    fun staticSolanaPayCodeKeepsTheScannedMemberPaymentFixed() {
        val recipient = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        val link = IncomingLink.parse("solana:$recipient?spl-token=$DevnetUsdcMint&amount=2.50&label=Corner%20Store") as IncomingLink.Code
        state.value = WalletUiState(address = "member", family = "family", incoming = link.link)
        openScreen()
        compose.onNodeWithText("Corner Store", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Recipient wallet").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
        compose.onNodeWithText("Amount in USDC").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
        compose.onNodeWithText("Review", substring = false).performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.Pay to mapOf("recipient" to recipient, "amount" to "2.50"), review)
        }
    }

    @Test
    fun rejectedAllowancePaymentCanBecomeASignedRequestWithTheScannedDetails() {
        val recipient = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        val amount = "12.50"
        val link = IncomingLink.parse("solana:$recipient?spl-token=$DevnetUsdcMint&amount=$amount&label=Corner%20Store") as IncomingLink.Code
        state.value = WalletUiState(address = "member", family = "family", incoming = link.link)
        openScreen()
        compose.onNodeWithText("Review", substring = false).performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.Pay to mapOf("amount" to amount, "recipient" to recipient), review)
            state.value = state.value.copy(isLoading = true)
        }
        compose.onNodeWithText("Checking allowance…").assertIsDisplayed()
        compose.onNodeWithText("Review", substring = false).assertIsNotEnabled()
        compose.onNodeWithText("Request administrator payment").assertIsNotEnabled()

        val error = "Devnet rejected this payment in simulation. Spending limit exceeded."
        compose.runOnIdle {
            state.value = state.value.copy(isLoading = false, allowancePaymentFailure = AllowancePaymentFailure(recipient, amount, error))
        }
        compose.onNodeWithText(error).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Corner Store", substring = true).assertExists()
        compose.onNodeWithText("Ask to use family credit").performScrollTo().performClick()
        compose.onNodeWithText("Request administrator payment").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(mapOf("amount" to amount, "recipient" to recipient, "creditRequested" to "true"), paymentRequest) }
    }

    @Test
    fun administratorCanReviewRequestedCreditWithoutMovingSavingsFirst() {
        val request = PaymentApproval("family", "member", "recipient", 100_000_000.toBigInteger(),
            sharedWithAdmins = true, creditRequested = true)
        state.value = state.value.copy(spending = 40_000_000.toBigInteger(), creditUsdc = 20_000_000.toBigInteger(),
            savings = 60_000_000.toBigInteger(), paymentRequests = listOf(ReceivedPaymentRequest(request.id(), request)),
            market = JSONObject().put("oraclePrices", JSONObject().put("SOL", 60).put("USDC", 1)).put("maxBorrow", "80000000"))
        openScreen()
        compose.onNodeWithText("Payment requests · 1").performScrollTo().performClick()
        compose.onNodeWithText("Credit requested").performScrollTo().performClick()
        compose.onNodeWithText("The member asked to use family credit.").assertIsDisplayed()
        compose.onNodeWithText("Plan funding").performScrollTo().performClick()
        compose.onNodeWithText("40.00 USDC available to borrow for this request").assertExists()
        compose.onNodeWithText("Review borrowing").performScrollTo().performClick()
        compose.onNodeWithText("Review", substring = false).performClick()
        compose.runOnIdle { assertEquals(FamilyAction.Borrow to mapOf("amount" to "40"), review) }
    }

    @Test
    fun editingAnAllowanceKeepsTheSelectedMemberPeriodAndRecipients() {
        val member = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        val recipient = "11111111111111111111111111111111"
        val limit = SpendingLimit("original-allowance", member, setOf(recipient), BigInteger.valueOf(300_000_001),
            BigInteger.valueOf(100_000_000), SpendingPeriod.Week, 1_800_000_000)
        state.value = state.value.copy(limits = listOf(limit))
        openScreen()
        compose.onNodeWithText("Family", substring = false).performClick()
        compose.onNodeWithText("Edit allowance").performScrollTo().performClick()
        compose.onNodeWithText("Member wallet").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
        compose.onNodeWithText("7 days").assertIsSelected()
        compose.onNodeWithText("The replacement starts with the full amount when it takes effect.").assertExists()
        compose.onNodeWithText("Review").performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.Limit to mapOf(
                "limit" to limit.address, "member" to member, "recipients" to recipient, "period" to "Week", "amount" to "300.000001",
            ), review)
        }
    }

    @Test
    fun batchRevocationShowsTheWalletAndEveryAllowanceAndStopsForASharedGrant() {
        val member = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        val first = SpendingLimit("first-allowance-account", member, emptySet(), 5_000_000.toBigInteger(),
            5_000_000.toBigInteger(), SpendingPeriod.Month, 1_800_000_000)
        val second = first.copy(address = "second-allowance-account")
        state.value = state.value.copy(limits = listOf(first, second, second.copy(member = "second-wallet")))
        openScreen()
        compose.onNodeWithText("Family", substring = false).performClick()
        compose.onNodeWithText("Revoke all for this wallet").performScrollTo().performClick()
        compose.onNodeWithText("Review revocation").assertIsNotEnabled()
        compose.runOnIdle {
            state.value = state.value.copy(limits = listOf(first, second))
            assertEquals(null, review)
        }
        compose.onNodeWithText(member).assertIsDisplayed()
        compose.onNodeWithText(first.address).assertIsDisplayed()
        compose.onNodeWithText(second.address).assertIsDisplayed()
        compose.onNodeWithText("Review revocation").performClick()
        compose.runOnIdle {
            assertEquals(FamilyAction.Revoke to mapOf("member" to member, "limits" to "${first.address},${second.address}"), review)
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
            state.value = state.value.copy(earnings = earnings.copy(complete = true, available = BigInteger.ZERO, realized = (-250_000).toBigInteger()))
        }
        compose.onNodeWithText("Net realized earnings").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("-0.25 USDC").performScrollTo().assertIsDisplayed()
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
    fun savedEarningsSplitPrefillsTheRemainingShareAndCapsTheReviewAtRedeemedFunds() {
        val earnings = SavingsEarnings(complete = true, available = 80_000_000.toBigInteger(), realized = 100_000_000.toBigInteger(),
            principal = 1_000_000_000.toBigInteger(), receipts = emptyList(), shared = 20_000_000.toBigInteger())
        state.value = WalletUiState(admin = true, family = "family", earnings = earnings, earningsShareRevision = 0)
        openScreen()
        compose.onNodeWithText("Earn", substring = false).performClick()
        compose.onNodeWithText("Plan earnings sharing").performScrollTo().performClick()
        compose.runOnIdle { state.value = state.value.copy(earningsSharePercent = 35, earningsShareRevision = 1) }
        compose.onNodeWithText("Save split").assertDoesNotExist()
        compose.onNodeWithText("Load current split").performScrollTo().performClick()
        compose.onNodeWithText("Share 35% of earnings").assertExists()
        compose.onNodeWithContentDescription("Earnings share").performSemanticsAction(SemanticsActions.SetProgress) { it(60f) }
        compose.onNodeWithText("Save split").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(60 to 1L, earningsSplitRequest) }
        compose.onNodeWithText("Saved split · 60%").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Share earnings").performScrollTo().performClick()
        compose.onNodeWithText("40.00 USDC suggested after confirmed transfers.").assertIsDisplayed()
        compose.onNodeWithText("Amount in USDC").performTextReplacement("80.000001")
        compose.onNodeWithText("This exceeds available redeemed earnings.").assertIsDisplayed()
        compose.onNodeWithText("Review").assertIsNotEnabled()
        compose.onNodeWithText("Amount in USDC").performTextReplacement("40")
        compose.onNodeWithText("Review").performClick()
        compose.runOnIdle { assertEquals(FamilyAction.ShareYield to mapOf("amount" to "40"), review) }

        compose.runOnIdle { state.value = state.value.copy(earnings = earnings.copy(available = 40_000_000.toBigInteger(),
            shared = 60_000_000.toBigInteger())) }
        compose.onNodeWithText("Share earnings").performScrollTo().performClick()
        compose.onNodeWithText("0.00 USDC suggested after confirmed transfers.").assertIsDisplayed()
        compose.onNodeWithText("Review").assertIsNotEnabled()
    }

    @Test
    fun appliesObservedMarketDeclineToTheCreditPosition() {
        val peak = SolPriceSample(1_800_000_000_000, "100".toBigDecimal())
        val trough = SolPriceSample(1_800_003_600_000, "65".toBigDecimal())
        state.value = WalletUiState(
            family = "family",
            admin = true,
            collateral = BigInteger("20000000000"),
            debt = BigInteger("400000000"),
            market = JSONObject().put("liquidationLtv", 0.8).put("borrowFactor", 1.25).put("borrowApy", 0.12),
            priceSnapshot = MarketPrices(mapOf("SOL" to "100".toBigDecimal(), "USDC" to "1".toBigDecimal()), trough.at, false),
            solHistory = SolHistory(listOf(peak, trough), trough.at, false, "0.35".toBigDecimal(), peak, trough),
        )
        openScreen()
        compose.onNodeWithText("SOL-backed USDC", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("$1,400.00").performScrollTo().assertExists()
        compose.onNodeWithText("Largest 30-day decline", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("$1,300.00").performScrollTo().assertExists()
        compose.onNodeWithText("Risk-adjusted LTV after shock", substring = true).assertExists()
    }

    @Test
    fun creditWarningComparesKaminoLtvAndThresholdOnlyWithUsableOracleData() {
        val market = JSONObject().put("protocolLtv", 0.72).put("liquidationLtv", 0.80)
            .put("oraclePrices", JSONObject().put("SOL", 100).put("USDC", 1))
        state.value = WalletUiState(admin = true, family = "family", debt = "400000000".toBigInteger(), market = market)
        openScreen()
        compose.onNodeWithText("SOL-backed USDC", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("Collateral buffer is low").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Kamino LTV 72% · Liquidation threshold 80%").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(market = JSONObject(market.toString()).put("oraclePrices", JSONObject.NULL)) }
        compose.onNodeWithText("Kamino position risk is unavailable.", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Collateral buffer is low").assertDoesNotExist()
    }

    @Test
    fun plannedBorrowingWorksBeforePostingCollateralAndDoesNotStartAReview() {
        state.value = WalletUiState(
            admin = true, family = "family", collateral = BigInteger.ZERO, debt = BigInteger.ZERO,
            market = JSONObject().put("liquidationLtv", 0.8).put("borrowFactor", 1.25),
            priceSnapshot = MarketPrices(mapOf("SOL" to "120".toBigDecimal(), "USDC" to "1".toBigDecimal()), null, false),
        )
        openScreen()
        compose.onNodeWithText("SOL-backed USDC", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("Test planned borrowing").performScrollTo().performClick()
        compose.onNodeWithText("Example market inputs").assertExists()
        compose.onNodeWithText("$2,000.00").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("$25.00 per SOL").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("SOL price (USD)").performScrollTo().performTextReplacement("25")
        compose.onNodeWithText("At or above the liquidation threshold").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Use market inputs").performScrollTo().performClick()
        compose.onNodeWithText("Kamino Devnet settings · CoinGecko USDC price").assertExists()
        compose.onNodeWithText("$2,400.00").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(null, review) }
    }

    @Test
    fun memberCanSeePeriodUsageAndPayAnApprovedWallet() {
        val wallet = "member"
        val recipient = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        val lastReset = 1_800_000_000L
        val limit = SpendingLimit("limit", wallet, setOf(recipient), 300_000_000.toBigInteger(),
            172_000_000.toBigInteger(), SpendingPeriod.Day, lastReset)
        state.value = WalletUiState(address = wallet, family = "family", limits = listOf(limit), chainTime = lastReset + 86_400)
        openScreen()

        compose.onNodeWithText("128.00 of 300.00 USDC used").assertIsDisplayed()
        compose.onNodeWithText("Next refill", substring = true).assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(chainTime = lastReset + 86_401) }
        compose.onNodeWithText("0.00 of 300.00 USDC used").assertIsDisplayed()

        compose.onNodeWithText("Allowance details").performScrollTo().performClick()
        compose.onNodeWithText("1 approved recipient").performScrollTo().performClick()
        compose.onNodeWithText(recipient).assertIsDisplayed()
        compose.onNodeWithText("Pay this wallet").performClick()
        compose.onNodeWithText("Amount in USDC").performTextInput("12.50")
        compose.onNodeWithText("Review").performClick()
        compose.runOnIdle { assertEquals(FamilyAction.Pay to mapOf("amount" to "12.50", "recipient" to recipient), review) }
    }

    @Test
    fun membersCanChooseALocalReferenceCurrencyWithoutChangingTheirAllowance() {
        val wallet = "member-a"
        val limit = SpendingLimit("limit", wallet, emptySet(), BigInteger.valueOf(300_000_000),
            BigInteger.valueOf(172_000_000), SpendingPeriod.Month, 1_800_000_000)
        state.value = WalletUiState(address = wallet, family = "family", chainTime = 1_800_086_400,
            limits = listOf(limit), priceSnapshot = MarketPrices(mapOf("USDC" to "0.99".toBigDecimal()), 1, false,
                mapOf("EUR" to mapOf("USDC" to "0.90".toBigDecimal()))))
        openScreen()
        compose.onNodeWithText("172.00 USDC").assertIsDisplayed()
        compose.onNodeWithText("Currency · USD").performScrollTo().performClick()
        compose.onNodeWithText("Search currencies").performTextInput("EUR")
        compose.onNodeWithText("Euro").performClick()
        compose.onNodeWithText("≈ €154.80 EUR").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("172.00 USDC").assertIsDisplayed()
        compose.onNodeWithText("Currency · EUR").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun demoWalletFundsShowFeesAndKeepBalancesSeparateWhenSwitchingAccounts() {
        val first = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        val second = "7u3HeHxYDLhnCoErrtycNokbQYbWGzLs6JSDqGAv5PfF"
        state.value = WalletUiState(address = first, accounts = listOf(first, second),
            walletFunds = WalletFunds(BigInteger.ZERO, BigInteger.valueOf(10_000_000)))
        openScreen()
        compose.onNodeWithText("Get test funds").performClick()
        compose.onNodeWithText(first).assertIsDisplayed()
        val solLabel = compose.onNodeWithText("SOL for fees").assertExists()
        compose.onNodeWithText("0.00").performScrollTo().assertIsDisplayed()
        val usdcLabel = compose.onNodeWithText("Circle test USDC").assertExists()
        assertEquals(solLabel.getUnclippedBoundsInRoot().top, usdcLabel.getUnclippedBoundsInRoot().top)
        compose.onNodeWithText("10.00").assertExists()
        compose.onNodeWithText("SOL faucet").assertExists()
        compose.onNodeWithText("USDC faucet").assertExists()
        compose.onNodeWithText("Refresh balances").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, walletBalanceRefreshes) }

        val nextWallet = "${second.take(5)}…${second.takeLast(4)}"
        compose.onNodeWithText("Switch to $nextWallet").performScrollTo().performClick()
        compose.onNodeWithText(nextWallet).performClick()
        compose.onNodeWithText(second).assertIsDisplayed()
        compose.onNodeWithText("10.00").assertDoesNotExist()
        compose.onNodeWithText("Checking wallet balances…").assertExists()
        compose.runOnIdle { state.value = state.value.copy(walletFunds = WalletFunds(50_000_000.toBigInteger(), BigInteger.ZERO),
            walletFundsLoading = false) }
        compose.onNodeWithText("0.05").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("0.00").assertExists()
    }

    @Test
    fun narrowWalletAtLargeFontKeepsEachAmountOnOneLineWhenItFitsAlone() {
        state.value = WalletUiState(address = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr",
            walletFunds = WalletFunds(12_345_670_000.toBigInteger(), 1_234_560_000.toBigInteger()))
        openScreen(DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 700.dp)) then DeviceConfigurationOverride.FontScale(2f))
        compose.onNodeWithText("Wallet").performClick()

        for (amount in listOf("12.34567", "1,234.56")) {
            val layout = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(amount).performScrollTo().assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layout)) }
            assertEquals(amount, 1, layout.single().lineCount)
        }
    }

    private fun openScreen(configuration: DeviceConfigurationOverride? = null) {
        val content: @Composable () -> Unit = {
            FamilyVaultTheme {
                FamilyVaultScreen(
                    state = state.value, onConnect = {}, onDisconnect = {}, onSwitchWallet = {
                        state.value = state.value.copy(address = it, walletFunds = null, walletFundsLoading = true)
                    },
                    onRefreshWalletFunds = { walletBalanceRefreshes++ },
                    onDismissWalletSetup = { state.value = state.value.copy(walletSetupRequired = false) },
                    onSwitchFamily = { familySelection = it }, onRenameFamily = { familyRename = it },
                    onArchiveFamily = { archiveRequested = true },
                    onRefresh = {}, onLoadOlderActivity = {
                        olderActivityLoads++
                        state.value = state.value.copy(activityCursor = null, receipts = state.value.receipts + state.value.receipts +
                            FamilyReceipt("older", "Older payment", "Confirmed", null, timestampSeconds = 1))
                    }, onDismissMessage = {}, onBudget = { amount, revision -> budgetRequest = amount to revision },
                    onScanCode = { scanRequested = true }, onOpenCode = {},
                    onSaveEarningsShare = { percent, revision ->
                        earningsSplitRequest = percent to revision
                        state.value = state.value.copy(earningsSharePercent = percent, earningsShareRevision = revision + 1)
                    },
                    onPrepare = { action, fields -> review = action to fields }, onApprove = {},
                    onCancelReview = {}, onClearIncoming = {}, onRequestApproval = { paymentRequest = it },
                    onCheckSentPayment = { id ->
                        state.value = state.value.copy(sentPaymentCheck = SentPaymentCheck(id, PaymentRequestStatus(nextRequestPhase, null)))
                    },
                    onShareSentPayment = { sharedRequest = it },
                    onWithdrawSentPayment = { id ->
                        withdrawnRequest = id
                        state.value = state.value.copy(
                            sentPaymentCheck = SentPaymentCheck(id, PaymentRequestStatus(PaymentRequestPhase.Withdrawn, null)),
                            sentPaymentRequests = state.value.sentPaymentRequests.map { if (it.id == id) it.copy(withdrawn = true) else it },
                        )
                    },
                    onOpenPaymentInbox = { inboxActions++ },
                    onDeclinePaymentRequest = { id ->
                        declinedRequest = id
                        state.value = state.value.copy(paymentRequests = state.value.paymentRequests.filterNot { it.id == id })
                    },
                    onDismissApprovals = {}, onAlerts = {}, onReferenceCurrency = { state.value = state.value.copy(referenceCurrency = it) },
                    onAlertOpened = { state.value = state.value.copy(alertPage = null) },
                    onReserveLiquidity = { liquidityRefreshes++ },
                )
            }
        }
        compose.setContent {
            if (configuration == null) content()
            else DeviceConfigurationOverride(configuration, content)
        }
    }
}
