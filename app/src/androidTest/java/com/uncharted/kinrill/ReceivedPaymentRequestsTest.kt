package com.uncharted.kinrill

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.uncharted.kinrill.data.ReceivedPaymentRequests
import com.uncharted.kinrill.domain.InboxAccess
import com.uncharted.kinrill.domain.PaymentApproval
import com.uncharted.kinrill.domain.ReceivedPaymentRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigInteger
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ReceivedPaymentRequestsTest {
    @Test
    fun sharedInboxCombinesDeliveryAndQrAndPreservesDismissalsPerWallet() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "shared-payment-inbox-test-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val store = ReceivedPaymentRequests(prefs)
            val approval = PaymentApproval("family", "member", "recipient", BigInteger.valueOf(100), sharedWithAdmins = true)
            val delivered = ReceivedPaymentRequest(approval.id(), approval)
            val access = InboxAccess("family", "admin", signature = "test-signature")
            store.saveAccess(access)
            assertEquals(access, store.access("admin", "family"))
            assertNull(store.access("admin", "other-family"))
            assertNull(store.access("co-admin", "family"))
            store.saveAccess(access.copy(expires = 1))
            assertNull(store.access("admin", "family"))

            assertTrue(store.receive("admin", delivered))
            assertEquals(listOf(delivered), store.list("admin", "family", listOf(delivered)))
            store.remove("admin", "family", delivered.id, shared = true)
            assertTrue(store.list("admin", "family", listOf(delivered)).isEmpty())
            assertEquals(listOf(delivered), store.list("co-admin", "family", listOf(delivered)))
            assertTrue(store.receive("admin", delivered))
            assertEquals(listOf(delivered), store.list("admin", "family", listOf(delivered)))
            store.markProposalCreated("admin", "family", delivered.id)
            assertTrue(store.list("admin", "family", listOf(delivered)).isEmpty())
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun restoredInboxKeepsDistinctRequestsAndDoesNotReopenAConfirmedProposal() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "payment-inbox-test-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val store = ReceivedPaymentRequests(prefs)
            val approval = PaymentApproval("family", "member", "recipient", BigInteger.valueOf(100), signature = "test-signature")
            val first = ReceivedPaymentRequest("a".repeat(64), approval)
            val second = ReceivedPaymentRequest("b".repeat(64), approval.copy(expires = approval.expires + 30))
            assertTrue(store.receive("admin", first))
            assertTrue(store.receive("admin", first))
            assertTrue(store.receive("admin", second))

            val restored = ReceivedPaymentRequests(context.getSharedPreferences(name, Context.MODE_PRIVATE))
            assertEquals(listOf(first, second), restored.list("admin", "family"))
            assertEquals(emptyList<ReceivedPaymentRequest>(), restored.list("co-admin", "family"))
            assertEquals(emptyList<ReceivedPaymentRequest>(), restored.list("admin", "different-family"))
            restored.markProposalCreated("admin", "family", first.id)
            assertFalse(store.receive("admin", first))
            assertEquals(listOf(second), store.list("admin", "family"))
            restored.remove("admin", "family", second.id)
            assertTrue(store.list("admin", "family").isEmpty())
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
