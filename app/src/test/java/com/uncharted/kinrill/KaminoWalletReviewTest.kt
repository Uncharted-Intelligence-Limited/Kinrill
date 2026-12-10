package com.uncharted.kinrill

import com.uncharted.kinrill.domain.FamilyAction
import com.uncharted.kinrill.domain.MaxTokenAmount
import com.uncharted.kinrill.domain.SpendingPeriod
import com.uncharted.kinrill.domain.TransactionIntent
import com.uncharted.kinrill.domain.TransactionReview
import com.uncharted.kinrill.domain.verifyWalletTransaction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.util.Base64

class KaminoWalletReviewTest {
    private val reviews = checkNotNull(javaClass.getResourceAsStream("/kamino-wallet-review.tsv"))
        .bufferedReader().use { it.readLines() }.let { lines ->
            val columns = lines[1].split('\t')
            lines.drop(2).map { row ->
                val values = row.split('\t')
                require(columns.size == values.size)
                review(columns.zip(values).toMap())
            }
        }

    @Test
    fun acceptsUnsignedTransactionsVerifiedByTheDeployedDevnetPrograms() = runBlocking {
        val expectedActions = listOf(
            FamilyAction.Move, FamilyAction.Supply, FamilyAction.Redeem, FamilyAction.Redeem, FamilyAction.Collateralize, FamilyAction.Borrow,
            FamilyAction.Move, FamilyAction.Limit, FamilyAction.Pay, FamilyAction.Move, FamilyAction.Fund, FamilyAction.Repay,
            FamilyAction.Release, FamilyAction.Release,
        )
        assertEquals(expectedActions, reviews.map { it.action }.filterNot { it == FamilyAction.Execute })
        assertEquals(11, reviews.count { it.action == FamilyAction.Execute })
        reviews.forEach { reviewed ->
            try {
                verifyWalletTransaction(wire(reviewed), reviewed)
            } catch (error: Exception) {
                throw AssertionError("Rejected a simulated ${reviewed.action} transaction for proposal ${reviewed.proposalIndex}", error)
            }
        }
    }

    @Test
    fun bindsTheReceivingVaultAndTokenAccountSetupToTheRequestedTransfer() = runBlocking {
        val transfers = reviews.filter { it.action == FamilyAction.Move && it.intent.toVault != null }
        assertEquals(listOf("spending" to "savings", "savings" to "credit"), transfers.map { it.intent.vault to it.intent.toVault })
        for (transfer in transfers) {
            val original = transfer.intent
            val wrongDestination = listOf("spending", "savings", "credit").single { it != original.vault && it != original.toVault }
            for (intent in listOf(original.copy(toVault = wrongDestination), original.copy(toVault = original.vault),
                original.copy(toVault = null), original.copy(vault = wrongDestination))) {
                assertTrue("Accepted a different family transfer in proposal ${transfer.proposalIndex}",
                    runCatching { verifyWalletTransaction(wire(transfer), transfer.copy(intent = intent)) }.isFailure)
            }
        }
    }

    @Test
    fun rejectsChangedTransferAmountsPaymentRecipientsAndWithdrawalSelections() = runBlocking {
        reviews.filter { it.intent.amount != null }.forEach { reviewed ->
            val differentAmount = if (reviewed.intent.amount == MaxTokenAmount) BigInteger.ONE
            else requireNotNull(reviewed.intent.amount) + BigInteger.valueOf(100)
            val changed = reviewed.copy(intent = reviewed.intent.copy(amount = differentAmount))
            assertTrue("Accepted a different ${reviewed.action} amount",
                runCatching { verifyWalletTransaction(wire(reviewed), changed) }.isFailure)
        }
        val payment = reviews.single { it.action == FamilyAction.Pay }
        val changed = payment.copy(intent = payment.intent.copy(recipient = payment.wallet))
        assertTrue("Accepted a different payment recipient",
            runCatching { verifyWalletTransaction(wire(payment), changed) }.isFailure)
    }

    @Test
    fun requiresTheQuotedRateAndBindsPartialWithdrawalsToTheirRequestedAmount() = runBlocking {
        val withdrawals = reviews.filter { it.action in setOf(FamilyAction.Redeem, FamilyAction.Release) && it.intent.amount != MaxTokenAmount }
        assertEquals(2, withdrawals.size)
        withdrawals.forEach { reviewed ->
            val intent = reviewed.intent
            val rate = requireNotNull(intent.withdrawalRate)
            listOf(
                intent.copy(withdrawalRate = null),
                intent.copy(withdrawalRate = rate.negate()),
                intent.copy(withdrawalRate = rate.movePointRight(1)),
                intent.copy(amount = MaxTokenAmount),
            ).forEach { altered ->
                assertTrue("Accepted incorrect ${reviewed.action} terms",
                    runCatching { verifyWalletTransaction(wire(reviewed), reviewed.copy(intent = altered)) }.isFailure)
            }
        }
    }

    private fun review(fields: Map<String, String>): TransactionReview {
        fun value(key: String) = fields.getValue(key).takeUnless { it == "-" }
        val action = FamilyAction.entries.single { it.name.equals(fields.getValue("action"), ignoreCase = true) }
        val intent = TransactionIntent(
            amount = value("amount")?.toBigInteger(), vault = value("vault"), index = value("index")?.toBigInteger(),
            market = value("market"), member = value("member"), recipient = value("recipient"),
            recipients = value("recipients")?.split(',')?.toSet().orEmpty(), period = value("period")?.let(SpendingPeriod::valueOf),
            activeAllowances = setOfNotNull(value("activeAllowance")),
            withdrawalRate = value("withdrawalRate")?.toBigDecimal(),
            toVault = value("toVault"),
        )
        return TransactionReview(action, fields.getValue("wallet"), fields.getValue("family"), fields.getValue("transaction"),
            fields.getValue("feeLamports").toBigInteger(), action.title, fields.getValue("minContextSlot").toInt(),
            value("proposalIndex"), fields.getValue("lastValidBlockHeight").toLong(), intent)
    }

    private fun wire(review: TransactionReview) = Base64.getDecoder().decode(review.transactionBase64)
}
