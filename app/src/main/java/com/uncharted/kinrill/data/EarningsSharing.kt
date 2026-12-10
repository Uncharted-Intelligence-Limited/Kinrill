package com.uncharted.kinrill.data

import android.content.SharedPreferences

internal fun SharedPreferences.earningsSharePercent(family: String?): Int? = family?.let {
    getInt(earningsShareKey(it), -1).takeIf { percent -> percent in 0..100 }
}

internal fun SharedPreferences.saveEarningsSharePercent(family: String, percent: Int?) {
    require(percent == null || percent in 0..100)
    val key = earningsShareKey(family)
    val editor = edit()
    if (percent == null) editor.remove(key) else editor.putInt(key, percent)
    editor.apply()
}

private fun earningsShareKey(family: String) = "earnings-share-percent:$family"
