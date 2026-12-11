package com.uncharted.kinrill

import com.uncharted.kinrill.domain.FamilyAction
import com.uncharted.kinrill.domain.MaxTokenAmount
import com.uncharted.kinrill.domain.SettlementPayment
import com.uncharted.kinrill.domain.SpendingPeriod
import com.uncharted.kinrill.domain.TransactionIntent
import com.uncharted.kinrill.domain.TransactionReview
import com.uncharted.kinrill.domain.recoveryOperationKey
import com.uncharted.kinrill.domain.sha256
import com.uncharted.kinrill.domain.verifyWalletTransaction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.util.Base64

class TransactionReviewTest {
    private val fixtures = checkNotNull(javaClass.getResourceAsStream("/transaction-review-v0.tsv"))
        .bufferedReader().use { it.readLines() }
    private val keys = fixtures[1].removePrefix("# ").split(';').associate {
        it.substringBefore('=') to it.substringAfter('=')
    }
    private val amount = BigInteger.valueOf(250_000)
    private val member = keys.getValue("member")
    private val recipient = keys.getValue("other")
    private val limit = keys.getValue("oldLimit")
    private val index = BigInteger.valueOf(7)
    private val requestId = "a1".repeat(32)
    private val market = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"

    @Test
    fun recoversUsingTheWireMessageAndRecognizesTheSamePaymentAfterRepreparing() = runBlocking {
        val payment = review("Pay")
        val original = wire(payment)
        assertEquals(1, original[0].toInt())
        val verified = verifyWalletTransaction(original, payment)
        assertEquals(sha256(original.copyOfRange(65, original.size)), verified.messageHash)
        assertEquals("YMN9Qj5jPNp7j14VPcML1B6xGgcPWVZUGLFU3Mnyfaf", verified.recentBlockhash)
        val refreshed = payment.copy(lastValidBlockHeight = payment.lastValidBlockHeight + 100, transactionBase64 = "",
            intent = payment.intent.copy(market = market))
        assertEquals(payment.recoveryOperationKey(), refreshed.recoveryOperationKey())
        assertNotEquals(payment.recoveryOperationKey(),
            refreshed.copy(intent = refreshed.intent.copy(amount = BigInteger.ONE)).recoveryOperationKey())
    }

    @Test
    fun acceptsUnsignedTransactionsFromTheProductionSolanaAndSquadsBuilders() = runBlocking {
        fixtures.drop(2).forEach { row ->
            val name = row.substringBefore('\t')
            val review = review(name)
            try {
                verifyWalletTransaction(wire(review), review)
            } catch (error: Exception) {
                throw AssertionError("Rejected valid fixture $name", error)
            }
        }
    }

    @Test
    fun checksEveryAllowanceInTheRevocationAndItsRecoveryIdentity() = runBlocking {
        for (name in listOf("RevokeWallet", "RevokeWalletProposal")) {
            val review = review(name)
            val addresses = review.intent.revokedAllowances
            val reordered = review.copy(intent = review.intent.copy(revokedAllowances = addresses.reversed().toSet()))
            verifyWalletTransaction(wire(reordered), reordered)
            assertEquals(review.recoveryOperationKey(), reordered.recoveryOperationKey())

            val fewer = review.copy(intent = review.intent.copy(revokedAllowances = setOf(limit)))
            val different = review.copy(intent = review.intent.copy(revokedAllowances = setOf(limit, recipient)))
            for (changed in listOf(fewer, different)) {
                assertTrue(runCatching { verifyWalletTransaction(wire(changed), changed) }.isFailure)
                assertNotEquals(review.recoveryOperationKey(), changed.recoveryOperationKey())
            }
        }
    }

    @Test
    fun blocksDifferentAmountsRecipientsAndVaultsBeforeWalletSigning() = runBlocking {
        val fund = review("Fund")
        val allowance = review("Pay")
        val direct = review("DirectPay")
        val tracked = review("TrackedDirectPay")
        val move = review("Move")
        val supply = review("Supply")
        val collateral = review("Collateralize")
        val borrow = review("Borrow")
        val release = review("Release")
        val settlement = review("Settle")
        val withdrawal = review("WithdrawSol")
        listOf(
            fund.copy(intent = fund.intent.copy(amount = BigInteger.ONE)),
            fund.copy(intent = fund.intent.copy(vault = "credit")),
            allowance.copy(intent = allowance.intent.copy(recipient = recipient)),
            direct.copy(intent = direct.intent.copy(recipient = member)),
            direct.copy(intent = direct.intent.copy(amount = BigInteger.ONE)),
            tracked.copy(intent = tracked.intent.copy(trackedRequestId = "b2".repeat(32))),
            tracked.copy(intent = tracked.intent.copy(trackedRequestId = null)),
            direct.copy(intent = direct.intent.copy(trackedRequestId = requestId)),
            move.copy(intent = move.intent.copy(vault = "savings")),
            supply.copy(intent = supply.intent.copy(amount = BigInteger.ONE)),
            collateral.copy(intent = collateral.intent.copy(market = keys.getValue("other"))),
            borrow.copy(intent = borrow.intent.copy(amount = BigInteger.ONE)),
            release.copy(intent = release.intent.copy(amount = BigInteger.ONE)),
            settlement.copy(intent = settlement.intent.copy(settlement = settlement.intent.settlement.reversed())),
            settlement.copy(intent = settlement.intent.copy(settlement = settlement.intent.settlement.dropLast(1))),
            withdrawal.copy(intent = withdrawal.intent.copy(recipient = member)),
        ).forEach { altered ->
            val result = runCatching { verifyWalletTransaction(wire(altered), altered) }
            assertTrue("Accepted altered ${altered.action} intent", result.isFailure)
        }
    }

    @Test
    fun rejectsWrongSquadsActionAndProposalOrAllowanceIdentity() = runBlocking {
        val wrongVote = review("Reject").copy(action = FamilyAction.Approve)
        val execution = review("Execute")
        val allowance = review("Limit")
        val replacement = review("ReplaceLimitAddFirst")
        val removal = review("RemoveAdministrator")
        val threshold = review("SetApprovalThreshold")
        listOf(
            wrongVote,
            execution.copy(intent = execution.intent.copy(index = index + BigInteger.ONE)),
            allowance.copy(intent = allowance.intent.copy(period = SpendingPeriod.Day)),
            allowance.copy(intent = allowance.intent.copy(recipients = setOf(member))),
            allowance.copy(intent = allowance.intent.copy(allowance = limit)),
            replacement.copy(intent = replacement.intent.copy(allowance = recipient)),
            removal.copy(intent = removal.intent.copy(member = recipient)),
            removal.copy(intent = removal.intent.copy(newThreshold = 2)),
            threshold.copy(intent = threshold.intent.copy(newThreshold = 3)),
        ).forEach { altered ->
            val result = runCatching { verifyWalletTransaction(wire(altered), altered) }
            assertTrue("Accepted altered ${altered.action} intent", result.isFailure)
        }
    }

    private fun review(name: String): TransactionReview {
        val (_, proposal, transaction) = fixtures.first { it.startsWith("$name\t") }.split('\t')
        val replacesAllowance = name.startsWith("ReplaceLimit")
        val revokesWallet = name.startsWith("RevokeWallet")
        val action = when {
            replacesAllowance -> FamilyAction.Limit
            revokesWallet -> FamilyAction.Revoke
            name == "TrackedDirectPay" -> FamilyAction.DirectPay
            else -> FamilyAction.valueOf(name)
        }
        val intent = when (action) {
            FamilyAction.Fund -> TransactionIntent(amount = amount, vault = "savings")
            FamilyAction.FundSol, FamilyAction.Move -> TransactionIntent(amount = amount, vault = "credit")
            FamilyAction.Pay -> TransactionIntent(amount = amount, recipient = member, activeAllowances = setOf(limit))
            FamilyAction.DirectPay -> TransactionIntent(amount = amount, recipient = recipient,
                trackedRequestId = requestId.takeIf { name == "TrackedDirectPay" })
            FamilyAction.Settle -> TransactionIntent(settlement = listOf(
                SettlementPayment(member, BigInteger.valueOf(100_000)), SettlementPayment(recipient, BigInteger.valueOf(150_000)),
            ))
            FamilyAction.WithdrawSol -> TransactionIntent(amount = amount, recipient = recipient, vault = "spending")
            FamilyAction.ShareYield -> TransactionIntent(amount = amount)
            FamilyAction.Supply, FamilyAction.Collateralize, FamilyAction.Borrow, FamilyAction.Repay ->
                TransactionIntent(amount = amount, market = market)
            FamilyAction.Redeem -> TransactionIntent(amount = amount, market = market, withdrawalRate = "0.99901".toBigDecimal())
            FamilyAction.Release -> TransactionIntent(amount = MaxTokenAmount, market = market)
            FamilyAction.Limit -> TransactionIntent(amount = amount, member = member, period = SpendingPeriod.Month,
                recipients = setOf(recipient), allowance = limit.takeIf { replacesAllowance })
            FamilyAction.Revoke -> if (revokesWallet) {
                TransactionIntent(member = member, revokedAllowances = setOf(limit, keys.getValue("newLimit")),
                    threshold = if (name.endsWith("Proposal")) 2 else 1)
            } else TransactionIntent(allowance = limit)
            FamilyAction.AddAdministrator -> TransactionIntent(member = member)
            FamilyAction.RemoveAdministrator -> TransactionIntent(member = member, threshold = 2, newThreshold = 1)
            FamilyAction.SetApprovalThreshold -> TransactionIntent(threshold = 2, newThreshold = 1)
            FamilyAction.Approve, FamilyAction.Reject, FamilyAction.Cancel, FamilyAction.Execute -> TransactionIntent(index = index)
            else -> TransactionIntent()
        }
        return TransactionReview(action, keys.getValue("wallet"), keys.getValue("family"), transaction, BigInteger.ZERO,
            name, 0, proposal.takeUnless { it == "-" }, 0, intent)
    }

    private fun wire(review: TransactionReview) = Base64.getDecoder().decode(review.transactionBase64)
}
