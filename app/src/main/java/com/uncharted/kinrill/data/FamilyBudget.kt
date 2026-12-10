package com.uncharted.kinrill.data

import android.content.SharedPreferences
import java.math.BigInteger

internal val DefaultMonthlyBudget = BigInteger.valueOf(300_000_000)

internal fun SharedPreferences.monthlyBudget(family: String?): BigInteger {
    val key = family?.let { "budget:$it" }
    return (key?.let { getString(it, null) } ?: getString("budget", null))
        ?.toBigIntegerOrNull()?.takeIf { it.signum() > 0 } ?: DefaultMonthlyBudget
}
