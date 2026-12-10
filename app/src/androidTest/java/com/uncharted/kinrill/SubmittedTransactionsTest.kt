package com.uncharted.kinrill

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.uncharted.kinrill.data.SubmittedTransaction
import com.uncharted.kinrill.data.SubmittedTransactions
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
            restored.remove(create)
            assertEquals(listOf(pay), store.list("alice"))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
