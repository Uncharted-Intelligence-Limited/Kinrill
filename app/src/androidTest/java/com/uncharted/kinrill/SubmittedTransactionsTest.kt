package com.uncharted.kinrill

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.uncharted.kinrill.data.SubmittedTransaction
import com.uncharted.kinrill.data.SubmittedTransactions
import com.uncharted.kinrill.data.SubmissionOutcome
import com.uncharted.kinrill.data.SubmissionRecovery
import com.uncharted.kinrill.domain.FamilyAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SubmittedTransactionsTest {
    @Test
    fun keepsAnUnsignedHandoffAcrossReopenAndBlocksOnlyItsDuplicateOperation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "submissions-test-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val transfer = SubmittedTransaction(null, "alice", "family", "family", FamilyAction.Pay, 200,
                recovery = SubmissionRecovery("a".repeat(64), 120, "same-payment"))
            val duplicate = transfer.copy(lastValidBlockHeight = 220,
                recovery = SubmissionRecovery("b".repeat(64), 150, "same-payment"))
            val another = transfer.copy(lastValidBlockHeight = 225,
                recovery = SubmissionRecovery("c".repeat(64), 150, "another-payment"))
            assertTrue(SubmittedTransactions(preferences).saveBeforeHandoff(transfer))

            val reopened = SubmittedTransactions(context.getSharedPreferences(name, Context.MODE_PRIVATE))
            assertEquals(listOf(transfer), reopened.list("alice"))
            assertTrue(runCatching { reopened.saveBeforeHandoff(duplicate) }.isFailure)
            assertTrue(reopened.saveBeforeHandoff(another))
            reopened.finish(transfer.copy(signature = "4".repeat(88)), SubmissionOutcome.Confirmed)
            assertEquals(2, reopened.list("alice").size)
            val confirmed = reopened.list("alice").single { it.outcome == SubmissionOutcome.Confirmed }
            assertEquals("4".repeat(88), confirmed.receipt().signature)
            assertTrue(reopened.saveBeforeHandoff(duplicate))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun recoversSubmittedTransactionsForTheirOriginalWallet() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "submissions-test-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val create = SubmittedTransaction("one", "alice", "new-family", null, FamilyAction.Create, 200)
            val pay = SubmittedTransaction("two", "alice", "existing-family", "existing-family", FamilyAction.DirectPay, 100, "request-id")
            val repay = SubmittedTransaction("three", "bob", "another-family", "another-family", FamilyAction.Repay, 300)
            val store = SubmittedTransactions(preferences)
            listOf(pay, create, repay).forEach(store::save)

            val restored = SubmittedTransactions(context.getSharedPreferences(name, Context.MODE_PRIVATE))
            assertEquals(listOf(create, pay), restored.list("alice"))
            assertEquals(listOf(repay), restored.list("bob"))
            assertTrue(create.belongsInActivity(null))
            assertTrue(create.belongsInActivity("new-family"))
            assertFalse(create.belongsInActivity("existing-family"))
            assertTrue(pay.belongsInActivity("existing-family"))
            assertFalse(pay.belongsInActivity("new-family"))
            restored.finish(create, SubmissionOutcome.Confirmed)
            assertEquals(listOf(create.copy(outcome = SubmissionOutcome.Confirmed), pay), store.list("alice"))
            assertEquals("Confirmed", store.list("alice").first().receipt().status)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun capsCompletedReceiptsWithoutDiscardingWaitingTransactions() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "submissions-test-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val store = SubmittedTransactions(preferences)
            val pending = SubmittedTransaction("pending", "alice", "family", "family", FamilyAction.Pay, 1)
            store.save(pending)
            repeat(26) { index ->
                val proposal = SubmittedTransaction(
                    "processed-$index", "alice", "family", "family", FamilyAction.Borrow, (index + 2).toLong(),
                    proposalIndex = "15", submittedAt = 1_800_000_000L,
                )
                store.finish(proposal, SubmissionOutcome.Expired)
            }

            val restored = SubmittedTransactions(context.getSharedPreferences(name, Context.MODE_PRIVATE)).list("alice")
            assertEquals(25, restored.size)
            assertEquals(pending, restored.last())
            val latest = restored.first().receipt()
            assertEquals("Proposal #15 · Borrow USDC", latest.title)
            assertEquals("Expired", latest.status)
            assertEquals(1_800_000_000L, latest.submittedAtSeconds)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
