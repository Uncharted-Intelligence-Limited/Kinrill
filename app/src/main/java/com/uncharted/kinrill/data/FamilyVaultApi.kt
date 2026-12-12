package com.uncharted.kinrill.data

import android.content.Context
import com.uncharted.kinrill.BuildConfig
import com.uncharted.kinrill.domain.Devnet
import com.uncharted.kinrill.domain.FamilyProposal
import com.uncharted.kinrill.domain.InboxAccess
import com.uncharted.kinrill.domain.MaxTokenAmount
import com.uncharted.kinrill.domain.PaymentApproval
import com.uncharted.kinrill.domain.PaymentRequestPhase
import com.uncharted.kinrill.domain.PaymentRequestStatus
import com.uncharted.kinrill.domain.ReceivedPaymentRequest
import com.uncharted.kinrill.domain.SolHistory
import com.uncharted.kinrill.domain.SettlementContribution
import com.uncharted.kinrill.domain.SettlementContributions
import com.uncharted.kinrill.domain.SolPriceSample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

internal val solanaAddress = Regex("[1-9A-HJ-NP-Za-km-z]{32,44}")
private val solanaSignature = Regex("[1-9A-HJ-NP-Za-km-z]{80,90}")
private val paymentRequestId = Regex("[a-f0-9]{64}")
private val proposalReviewHash = Regex("[a-f0-9]{64}")

internal fun JSONArray.decodeProposals(): List<FamilyProposal> {
    fun JSONArray.wallets() = (0 until length()).map(::getString).toSet()
    return List(length()) { index ->
        val proposal = getJSONObject(index)
        FamilyProposal(
            index = proposal.getString("index"),
            status = proposal.getString("status"),
            approved = proposal.getJSONArray("approved").wallets(),
            description = proposal.getString("description"),
            cancelled = proposal.optJSONArray("cancelled")?.wallets().orEmpty(),
            address = proposal.optString("address").takeIf(solanaAddress::matches),
            reviewHash = proposal.optString("reviewHash").takeIf(proposalReviewHash::matches),
            rejected = proposal.optJSONArray("rejected")?.wallets().orEmpty(),
        )
    }
}

internal class PaymentInboxAccessDenied(message: String) : IllegalStateException(message)

data class MonthlySpending(val startsAt: Long, val spend: BigInteger)
data class WalletFunds(val solLamports: BigInteger, val usdc: BigInteger, val usdcFrozen: Boolean = false)

class FamilyVaultApi(private val context: Context, private val endpoint: String = BuildConfig.API_URL) {
    private val direct = URI(endpoint).scheme == "https"

    suspend fun walletFunds(address: String): WalletFunds {
        val response = request("/api/wallet?address=${encode(address)}")
        require(response.getString("address") == address && response.getString("cluster") == Devnet) {
            "Balances are unavailable for this Devnet wallet."
        }
        val sol = response.getString("solLamports").toBigInteger()
        val usdc = response.getString("usdc").toBigInteger()
        require(sol in BigInteger.ZERO..MaxTokenAmount && usdc in BigInteger.ZERO..MaxTokenAmount)
        return WalletFunds(sol, usdc, response.getBoolean("usdcFrozen"))
    }

    suspend fun prices(): MarketPrices {
        val response = request("/api/quotes")
        val quotes = response.getJSONArray("quotes")
        val usd = mutableMapOf<String, BigDecimal>()
        val fiat = mutableMapOf<String, MutableMap<String, BigDecimal>>()
        var oldestQuote: Long? = null
        for (index in 0 until quotes.length()) {
            val quote = quotes.getJSONObject(index)
            val asset = quote.getString("asset")
            val value = quote.optString("usd").toBigDecimalOrNull()
            if (asset !in setOf("SOL", "USDC", "SKR") || value == null || value.signum() <= 0) continue
            usd[asset] = value
            val timestamp = quote.optLong("updatedAt")
            oldestQuote = minOf(oldestQuote ?: timestamp, timestamp)
            val prices = quote.optJSONObject("fiat") ?: continue
            for (code in prices.keys()) {
                if (code == DefaultReferenceCurrency || referenceCurrency(code) == null) continue
                val price = prices.optString(code).toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: continue
                fiat.getOrPut(code) { mutableMapOf() }[asset] = price
            }
        }
        require(usd.isNotEmpty()) { "Market prices are unavailable." }
        val asOf = oldestQuote?.takeIf { it > 0 }
        return MarketPrices(usd, asOf, response.optBoolean("stale") || asOf == null || System.currentTimeMillis() - asOf > 300_000, fiat)
    }

    suspend fun reserveLiquidity(): Map<String, ReserveLiquidity> {
        val markets = request("/api/market/reserve-liquidity").getJSONArray("markets")
        val now = System.currentTimeMillis()
        return buildMap {
            for (index in 0 until markets.length()) {
                val market = markets.optJSONObject(index) ?: continue
                val asset = market.optString("asset")
                if (asset != "SOL" && asset != "SKR") continue
                val fetchedAt = market.optLong("fetchedAt").takeIf { it > 0 && now - it <= ReserveLiquidityMaxAgeMillis } ?: continue
                val source = LiquiditySource.entries.find { it.name == market.optString("source") } ?: continue
                val pool = market.optJSONObject("pool")?.let {
                    val address = it.optString("address").takeIf(solanaAddress::matches) ?: return@let null
                    val liquidity = it.optString("liquidityUsd").toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return@let null
                    val volume = it.optString("volumeUsd").toBigDecimalOrNull()?.takeIf { it.signum() >= 0 }
                    val dexName = it.optString("dexName", "").takeIf { name -> name.isNotBlank() && name != "null" }
                    ReservePool(address, liquidity, volume, dexName)
                }
                if (!market.has("pool") || (!market.isNull("pool") && pool == null)) continue
                put(asset, ReserveLiquidity(pool, fetchedAt, market.optBoolean("stale") || now - fetchedAt > 5 * 60_000, source))
            }
        }
    }

    suspend fun positions(family: String): JSONObject = request("/api/kamino/positions?family=${encode(family)}")

    suspend fun solHistory(): SolHistory {
        val response = request("/api/market/sol-history")
        val points = response.getJSONArray("samples")
        fun sample(value: JSONObject): SolPriceSample {
            val usd = value.getString("usd").toBigDecimal()
            require(value.getLong("at") > 0 && usd.signum() > 0)
            return SolPriceSample(value.getLong("at"), usd)
        }
        val series = List(points.length()) { sample(points.getJSONObject(it)) }
        val asOf = response.getLong("asOf")
        val drawdown = response.getJSONObject("drawdown")
        val fraction = drawdown.getString("fraction").toBigDecimal()
        val peak = sample(drawdown.getJSONObject("peak"))
        val trough = sample(drawdown.getJSONObject("trough"))
        require(response.getInt("days") == 30 && series.size >= 2 && series.last().at == asOf &&
            fraction.signum() >= 0 && fraction < BigDecimal.ONE && trough.at >= peak.at &&
            peak in series && trough in series && series.zipWithNext().all { (a, b) -> a.at < b.at })
        return SolHistory(series, asOf, response.getBoolean("stale") || System.currentTimeMillis() - asOf > 7 * 60 * 60_000,
            fraction, peak, trough)
    }

    suspend fun earnings(family: String): JSONObject = request("/api/kamino/earnings?family=${encode(family)}")

    internal suspend fun earningsPlan(family: String): SharedEarningsPlan =
        request("/api/earnings/plan?address=${encode(family)}").toSharedEarningsPlan()

    internal suspend fun saveEarningsPlan(update: EarningsPlanUpdate, signature: String): SharedEarningsPlan =
        request("/api/earnings/plan", update.toJson(signature)).toSharedEarningsPlan()

    private fun JSONObject.toSharedEarningsPlan(): SharedEarningsPlan {
        val percent = get("percent").let { if (it == JSONObject.NULL) null else getInt("percent") }
        val revision = getLong("revision")
        require(revision >= 0 && (percent == null || percent in 0..100 && revision > 0)) { "The family earnings split could not be read." }
        return SharedEarningsPlan(percent, revision)
    }

    suspend fun familyBudget(family: String): FamilyBudgetSnapshot {
        val response = request("/api/budget?address=${encode(family)}")
        val startsAt = response.optLong("startsAt")
        val spend = response.optString("spend").toBigIntegerOrNull()?.takeIf { it.signum() >= 0 }
        val monthly = spend?.takeIf { startsAt > 0 }?.let { MonthlySpending(startsAt, it) }
        val shared = if (direct) runCatching { request("/api/budget/plan?address=${encode(family)}") }.getOrNull() else response
        return FamilyBudgetSnapshot(monthly, shared?.optJSONObject("plan")?.toSharedBudgetPlan())
    }

    internal suspend fun saveBudgetPlan(update: BudgetUpdate, signature: String): SharedBudgetPlan =
        request("/api/budget/plan", update.toJson(signature)).toSharedBudgetPlan()

    private fun JSONObject.toSharedBudgetPlan(): SharedBudgetPlan {
        val amount = getString("amount").toBigInteger()
        val revision = getLong("revision")
        require(amount in BigInteger.ONE..MaxTokenAmount && revision > 0) { "The family budget could not be read." }
        return SharedBudgetPlan(amount, revision)
    }

    suspend fun family(family: String): JSONObject = request("/api/family?address=${encode(family)}")

    suspend fun activity(family: String, wallet: String? = null, cursor: String? = null): JSONObject =
        request(
            "/api/activity?address=${encode(family)}" + (wallet?.let { "&wallet=${encode(it)}" } ?: "") +
                (cursor?.let { "&cursor=${encode(it)}" } ?: ""),
            readTimeoutMillis = 25_000, // The RPC may retry throttled transaction detail reads.
        )

    suspend fun settlementContributions(family: String): SettlementContributions {
        val response = request("/api/settlement/contributions?address=${encode(family)}")
        if (!response.getBoolean("complete")) return SettlementContributions(false, emptyList())
        val rows = response.getJSONArray("contributions")
        val contributions = List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            val wallet = row.getString("wallet")
            val amount = row.getString("amount").toBigInteger()
            require(solanaAddress.matches(wallet) && amount.signum() > 0) { "The contribution totals could not be read." }
            SettlementContribution(wallet, amount)
        }
        require(contributions.map { it.wallet }.distinct().size == contributions.size) { "The contribution wallets could not be verified." }
        return SettlementContributions(true, contributions)
    }

    suspend fun prepare(action: JSONObject): JSONObject = request("/api/prepare", action)

    internal suspend fun isBlockhashValid(blockhash: String, minimumSlot: Int): Boolean =
        request("/api/transaction-validity?blockhash=${encode(blockhash)}&minimumSlot=$minimumSlot",
            readTimeoutMillis = 3_000).getBoolean("valid")

    suspend fun receipt(signature: String, lastValidBlockHeight: Long): String =
        request("/api/receipt?signature=${encode(signature)}&lastValidBlockHeight=$lastValidBlockHeight").getString("status")

    internal suspend fun recoverReceipt(transaction: SubmittedTransaction): Pair<SubmissionOutcome, String?>? {
        val recovery = requireNotNull(transaction.recovery)
        val reply = request("/api/receipt/recover?wallet=${encode(transaction.wallet)}&messageHash=${recovery.messageHash}" +
            "&minimumSlot=${recovery.minimumSlot}&lastValidBlockHeight=${transaction.lastValidBlockHeight}")
        val outcome = SubmissionOutcome.fromRpc(reply.getString("status")) ?: return null
        val signature = reply.optString("signature").takeIf(solanaSignature::matches)
        require(outcome == SubmissionOutcome.Expired || signature != null) { "The recovered receipt is missing its signature." }
        return outcome to signature
    }

    suspend fun verifyApproval(request: JSONObject): JSONObject = request("/api/approval/verify", request)

    internal suspend fun publishApproval(approval: PaymentApproval): String = request("/api/approval/publish", approval.toJson()).getString("id")

    internal suspend fun withdrawApproval(approval: PaymentApproval, signature: String) {
        val payload = JSONObject().put("approval", approval.toJson()).put("signature", signature)
        val response = request("/api/approval/withdraw", payload)
        require(response.getString("id") == approval.id() && response.getString("status") == PaymentRequestPhase.Withdrawn.code) {
            "The API did not confirm the withdrawal of this request."
        }
    }

    internal suspend fun declineApproval(approval: PaymentApproval, wallet: String, signature: String) {
        val payload = JSONObject().put("approval", approval.toJson()).put("wallet", wallet).put("signature", signature)
        val response = request("/api/approval/decline", payload)
        require(response.getString("id") == approval.id() && response.getString("status") == PaymentRequestPhase.Declined.code) {
            "The API did not confirm the decline of this request."
        }
    }

    internal suspend fun paymentInbox(access: InboxAccess): List<ReceivedPaymentRequest> {
        require(!access.notificationsOnly)
        val response = request("/api/approval/inbox", access.toJson())
        require(response.getString("wallet") == access.wallet && response.getString("family") == access.family) {
            "The inbox belongs to a different family."
        }
        val requests = response.getJSONArray("requests")
        return List(requests.length()) { index ->
            val record = requests.getJSONObject(index)
            val approval = PaymentApproval.fromJson(record.getJSONObject("approval"))
            val id = record.getString("id")
            require(approval.family == access.family && approval.sharedWithAdmins && approval.id() == id) { "The inbox request is invalid." }
            ReceivedPaymentRequest(id, approval)
        }
    }

    internal suspend fun pendingPaymentAlertIds(access: InboxAccess): Set<String> {
        require(access.notificationsOnly)
        val response = request("/api/approval/notifications", access.toJson())
        require(response.getString("wallet") == access.wallet && response.getString("family") == access.family) {
            "The request alerts belong to a different family."
        }
        val ids = response.getJSONArray("requestIds")
        return buildSet {
            for (index in 0 until ids.length()) add(ids.getString(index).also { require(paymentRequestId.matches(it)) })
        }
    }

    suspend fun paymentRequestStatus(approval: PaymentApproval): PaymentRequestStatus {
        val response = request("/api/approval/status", approval.toJson())
        val code = response.getString("status")
        val phase = PaymentRequestPhase.entries.firstOrNull { it.code == code }
            ?: PaymentRequestPhase.Unavailable
        val proposal = response.optString("proposal").takeIf(solanaAddress::matches)
        return PaymentRequestStatus(phase, proposal)
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    private suspend fun request(path: String, body: JSONObject? = null, readTimeoutMillis: Int = 14_000): JSONObject = withContext(Dispatchers.IO) {
        if (direct && DeviceDevnet.handles(path, body)) return@withContext DeviceDevnet.request(context, path, body)
        val connection = URI(endpoint.trimEnd('/') + path).toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8_000
            connection.readTimeout = readTimeoutMillis
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().encodeToByteArray()) }
            }
            val status = connection.responseCode
            val success = status in 200..299
            val stream = if (success) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val data = runCatching { JSONObject(text) }.getOrElse { error("The Kinrill API did not return a usable response.") }
            if (status == 403 && (path == "/api/approval/inbox" || path == "/api/approval/notifications")) {
                throw PaymentInboxAccessDenied(data.optString("message", "The family inbox is no longer available."))
            }
            check(success) { data.optString("message", "The Kinrill API is unavailable.") }
            data
        } finally {
            connection.disconnect()
        }
    }
}
