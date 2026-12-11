package com.uncharted.kinrill.domain

import android.util.Base64
import org.json.JSONObject
import java.math.BigInteger
import java.net.URI
import java.security.MessageDigest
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
    val sharedWithAdmins: Boolean = false,
    val creditRequested: Boolean = false,
) {
    init {
        require(!creditRequested || sharedWithAdmins && receiptAttribution) { "Credit requests must be shared with family administrators." }
    }

    private fun terms() = listOf(
        Devnet, family, requester, recipient, amount.toString(), expires.toString(), nonce,
    )

    fun message(): ByteArray {
        val label = when {
            creditRequested -> "Kinrill payment approval v4"
            sharedWithAdmins -> "Kinrill payment approval v3"
            receiptAttribution -> "Kinrill payment approval v2"
            else -> "Kinrill payment approval v1"
        }
        val consent = if (sharedWithAdmins) listOf("Share this request with current family administrators.") else emptyList()
        val credit = if (creditRequested) listOf("Ask the family to consider borrowing USDC to fund this payment.") else emptyList()
        return (listOf(label) + terms() + consent + credit).joinToString("\n").encodeToByteArray()
    }

    fun id(): String = MessageDigest.getInstance("SHA-256")
        .digest((listOf("FamilyVault payment approval v1") + terms()).joinToString("\n").encodeToByteArray())
        .joinToString("") { "%02x".format(it) }

    internal fun withdrawalMessage(): ByteArray = listOf(
        "Kinrill withdraw payment request v1", Devnet, family, requester, recipient, amount.toString(), id(),
    ).joinToString("\n").encodeToByteArray()

    internal fun declineMessage(administrator: String): ByteArray = listOf(
        "Kinrill decline payment request v1", Devnet, family, administrator, requester, recipient, amount.toString(), id(),
    ).joinToString("\n").encodeToByteArray()

    fun toJson(): JSONObject = JSONObject()
        .put("family", family).put("requester", requester).put("recipient", recipient)
        .put("amount", amount.toString()).put("expires", expires.toString()).put("nonce", nonce).put("signature", signature)
        .apply {
            if (receiptAttribution) put("receiptAttribution", true)
            if (sharedWithAdmins) put("sharedWithAdmins", true)
            if (creditRequested) put("creditRequested", true)
        }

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
            value.optBoolean("receiptAttribution"), value.optBoolean("sharedWithAdmins"), value.opt("creditRequested") == true)
    }
}

data class ReceivedPaymentRequest(val id: String, val approval: PaymentApproval)

data class SentPaymentRequest(
    val id: String, val approval: PaymentApproval, val inboxDelivered: Boolean = false, val withdrawn: Boolean = false,
)

internal data class InboxAccess(
    val family: String, val wallet: String, val expires: Long = System.currentTimeMillis() / 1000 + 3_600, val signature: String = "",
    val notificationsOnly: Boolean = false,
) {
    fun message(): ByteArray {
        val label = if (notificationsOnly) "Kinrill payment request alerts v1" else "Kinrill family inbox access v1"
        val scope = if (notificationsOnly) "Read pending payment request identifiers only." else "Read family payment requests only."
        return listOf(label, Devnet, family, wallet, expires.toString(), scope).joinToString("\n").encodeToByteArray()
    }

    fun toJson() = JSONObject().put("family", family).put("wallet", wallet).put("expires", expires.toString()).put("signature", signature)
        .put("notificationsOnly", notificationsOnly)

    companion object {
        fun forNotifications(family: String, wallet: String) =
            InboxAccess(family, wallet, System.currentTimeMillis() / 1000 + 7 * 86_400, notificationsOnly = true)

        fun fromJson(value: JSONObject) = InboxAccess(value.getString("family"), value.getString("wallet"),
            value.getString("expires").toLong(), value.getString("signature"), value.optBoolean("notificationsOnly"))
    }
}

enum class PaymentRequestPhase(val code: String, val label: String) {
    Waiting("waiting", "Waiting for a proposal"),
    Voting("voting", "Waiting for administrator approvals"),
    Approved("approved", "Approved · awaiting payment"),
    Paid("paid", "Payment confirmed on Devnet"),
    Rejected("rejected", "Rejected by administrators"),
    Cancelled("cancelled", "Proposal cancelled"),
    Withdrawn("withdrawn", "Request withdrawn"),
    Declined("declined", "Declined by a family administrator"),
    Stale("stale", "Proposal became stale after a family rule change"),
    Expired("expired", "Request expired"),
    Unavailable("unavailable", "Request status is unavailable"),
}

data class PaymentRequestStatus(val phase: PaymentRequestPhase, val proposal: String?)

data class SentPaymentCheck(val id: String, val status: PaymentRequestStatus? = null, val withdrawalError: String? = null)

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
    val moveFromSavings: BigInteger?,
    val moveFromCredit: BigInteger?,
    val gapAfterLiquidFunds: BigInteger?,
)

internal fun paymentFunding(amount: BigInteger, spending: BigInteger?, savings: BigInteger?, credit: BigInteger?): PaymentFunding {
    if (spending == null) return PaymentFunding(null, null, null, null)
    val gap = (amount - spending).max(BigInteger.ZERO)
    val fromSavings = savings?.min(gap)
    val fromCredit = credit?.min(gap)
    val remaining = (gap - (fromSavings ?: BigInteger.ZERO) - (fromCredit ?: BigInteger.ZERO)).max(BigInteger.ZERO)
    val knownRemaining = remaining.takeIf { it.signum() == 0 || (fromSavings != null && fromCredit != null) }
    return PaymentFunding(gap, fromSavings, fromCredit, knownRemaining)
}
