package com.uncharted.kinrill.domain

import com.uncharted.kinrill.BuildConfig
import java.net.URI

internal sealed interface IncomingLink {
    val title: String
    val needsCurrentFamily: Boolean

    data class Code(val link: FamilyLink) : IncomingLink {
        override val title = when (link.kind) {
            FamilyLink.Kind.Family -> "Family invitation"
            FamilyLink.Kind.Member -> if (link.targetFamily == null) "Member wallet" else "Allowance invitation reply"
            FamilyLink.Kind.Pay -> if (link.merchant == null) "Payment request" else "Solana Pay transfer"
        }
        val family = if (link.kind == FamilyLink.Kind.Family) link.address else link.targetFamily
        override val needsCurrentFamily = family == null
    }

    data class Approval(val request: PaymentApproval) : IncomingLink {
        override val title = "Payment approval request"
        override val needsCurrentFamily = false
    }

    data class Alert(val family: String, val page: FamilyAlertPage) : IncomingLink {
        override val title = "Family alert"
        override val needsCurrentFamily = false

        fun encode() = FamilyLink(FamilyLink.Kind.Family, family).encode()
            .replaceFirst("://family?", "://alert/${page.path}?")

        companion object {
            fun decode(uri: URI): Alert {
                val page = FamilyAlertPage.entries.firstOrNull { uri.rawPath == "/${it.path}" }
                require(page != null && uri.port == -1 && uri.rawUserInfo == null && uri.rawFragment == null) {
                    "The notification link is invalid."
                }
                val family = FamilyLink.decode("$KinrillLinkScheme://family?${uri.rawQuery.orEmpty()}")
                return Alert(family.address, page)
            }
        }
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
            return when (uri.host) {
                "approval" -> Approval(PaymentApproval.parse(uri.toString()))
                "alert" -> Alert.decode(uri)
                else -> Code(FamilyLink.decode(uri.toString()))
            }
        }
    }
}

enum class FamilyAlertPage(val path: String) {
    Budget("budget"), Credit("credit"), PaymentRequests("requests"), Proposals("proposals"),
}
