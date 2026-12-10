package com.uncharted.kinrill

import com.uncharted.kinrill.domain.Devnet
import com.uncharted.kinrill.domain.FamilyLink
import com.uncharted.kinrill.domain.IncomingLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
