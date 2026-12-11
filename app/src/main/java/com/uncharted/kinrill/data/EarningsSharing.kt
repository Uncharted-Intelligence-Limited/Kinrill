package com.uncharted.kinrill.data

import android.content.SharedPreferences
import com.uncharted.kinrill.domain.Devnet
import org.json.JSONObject

internal data class SharedEarningsPlan(val percent: Int?, val revision: Long)

internal data class EarningsPlanUpdate(val family: String, val wallet: String, val percent: Int?, val revision: Long, val expires: Long) {
    private val value = percent?.toString() ?: "none"

    fun message(): ByteArray = listOf("Kinrill earnings split v1", Devnet, family, wallet, value, revision, expires)
        .joinToString("\n").encodeToByteArray()

    fun toJson(signature: String): JSONObject = JSONObject().put("family", family).put("wallet", wallet)
        .put("percent", value).put("revision", revision.toString()).put("expires", expires.toString()).put("signature", signature)
}

internal fun SharedPreferences.earningsSharePercent(family: String?): Int? = family?.let {
    getInt(earningsShareKey(it), -1).takeIf { percent -> percent in 0..100 }
}

private fun earningsShareKey(family: String) = "earnings-share-percent:$family"
