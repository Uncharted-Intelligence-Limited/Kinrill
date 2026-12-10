package com.uncharted.kinrill

import com.uncharted.kinrill.domain.Devnet
import com.uncharted.kinrill.domain.DevnetUsdcMint
import com.uncharted.kinrill.domain.FamilyAlertPage
import com.uncharted.kinrill.domain.FamilyLink
import com.uncharted.kinrill.domain.IncomingLink
import com.uncharted.kinrill.domain.KinrillAppLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class IncomingLinkTest {
    private val address = "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr"
    private val identity = "https://REVIEW.kinrill.test/wallet/"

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
    fun invitationReplyInsistsOnItsOwnFamilyAndSupportsAndroidAppLinks() {
        val family = "2z8RWK6y8K2HHa7Foa8EvasnuyMMcXzRmpxyeaxxFBDX"
        val reply = FamilyLink(FamilyLink.Kind.Member, address, targetFamily = family)
        val code = reply.encode()
        val shared = KinrillAppLinks.forSharing(code, identity)
        val parsed = IncomingLink.parse(shared, identity) as IncomingLink.Code
        assertEquals(reply, parsed.link)
        assertEquals(family, parsed.family)
        assertFalse(parsed.needsCurrentFamily)
        listOf(
            code.substringBefore("&family="),
            code.replace("member=$address", "address=$address"),
            "$code&address=$address",
            "$code&family=$family",
            "$code&member=$address",
            code.replace("family=$family", "family=invalid"),
            code.replace("://member?", "://pay?"),
        ).forEach { value ->
            assertThrows(IllegalArgumentException::class.java) { IncomingLink.parse(value, identity) }
        }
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
    fun wrapsEveryFamilyCodeAtTheIdentityOriginAndKeepsItsFieldsOutOfTheQuery() {
        val links = listOf(
            FamilyLink(FamilyLink.Kind.Family, address),
            FamilyLink(FamilyLink.Kind.Member, address),
            FamilyLink(FamilyLink.Kind.Pay, address, "12.500001"),
        )
        for (link in links) {
            val code = link.encode()
            val shared = KinrillAppLinks.forSharing(code, identity)
            assertEquals("https://review.kinrill.test/link/${link.kind.segment}#${code.substringAfter('?')}", shared)
            assertEquals(IncomingLink.Code(link), IncomingLink.parse(shared, identity))
            assertEquals(IncomingLink.Code(link), IncomingLink.parse(shared.replaceFirst("https:", "http:"), identity))
            assertEquals(code, KinrillAppLinks.forSharing(code, "https://kinrill.local"))
            assertEquals(code, KinrillAppLinks.forSharing(code, "https://review.kinrill.test:4443"))
        }
    }

    @Test
    fun sharedLinksRequireTheConfiguredHostAnExactPathAndOneFragment() {
        val shared = KinrillAppLinks.forSharing(FamilyLink(FamilyLink.Kind.Family, address).encode(), identity)
        listOf(
            shared.replace("review.kinrill.test", "review.kinrill.test.bad.test"),
            shared.replace("review.kinrill.test", "elsewhere.test@review.kinrill.test"),
            shared.replace("review.kinrill.test", "review.kinrill.test:4443"),
            shared.replace("/family#", "/family/extra#"),
            shared.replace("/family#", "/%66amily#"),
            shared.replace("#", "?"),
            shared.replace("#", "?extra=field#"),
            shared.replace("solana%3Adevnet", "solana%3Amainnet"),
            shared.substringBefore('#'),
        ).forEach { value ->
            assertThrows(IllegalArgumentException::class.java) { IncomingLink.parse(value, identity) }
        }
    }

    @Test
    fun notificationLinksKeepTheFamilyAndOpenOnlyKnownAlertPages() {
        for (page in FamilyAlertPage.entries) {
            val alert = IncomingLink.Alert(address, page)
            assertEquals(alert, IncomingLink.parse(alert.encode()))
            assertFalse(alert.needsCurrentFamily)
        }
        val credit = IncomingLink.Alert(address, FamilyAlertPage.Credit).encode()
        listOf(
            credit.replace("/credit?", "/pay?"),
            credit.replace("alert/", "alert:443/"),
            credit.replace("solana%3Adevnet", "solana%3Amainnet"),
            "$credit#extra",
            "$credit&address=$address",
        ).forEach { value ->
            assertThrows(IllegalArgumentException::class.java) { IncomingLink.parse(value) }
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
