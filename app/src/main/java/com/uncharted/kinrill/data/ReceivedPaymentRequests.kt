package com.uncharted.kinrill.data

import android.content.SharedPreferences
import com.uncharted.kinrill.domain.InboxAccess
import com.uncharted.kinrill.domain.PaymentApproval
import com.uncharted.kinrill.domain.ReceivedPaymentRequest
import org.json.JSONObject

internal class ReceivedPaymentRequests(private val preferences: SharedPreferences) {
    fun receive(wallet: String, request: ReceivedPaymentRequest): Boolean {
        require(Regex("[a-f0-9]{64}").matches(request.id)) { "The payment request identifier is invalid." }
        val key = key(wallet, request.approval.family, request.id)
        if (preferences.getString(key, null) == Handled) return false
        preferences.edit().putString(key, request.approval.toJson().toString()).remove(dismissedKey(wallet, request.approval.family, request.id)).apply()
        return true
    }

    fun list(wallet: String, family: String, shared: List<ReceivedPaymentRequest> = emptyList()): List<ReceivedPaymentRequest> {
        val prefix = prefix(wallet, family)
        val local = preferences.all.mapNotNull { (key, value) ->
            if (!key.startsWith(prefix) || value !is String || value == Handled) return@mapNotNull null
            runCatching {
                val approval = PaymentApproval.fromJson(JSONObject(value))
                require(approval.family == family)
                ReceivedPaymentRequest(key.removePrefix(prefix), approval)
            }.getOrNull()
        }
        val visible = shared.filter { entry -> entry.approval.family == family && !isHidden(wallet, family, entry.id) }
        return (local + visible).distinctBy { it.id }.sortedWith(compareBy({ it.approval.expires }, { it.id }))
    }

    fun isHidden(wallet: String, family: String, id: String) =
        preferences.getString(key(wallet, family, id), null) == Handled ||
            preferences.getBoolean(dismissedKey(wallet, family, id), false)

    fun remove(wallet: String, family: String, id: String, shared: Boolean = false) {
        preferences.edit().remove(key(wallet, family, id)).apply {
            if (shared) putBoolean(dismissedKey(wallet, family, id), true)
        }.apply()
    }

    fun markProposalCreated(wallet: String, family: String, id: String) {
        preferences.edit().putString(key(wallet, family, id), Handled).apply()
    }

    fun access(wallet: String, family: String): InboxAccess? {
        val key = accessKey(wallet, family)
        val stored = preferences.getString(key, null) ?: return null
        val access = runCatching { InboxAccess.fromJson(JSONObject(stored)) }.getOrNull()?.takeIf {
            !it.notificationsOnly && it.wallet == wallet && it.family == family && it.expires > System.currentTimeMillis() / 1000
        }
        if (access == null) preferences.edit().remove(key).apply()
        return access
    }

    fun saveAccess(access: InboxAccess) {
        require(!access.notificationsOnly)
        preferences.edit().putString(accessKey(access.wallet, access.family), access.toJson().toString()).apply()
    }

    fun clearAccess(wallet: String, family: String) = preferences.edit().remove(accessKey(wallet, family)).apply()

    private fun prefix(wallet: String, family: String) = "received-payment:$wallet:$family:"
    private fun key(wallet: String, family: String, id: String) = prefix(wallet, family) + id
    private fun accessKey(wallet: String, family: String) = "shared-inbox-access:$wallet:$family"
    private fun dismissedKey(wallet: String, family: String, id: String) = "shared-inbox-dismissed:$wallet:$family:$id"

    private companion object {
        const val Handled = "proposal-created"
    }
}
