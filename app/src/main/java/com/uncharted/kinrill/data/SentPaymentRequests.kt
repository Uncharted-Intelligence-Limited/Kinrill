package com.uncharted.kinrill.data

import android.content.SharedPreferences
import com.uncharted.kinrill.domain.PaymentApproval
import com.uncharted.kinrill.domain.SentPaymentRequest
import org.json.JSONObject

internal class SentPaymentRequests(private val preferences: SharedPreferences) {
    fun save(entry: SentPaymentRequest) {
        require(requestId.matches(entry.id)) { "The payment request identifier is invalid." }
        val approval = entry.approval
        val key = prefix(approval.requester, approval.family) + entry.id
        val previous = preferences.getString(key, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val value = approval.toJson()
            .put("inboxDelivered", entry.inboxDelivered || previous?.optBoolean("inboxDelivered") == true)
            .put("withdrawn", entry.withdrawn || previous?.optBoolean("withdrawn") == true)
        preferences.edit().putString(key, value.toString()).apply()
    }

    fun list(wallet: String, family: String): List<SentPaymentRequest> {
        val prefix = prefix(wallet, family)
        return preferences.all.mapNotNull { (key, value) ->
            if (!key.startsWith(prefix) || value !is String) return@mapNotNull null
            val id = key.removePrefix(prefix)
            if (!requestId.matches(id)) return@mapNotNull null
            runCatching {
                val payload = JSONObject(value)
                val approval = PaymentApproval.fromJson(payload)
                require(approval.requester == wallet && approval.family == family)
                SentPaymentRequest(id, approval, payload.optBoolean("inboxDelivered"), payload.optBoolean("withdrawn"))
            }.getOrNull()
        }.sortedByDescending { it.approval.expires }
    }

    private fun prefix(wallet: String, family: String) = "sent-payment:$wallet:$family:"

    private companion object {
        val requestId = Regex("[a-f0-9]{64}")
    }
}
