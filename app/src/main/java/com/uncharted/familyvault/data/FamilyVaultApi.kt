package com.uncharted.familyvault.data

import com.uncharted.familyvault.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

data class MarketPrices(val prices: Map<String, BigDecimal>, val asOf: Long?, val stale: Boolean)

class FamilyVaultApi(private val endpoint: String = BuildConfig.API_URL) {
    suspend fun prices(): MarketPrices {
        val response = request("/api/quotes")
        val quotes = response.getJSONArray("quotes")
        val entries = buildList {
            for (index in 0 until quotes.length()) {
                val quote = quotes.getJSONObject(index)
                val asset = quote.getString("asset")
                val market = quote.getString("usd").toBigDecimalOrNull()
                if (asset in setOf("SOL", "USDC", "SKR") && market != null && market.signum() > 0) {
                    add(Triple(asset, market, quote.optLong("updatedAt")))
                }
            }
        }
        require(entries.isNotEmpty()) { "Market prices are unavailable." }
        val asOf = entries.minOfOrNull { it.third }?.takeIf { it > 0 }
        return MarketPrices(entries.associate { it.first to it.second }, asOf,
            response.optBoolean("stale") || asOf == null || System.currentTimeMillis() - asOf > 300_000)
    }

    suspend fun positions(family: String): JSONObject = request("/api/kamino/positions?family=${encode(family)}")

    suspend fun earnings(family: String): JSONObject = request("/api/kamino/earnings?family=${encode(family)}")

    suspend fun family(family: String): JSONObject = request("/api/family?address=${encode(family)}")

    suspend fun activity(family: String): JSONObject = request("/api/activity?address=${encode(family)}")

    suspend fun prepare(action: JSONObject): JSONObject = request("/api/prepare", action)

    suspend fun receipt(signature: String, lastValidBlockHeight: Long): String =
        request("/api/receipt?signature=${encode(signature)}&lastValidBlockHeight=$lastValidBlockHeight").getString("status")

    suspend fun verifyApproval(request: JSONObject): JSONObject = request("/api/approval/verify", request)

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    private suspend fun request(path: String, body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val connection = URI(endpoint.trimEnd('/') + path).toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 14_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().encodeToByteArray()) }
            }
            val success = connection.responseCode in 200..299
            val stream = if (success) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val data = runCatching { JSONObject(text) }.getOrElse { error("The Kinrill API did not return a usable response.") }
            check(success) { data.optString("message", "The Kinrill API is unavailable.") }
            data
        } finally {
            connection.disconnect()
        }
    }
}
