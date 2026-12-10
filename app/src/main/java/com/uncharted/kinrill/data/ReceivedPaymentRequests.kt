package com.uncharted.kinrill.data

import android.content.SharedPreferences
import com.uncharted.kinrill.domain.PaymentApproval
import com.uncharted.kinrill.domain.ReceivedPaymentRequest
import org.json.JSONObject

internal class ReceivedPaymentRequests(private val preferences: SharedPreferences) {
    fun receive(wallet: String, request: ReceivedPaymentRequest): Boolean {
        require(Regex("[a-f0-9]{64}").matches(request.id)) { "The payment request identifier is invalid." }
        val key = key(wallet, request.approval.family, request.id)
        if (preferences.getString(key, null) == Handled) return false
        preferences.edit().putString(key, request.approval.toJson().toString()).apply()
        return true
    }

    fun list(wallet: String, family: String): List<ReceivedPaymentRequest> {
        val prefix = prefix(wallet, family)
        return preferences.all.mapNotNull { (key, value) ->
            if (!key.startsWith(prefix) || value !is String || value == Handled) return@mapNotNull null
            runCatching {
                val approval = PaymentApproval.fromJson(JSONObject(value))
                require(approval.family == family)
                ReceivedPaymentRequest(key.removePrefix(prefix), approval)
            }.getOrNull()
        }.sortedWith(compareBy({ it.approval.expires }, { it.id }))
    }

    fun remove(wallet: String, family: String, id: String) {
        preferences.edit().remove(key(wallet, family, id)).apply()
    }

    fun markProposalCreated(wallet: String, family: String, id: String) {
        preferences.edit().putString(key(wallet, family, id), Handled).apply()
    }

    private fun prefix(wallet: String, family: String) = "received-payment:$wallet:$family:"
    private fun key(wallet: String, family: String, id: String) = prefix(wallet, family) + id

    private companion object {
        const val Handled = "proposal-created"
    }
}
