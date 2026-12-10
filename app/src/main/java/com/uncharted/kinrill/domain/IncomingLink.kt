package com.uncharted.kinrill.domain

import java.net.URI

internal sealed interface IncomingLink {
    val title: String
    val needsCurrentFamily: Boolean

    data class Code(val link: FamilyLink) : IncomingLink {
        override val title = when (link.kind) {
            FamilyLink.Kind.Family -> "Family invitation"
            FamilyLink.Kind.Member -> "Member wallet"
            FamilyLink.Kind.Pay -> "Payment request"
        }
        override val needsCurrentFamily = link.kind != FamilyLink.Kind.Family
    }

    data class Approval(val request: PaymentApproval) : IncomingLink {
        override val title = "Payment approval request"
        override val needsCurrentFamily = false
    }

    companion object {
        fun parse(raw: String): IncomingLink {
            require(raw.length <= 1600) { "This Kinrill link is too long." }
            val value = raw.trim()
            val uri = runCatching { URI(value) }.getOrElse { throw IllegalArgumentException("This Kinrill code is invalid.") }
            require(isKinrillLinkScheme(uri.scheme)) { "Open a Kinrill invitation or payment code." }
            return if (uri.host == "approval") Approval(PaymentApproval.parse(value))
            else Code(FamilyLink.decode(value))
        }
    }
}
