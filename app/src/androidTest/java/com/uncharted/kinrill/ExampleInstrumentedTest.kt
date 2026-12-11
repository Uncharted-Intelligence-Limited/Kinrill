package com.uncharted.kinrill

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.uncharted.kinrill.domain.IncomingLink
import com.uncharted.kinrill.domain.KinrillAppLinks
import com.uncharted.kinrill.domain.PaymentApproval

import org.junit.Test
import org.junit.runner.RunWith

import org.junit.Assert.*

/**
 * Instrumented test, which will execute on an Android device.
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
@RunWith(AndroidJUnit4::class)
class ExampleInstrumentedTest {
    @Test
    fun useAppContext() {
        // Context of the app under test.
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.uncharted.kinrill", appContext.packageName)
    }

    @Test
    fun approvalLinkKeepsTheOriginalWalletMessageAndSignature() {
        val identity = "https://review.kinrill.test"
        val wallet = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
        val request = PaymentApproval(wallet, wallet, wallet, 12_500_001.toBigInteger(), signature = "fake-signature")
        val credit = request.copy(sharedWithAdmins = true, creditRequested = true)
        assertEquals(request.id(), credit.id())
        assertTrue(credit.message().decodeToString().endsWith("Ask the family to consider borrowing USDC to fund this payment."))
        for (original in listOf(request, credit)) {
            val shared = KinrillAppLinks.forSharing(original.link(), identity)
            assertTrue(shared.startsWith("$identity/link/approval#payload="))
            val decoded = IncomingLink.parse(shared, identity) as IncomingLink.Approval
            assertEquals(original, decoded.request)
            assertArrayEquals(original.message(), decoded.request.message())
        }
    }
}
