package com.uncharted.kinrill.data

import android.content.SharedPreferences
import com.uncharted.kinrill.domain.FamilyAction
import com.uncharted.kinrill.domain.FamilyReceipt
import org.json.JSONObject

private val handoffLock = Any()

internal class SubmissionHandoffBlocked(message: String) : IllegalStateException(message)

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

internal data class SubmissionRecovery(val messageHash: String, val minimumSlot: Int, val operationKey: String)

internal data class SubmittedTransaction(
    val signature: String?,
    val wallet: String,
    val family: String,
    val previousFamily: String?,
    val action: FamilyAction,
    val lastValidBlockHeight: Long,
    val paymentRequestId: String? = null,
    val proposalIndex: String? = null,
    val submittedAt: Long? = null,
    val outcome: SubmissionOutcome? = null,
    val recovery: SubmissionRecovery? = null,
) {
    val id: String get() = recovery?.messageHash ?: requireNotNull(signature)

    fun belongsInActivity(activeFamily: String?): Boolean =
        activeFamily == family || (action == FamilyAction.Create && activeFamily == previousFamily)

    fun receipt(): FamilyReceipt = FamilyReceipt(
        signature,
        proposalIndex?.let { "Proposal #$it · ${action.title}" } ?: action.title,
        outcome?.label ?: if (signature == null) "Checking wallet submission" else "Awaiting confirmation",
        amount = null,
        feePayer = wallet,
        submittedAtSeconds = submittedAt,
        localId = id,
    )
}

internal class SubmittedTransactions(private val preferences: SharedPreferences) {
    fun saveBeforeHandoff(transaction: SubmittedTransaction): Boolean = synchronized(handoffLock) {
        val operation = requireNotNull(transaction.recovery).operationKey
        val previous = list(transaction.wallet)
        if (previous.any {
            it.signature == null && it.outcome == null && it.recovery?.operationKey == operation
        }) {
            throw SubmissionHandoffBlocked("Kinrill is checking a previous submission for this operation. Open Activity before trying it again.")
        }
        if (previous.any { it.id == transaction.id }) {
            throw SubmissionHandoffBlocked("This transaction was already reviewed by the wallet. Prepare a new transaction to continue.")
        }
        entry(transaction).commit()
    }

    fun save(transaction: SubmittedTransaction) {
        entry(transaction).apply()
    }

    private fun entry(transaction: SubmittedTransaction): SharedPreferences.Editor {
        val data = JSONObject()
            .put("family", transaction.family)
            .put("previousFamily", transaction.previousFamily)
            .put("action", transaction.action.name)
            .put("lastValidBlockHeight", transaction.lastValidBlockHeight)
            .put("paymentRequestId", transaction.paymentRequestId)
            .put("proposalIndex", transaction.proposalIndex)
            .put("submittedAt", transaction.submittedAt)
            .put("outcome", transaction.outcome?.name)
        transaction.recovery?.let { recovery ->
            data.put("recovery", JSONObject().put("messageHash", recovery.messageHash)
                .put("minimumSlot", recovery.minimumSlot).put("operationKey", recovery.operationKey))
            data.put("signature", transaction.signature)
        }
        return preferences.edit().putString(key(transaction), data.toString())
    }

    fun list(wallet: String): List<SubmittedTransaction> {
        val prefix = "submission:$wallet:"
        return preferences.all.mapNotNull { (key, value) ->
            if (!key.startsWith(prefix) || value !is String) return@mapNotNull null
            runCatching {
                val data = JSONObject(value)
                val recovery = data.optJSONObject("recovery")?.let {
                    SubmissionRecovery(it.getString("messageHash"), it.getInt("minimumSlot"), it.getString("operationKey"))
                }
                val signature = if (recovery == null) key.removePrefix(prefix) else data.optString("signature").takeIf(String::isNotBlank)
                SubmittedTransaction(
                    signature, wallet, data.getString("family"),
                    data.optString("previousFamily").takeIf { it.isNotEmpty() },
                    FamilyAction.valueOf(data.getString("action")), data.getLong("lastValidBlockHeight"),
                    data.optString("paymentRequestId").takeIf(String::isNotBlank),
                    proposalIndex = data.optString("proposalIndex").takeIf(String::isNotBlank),
                    submittedAt = data.optLong("submittedAt").takeIf { it > 0 },
                    outcome = SubmissionOutcome.entries.firstOrNull { it.name == data.optString("outcome") },
                    recovery = recovery,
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

    fun discard(transaction: SubmittedTransaction) {
        preferences.edit().remove(key(transaction)).apply()
    }

    private fun key(transaction: SubmittedTransaction) = "submission:${transaction.wallet}:${transaction.id}"
}
