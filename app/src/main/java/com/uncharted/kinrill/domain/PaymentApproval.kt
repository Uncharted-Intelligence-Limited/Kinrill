package com.uncharted.kinrill.domain

import android.util.Base64
import org.json.JSONObject
import java.math.BigInteger
import java.net.URI
import java.util.UUID

data class PaymentApproval(
    val family: String,
    val requester: String,
    val recipient: String,
    val amount: BigInteger,
    val expires: Long = System.currentTimeMillis() / 1000 + 43_200,
    val nonce: String = UUID.randomUUID().toString(),
    val signature: String = "",
    val receiptAttribution: Boolean = true,
) {
    fun message(): ByteArray = listOf(
        if (receiptAttribution) "Kinrill payment approval v2" else "Kinrill payment approval v1",
        Devnet, family, requester, recipient, amount.toString(), expires.toString(), nonce,
    ).joinToString("\n").encodeToByteArray()

    fun toJson(): JSONObject = JSONObject()
        .put("family", family).put("requester", requester).put("recipient", recipient)
        .put("amount", amount.toString()).put("expires", expires.toString()).put("nonce", nonce).put("signature", signature)
        .apply { if (receiptAttribution) put("receiptAttribution", true) }

    fun link(): String = "$KinrillLinkScheme://approval?payload=" + Base64.encodeToString(toJson().toString().encodeToByteArray(), flags)

    companion object {
        private const val flags = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

        fun parse(link: String): PaymentApproval {
            val uri = URI(link)
            val query = uri.rawQuery?.takeIf { it.startsWith("payload=") } ?: error("The approval code is incomplete.")
            val payload = query.removePrefix("payload=")
            require(isKinrillLinkScheme(uri.scheme) && uri.host == "approval" && uri.path.isNullOrEmpty() &&
                uri.userInfo == null && uri.port == -1 && uri.fragment == null && Regex("[A-Za-z0-9_-]{1,1200}").matches(payload)) {
                "The approval code is invalid."
            }
            return fromJson(JSONObject(Base64.decode(payload, flags).decodeToString()))
        }

        internal fun fromJson(value: JSONObject) = PaymentApproval(value.getString("family"), value.getString("requester"), value.getString("recipient"),
            value.getString("amount").toBigInteger(), value.getString("expires").toLong(), value.getString("nonce"), value.getString("signature"),
            value.optBoolean("receiptAttribution"))
    }
}

data class ReceivedPaymentRequest(val id: String, val approval: PaymentApproval)

data class SentPaymentRequest(val id: String, val approval: PaymentApproval)

enum class PaymentRequestPhase(val code: String, val label: String) {
    Waiting("waiting", "Waiting for a proposal"),
    Voting("voting", "Waiting for administrator approvals"),
    Approved("approved", "Approved · awaiting payment"),
    Paid("paid", "Payment confirmed on Devnet"),
    Rejected("rejected", "Rejected by administrators"),
    Cancelled("cancelled", "Proposal cancelled"),
    Stale("stale", "Proposal became stale after a family rule change"),
    Expired("expired", "Request expired"),
    Unavailable("unavailable", "Request status is unavailable"),
}

data class PaymentRequestStatus(val phase: PaymentRequestPhase, val proposal: String?)

data class SentPaymentCheck(val id: String, val status: PaymentRequestStatus? = null)

private const val Ed25519SignatureSize = 64

internal fun walletMessageSignature(message: ByteArray, signedPayload: ByteArray): ByteArray {
    if (signedPayload.size == Ed25519SignatureSize) return signedPayload
    // MWA appends the signature to the original message for a single signing address.
    require(signedPayload.size == message.size + Ed25519SignatureSize && message.indices.all { message[it] == signedPayload[it] }) {
        "The wallet returned an unexpected signed message."
    }
    return signedPayload.copyOfRange(message.size, signedPayload.size)
}

internal data class PaymentFunding(
    val gap: BigInteger?,
    val moveFromCredit: BigInteger?,
    val borrowAfterMovingCredit: BigInteger?,
)

internal fun paymentFunding(amount: BigInteger, spending: BigInteger?, credit: BigInteger?): PaymentFunding {
    val gap = spending?.let { (amount - it).max(BigInteger.ZERO) }
    val readyToMove = credit?.let { gap?.min(it) }
    val leftAfterCredit = if (gap != null && readyToMove != null) gap - readyToMove else null
    return PaymentFunding(gap, readyToMove, leftAfterCredit)
}
