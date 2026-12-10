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
) {
    fun message(): ByteArray = listOf(
        "Kinrill payment approval v1", Devnet, family, requester, recipient, amount.toString(), expires.toString(), nonce,
    ).joinToString("\n").encodeToByteArray()

    fun toJson(): JSONObject = JSONObject()
        .put("family", family).put("requester", requester).put("recipient", recipient)
        .put("amount", amount.toString()).put("expires", expires.toString()).put("nonce", nonce).put("signature", signature)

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
            val value = JSONObject(Base64.decode(payload, flags).decodeToString())
            return PaymentApproval(value.getString("family"), value.getString("requester"), value.getString("recipient"),
                value.getString("amount").toBigInteger(), value.getString("expires").toLong(), value.getString("nonce"), value.getString("signature"))
        }
    }
}
