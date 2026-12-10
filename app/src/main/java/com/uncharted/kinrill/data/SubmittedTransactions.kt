package com.uncharted.kinrill.data

import android.content.SharedPreferences
import com.uncharted.kinrill.domain.FamilyAction
import com.uncharted.kinrill.domain.FamilyReceipt
import org.json.JSONObject

internal enum class SubmissionOutcome(val label: String) {
    Confirmed("Confirmed"),
    Failed("Failed"),
    Expired("Expired");

    companion object {
        fun fromRpc(status: String): SubmissionOutcome? = when (status) {
            "confirmed", "finalized" -> Confirmed
            "failed" -> Failed
            "expired" -> Expired
            else -> null
        }
    }
}

internal data class SubmittedTransaction(
    val signature: String,
    val wallet: String,
    val family: String,
    val previousFamily: String?,
    val action: FamilyAction,
    val lastValidBlockHeight: Long,
    val paymentRequestId: String? = null,
    val proposalIndex: String? = null,
    val submittedAt: Long? = null,
    val outcome: SubmissionOutcome? = null,
) {
    fun belongsInActivity(activeFamily: String?): Boolean =
        activeFamily == family || (action == FamilyAction.Create && activeFamily == previousFamily)

    fun receipt(): FamilyReceipt = FamilyReceipt(
        signature,
        proposalIndex?.let { "Proposal #$it · ${action.title}" } ?: action.title,
        outcome?.label ?: "Awaiting confirmation",
        amount = null,
        feePayer = wallet,
        submittedAtSeconds = submittedAt,
    )
}

internal class SubmittedTransactions(private val preferences: SharedPreferences) {
    fun save(transaction: SubmittedTransaction) {
        val data = JSONObject()
            .put("family", transaction.family)
            .put("previousFamily", transaction.previousFamily)
            .put("action", transaction.action.name)
            .put("lastValidBlockHeight", transaction.lastValidBlockHeight)
            .put("paymentRequestId", transaction.paymentRequestId)
            .put("proposalIndex", transaction.proposalIndex)
            .put("submittedAt", transaction.submittedAt)
            .put("outcome", transaction.outcome?.name)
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
                    proposalIndex = data.optString("proposalIndex").takeIf(String::isNotBlank),
                    submittedAt = data.optLong("submittedAt").takeIf { it > 0 },
                    outcome = SubmissionOutcome.entries.firstOrNull { it.name == data.optString("outcome") },
                )
            }.getOrNull()
        }.sortedByDescending(SubmittedTransaction::lastValidBlockHeight)
    }

    fun finish(transaction: SubmittedTransaction, outcome: SubmissionOutcome) {
        save(transaction.copy(outcome = outcome))
        val old = list(transaction.wallet).filter { it.outcome != null }.drop(24)
        if (old.isNotEmpty()) {
            val editor = preferences.edit()
            old.forEach { editor.remove(key(it)) }
            editor.apply()
        }
    }

    private fun key(transaction: SubmittedTransaction) = "submission:${transaction.wallet}:${transaction.signature}"
}
