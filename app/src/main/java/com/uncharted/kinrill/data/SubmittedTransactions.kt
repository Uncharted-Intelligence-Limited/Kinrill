package com.uncharted.kinrill.data

import android.content.SharedPreferences
import com.uncharted.kinrill.domain.FamilyAction
import org.json.JSONObject

internal data class SubmittedTransaction(
    val signature: String,
    val wallet: String,
    val family: String,
    val previousFamily: String?,
    val action: FamilyAction,
    val lastValidBlockHeight: Long,
    val paymentRequestId: String? = null,
) {
    fun belongsInActivity(activeFamily: String?): Boolean =
        activeFamily == family || (action == FamilyAction.Create && activeFamily == previousFamily)
}

internal class SubmittedTransactions(private val preferences: SharedPreferences) {
    fun save(transaction: SubmittedTransaction) {
        val data = JSONObject()
            .put("family", transaction.family)
            .put("previousFamily", transaction.previousFamily)
            .put("action", transaction.action.name)
            .put("lastValidBlockHeight", transaction.lastValidBlockHeight)
            .put("paymentRequestId", transaction.paymentRequestId)
        preferences.edit().putString(key(transaction), data.toString()).apply()
    }

    fun list(wallet: String): List<SubmittedTransaction> {
        val prefix = "submission:$wallet:"
        return preferences.all.mapNotNull { (key, value) ->
            if (!key.startsWith(prefix) || value !is String) return@mapNotNull null
            runCatching {
                val data = JSONObject(value)
                SubmittedTransaction(
                    key.removePrefix(prefix), wallet, data.getString("family"),
                    data.optString("previousFamily").takeIf { it.isNotEmpty() },
                    FamilyAction.valueOf(data.getString("action")), data.getLong("lastValidBlockHeight"),
                    data.optString("paymentRequestId").takeIf(String::isNotBlank),
                )
            }.getOrNull()
        }.sortedByDescending(SubmittedTransaction::lastValidBlockHeight)
    }

    fun remove(transaction: SubmittedTransaction) {
        preferences.edit().remove(key(transaction)).apply()
    }

    private fun key(transaction: SubmittedTransaction) = "submission:${transaction.wallet}:${transaction.signature}"
}
