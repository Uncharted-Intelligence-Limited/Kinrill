package com.uncharted.kinrill.data

import android.content.SharedPreferences
import com.uncharted.kinrill.BuildConfig
import com.uncharted.kinrill.domain.Devnet
import com.uncharted.kinrill.domain.MaxTokenAmount
import org.json.JSONObject
import java.math.BigInteger

internal val DefaultMonthlyBudget = BigInteger.valueOf(300_000_000)
private val budgetCacheLock = Any()

data class SharedBudgetPlan(val amount: BigInteger, val revision: Long)
data class FamilyBudgetSnapshot(val monthly: MonthlySpending?, val shared: SharedBudgetPlan?)

internal data class BudgetUpdate(val family: String, val wallet: String, val amount: BigInteger, val revision: Long, val expires: Long) {
    fun message(): ByteArray = listOf("Kinrill monthly budget v1", Devnet, family, wallet, amount, revision, expires)
        .joinToString("\n").encodeToByteArray()

    fun toJson(signature: String): JSONObject = JSONObject().put("family", family).put("wallet", wallet)
        .put("amount", amount.toString()).put("revision", revision.toString()).put("expires", expires.toString()).put("signature", signature)
}

internal fun SharedPreferences.monthlyBudget(family: String?): BigInteger {
    val key = family?.let { "budget:$it" }
    return (key?.let { getString(it, null) } ?: getString("budget", null))
        ?.toBigIntegerOrNull()?.takeIf { it.signum() > 0 } ?: DefaultMonthlyBudget
}

internal fun SharedPreferences.cachedSharedBudget(family: String?): SharedBudgetPlan? {
    val saved = family?.let { getString(sharedBudgetKey(it), null) } ?: return null
    val revision = saved.substringBefore(':').toLongOrNull()?.takeIf { it > 0 } ?: return null
    val amount = saved.substringAfter(':', "").toBigIntegerOrNull()?.takeIf { it in BigInteger.ONE..MaxTokenAmount } ?: return null
    return SharedBudgetPlan(amount, revision)
}

internal fun SharedPreferences.cacheSharedBudget(family: String, received: SharedBudgetPlan?): SharedBudgetPlan? = synchronized(budgetCacheLock) {
    val previous = cachedSharedBudget(family)
    if (received == null || (previous != null && previous.revision >= received.revision)) return@synchronized previous
    edit().putString(sharedBudgetKey(family), "${received.revision}:${received.amount}").apply()
    received
}

private fun sharedBudgetKey(family: String) = "shared-budget:${BuildConfig.API_URL}:$family"
