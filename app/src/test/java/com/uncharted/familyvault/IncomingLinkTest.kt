package com.uncharted.familyvault

import com.uncharted.familyvault.domain.Devnet
import com.uncharted.familyvault.domain.FamilyLink
import com.uncharted.familyvault.domain.IncomingLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IncomingLinkTest {
    private val address = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"

    @Test
    fun routesExistingInvitationsMemberAddressesAndPayments() {
        val invitation = IncomingLink.parse(FamilyLink(FamilyLink.Kind.Family, address).encode())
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
        listOf(invitation.replace("familyvault:", "https:"), wrongNetwork, "familyvault://other?$address").forEach {
            assertTrue(runCatching { IncomingLink.parse(it) }.isFailure)
        }
    }
}
