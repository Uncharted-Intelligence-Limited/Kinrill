package com.uncharted.kinrill.domain

import com.uncharted.kinrill.BuildConfig
import java.net.URI

internal sealed interface IncomingLink {
    val title: String
    val needsCurrentFamily: Boolean

    data class Code(val link: FamilyLink) : IncomingLink {
        override val title = when (link.kind) {
            FamilyLink.Kind.Family -> "Family invitation"
            FamilyLink.Kind.Member -> "Member wallet"
            FamilyLink.Kind.Pay -> if (link.merchant == null) "Payment request" else "Solana Pay transfer"
        }
        override val needsCurrentFamily = link.kind != FamilyLink.Kind.Family
    }

    data class Approval(val request: PaymentApproval) : IncomingLink {
        override val title = "Payment approval request"
        override val needsCurrentFamily = false
    }

    companion object {
        fun parse(raw: String, identityUrl: String = BuildConfig.IDENTITY_URL): IncomingLink {
            require(raw.length <= 1600) { "This link is too long." }
            val value = raw.trim()
            val uri = runCatching { URI(value) }.getOrElse { throw IllegalArgumentException("This code is invalid.") }
            if (uri.scheme.equals("solana", ignoreCase = true)) return Code(decodeSolanaPayCode(uri))
            if (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) {
                return parseNative(URI(KinrillAppLinks.toNative(uri, identityUrl)))
            }
            return parseNative(uri)
        }

        private fun parseNative(uri: URI): IncomingLink {
            require(isKinrillLinkScheme(uri.scheme)) { "Open a Kinrill invitation or a Devnet USDC payment code." }
            return if (uri.host == "approval") Approval(PaymentApproval.parse(uri.toString()))
            else Code(FamilyLink.decode(uri.toString()))
        }
    }
}
