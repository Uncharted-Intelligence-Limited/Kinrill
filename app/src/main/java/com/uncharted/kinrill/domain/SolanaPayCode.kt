package com.uncharted.kinrill.domain

import com.solana.publickey.SolanaPublicKey
import java.net.URI
import java.net.URLDecoder

private val supportedTransferFields = setOf("spl-token", "amount", "label", "message")

internal fun decodeSolanaPayCode(uri: URI): FamilyLink {
    require(uri.isOpaque && uri.rawFragment == null) { "Use a static Solana Pay transfer code." }
    val recipient = uri.rawSchemeSpecificPart.substringBefore('?')
    require(runCatching { SolanaPublicKey.from(recipient).base58() }.getOrNull() == recipient) {
        "Use a Solana Pay transfer code with a recipient wallet address."
    }
    val fields = mutableMapOf<String, String>()
    for (parameter in uri.rawSchemeSpecificPart.substringAfter('?', "").split('&')) {
        if (parameter.isEmpty()) continue
        val (name, value) = parameter.split('=', limit = 2).let { parts ->
            require(parts.size == 2) { "A payment field is missing its value." }
            URLDecoder.decode(parts[0], Charsets.UTF_8.name()) to URLDecoder.decode(parts[1], Charsets.UTF_8.name())
        }
        require(name in supportedTransferFields) {
            "This QR requires checkout features Kinrill cannot process. Ask for a simple Devnet USDC transfer code."
        }
        require(fields.put(name, value) == null) { "This payment code repeats a field." }
    }
    require(fields["spl-token"] == DevnetUsdcMint) { "Kinrill accepts Circle Devnet USDC for this payment." }
    val amount = fields["amount"]?.also { requested ->
        require(requested == requested.trim()) { "The payment amount is invalid." }
        parseAmount(requested, UsdcDecimals)
    }
    return FamilyLink(
        kind = FamilyLink.Kind.Pay,
        address = recipient,
        amount = amount,
        merchant = FamilyLink.MerchantDetails(fields["label"]?.takeIf(String::isNotBlank), fields["message"]?.takeIf(String::isNotBlank)),
    )
}
