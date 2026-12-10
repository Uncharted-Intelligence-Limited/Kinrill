package com.uncharted.kinrill

import com.uncharted.kinrill.domain.Devnet
import com.uncharted.kinrill.domain.DevnetUsdcMint
import com.uncharted.kinrill.domain.FamilyLink
import com.uncharted.kinrill.domain.IncomingLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class IncomingLinkTest {
    private val address = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"

    @Test
    fun routesExistingInvitationsMemberAddressesAndPayments() {
        val invitationUrl = FamilyLink(FamilyLink.Kind.Family, address).encode()
        assertTrue(invitationUrl.startsWith("kinrill://family?"))
        val invitation = IncomingLink.parse(invitationUrl)
        assertEquals(invitation, IncomingLink.parse(invitationUrl.replaceFirst("kinrill:", "familyvault:")))
        val member = IncomingLink.parse(FamilyLink(FamilyLink.Kind.Member, address).encode())
        val payment = IncomingLink.parse(FamilyLink(FamilyLink.Kind.Pay, address, "1.25").encode())
        assertFalse(invitation.needsCurrentFamily)
        assertTrue(member.needsCurrentFamily)
        assertEquals(FamilyLink(FamilyLink.Kind.Pay, address, "1.25"), (payment as IncomingLink.Code).link)
    }

    @Test
    fun rejectsAnUnknownOriginOrNetworkBeforeOpeningAWallet() {
        val invitation = FamilyLink(FamilyLink.Kind.Family, address).encode()
        val wrongNetwork = invitation.replace(Devnet.replace(":", "%3A"), "solana%3Amainnet")
        listOf(invitation.replace("kinrill:", "https:"), wrongNetwork, "kinrill://other?$address").forEach {
            assertTrue(runCatching { IncomingLink.parse(it) }.isFailure)
        }
    }

    @Test
    fun opensStaticSolanaPayCodesWithFixedOrEnteredAmounts() {
        val code = "solana:$address?spl-token=$DevnetUsdcMint"
        val fixed = IncomingLink.parse("$code&amount=1.25&label=Corner%20Store&message=Tea%20%26%20cake") as IncomingLink.Code
        assertEquals(FamilyLink(FamilyLink.Kind.Pay, address, "1.25", FamilyLink.MerchantDetails("Corner Store", "Tea & cake")), fixed.link)
        assertTrue(fixed.needsCurrentFamily)
        val openAmount = IncomingLink.parse(code) as IncomingLink.Code
        assertEquals(FamilyLink(FamilyLink.Kind.Pay, address, merchant = FamilyLink.MerchantDetails(null, null)), openAmount.link)
    }

    @Test
    fun refusesSolanaPayCodesWithAnUnsupportedMintOrCheckoutFields() {
        val base = "solana:$address?spl-token=$DevnetUsdcMint"
        listOf(
            "solana:$address?amount=1",
            "solana:https%3A%2F%2Fmerchant.example%2Finvoice",
            "solana:${"z".repeat(32)}?spl-token=$DevnetUsdcMint",
            "solana:$address?spl-token=EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v",
            "$base&amount=0.0000001",
            "$base&amount=1&%61mount=2",
            "$base&reference=$address",
            "$base&memo=invoice",
            "$base&redirect=https%3A%2F%2Fmerchant.example",
            "$base#ignored",
        ).forEach { value ->
            assertThrows(IllegalArgumentException::class.java) { IncomingLink.parse(value) }
        }
    }
}
