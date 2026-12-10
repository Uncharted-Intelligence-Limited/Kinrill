package com.uncharted.familyvault

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.uncharted.familyvault.data.SubmittedTransaction
import com.uncharted.familyvault.data.SubmittedTransactions
import com.uncharted.familyvault.domain.FamilyAction
import org.junit.Assert.assertEquals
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
            val pay = SubmittedTransaction("two", "alice", "existing-family", "existing-family", FamilyAction.Pay, 100)
            val repay = SubmittedTransaction("three", "bob", "another-family", "another-family", FamilyAction.Repay, 300)
            val store = SubmittedTransactions(preferences)
            listOf(pay, create, repay).forEach(store::save)

            val restored = SubmittedTransactions(context.getSharedPreferences(name, Context.MODE_PRIVATE))
            assertEquals(listOf(create, pay), restored.list("alice"))
            assertEquals(listOf(repay), restored.list("bob"))
            restored.remove(create)
            assertEquals(listOf(pay), store.list("alice"))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
