package com.uncharted.kinrill.domain

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.NumberFormat
import java.util.Locale

val MaxTokenAmount: BigInteger = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE)
const val UsdcDecimals = 6
const val SolDecimals = 9
const val Devnet = "solana:devnet"
const val DevnetUsdcMint = "4zMMC9srt5Ri5X14GAgXhaHii3GnPAEERYPJgZJDncDU"
internal const val KinrillLinkScheme = "kinrill"
internal fun isKinrillLinkScheme(scheme: String?) = scheme == KinrillLinkScheme || scheme == "familyvault"
private val amountPattern = Regex("[0-9]{1,20}(?:\\.[0-9]+)?")
private val addressPattern = Regex("[1-9A-HJ-NP-Za-km-z]{32,44}")

fun parseAmount(input: String, decimals: Int, allowZero: Boolean = false): BigInteger {
    val value = input.trim()
    require(amountPattern.matches(value)) { "Enter a positive amount using digits and a decimal point." }
    require(value.substringAfter('.', "").length <= decimals) { "Use at most $decimals decimal places." }
    val amount = value.toBigDecimal().movePointRight(decimals).toBigIntegerExact()
    require((allowZero || amount.signum() > 0) && amount <= MaxTokenAmount) { "The amount is outside the supported range." }
    return amount
}

fun formatAmount(amount: BigInteger, decimals: Int = UsdcDecimals, minimumDecimals: Int = 2): String =
    NumberFormat.getNumberInstance(Locale.US).apply {
        this.minimumFractionDigits = minimumDecimals.coerceAtMost(decimals)
        this.maximumFractionDigits = decimals
    }.format(amount.toBigDecimal(decimals))

enum class SpendingPeriod(val label: String, val seconds: Long?) {
    OneTime("One time", null),
    Day("24 hours", 86_400),
    Week("7 days", 604_800),
    Month("30 days", 2_592_000),
}

data class SpendingLimit(
    val address: String,
    val member: String,
    val recipients: Set<String>,
    val amount: BigInteger,
    val remaining: BigInteger,
    val period: SpendingPeriod,
    val lastReset: Long,
) {
    fun available(chainTime: Long): BigInteger =
        if (period.seconds?.let { chainTime - lastReset > it } == true) amount else remaining

    fun nextRefill(chainTime: Long): Long? {
        val seconds = period.seconds ?: return null
        if (chainTime <= 0 || lastReset <= 0) return null
        val elapsed = chainTime - lastReset
        val periodsPassed = if (elapsed > seconds) elapsed / seconds else 0L
        return lastReset + (periodsPassed + 1) * seconds + 1
    }

    fun paymentError(wallet: String, destination: String, requested: BigInteger, balance: BigInteger, chainTime: Long): String? =
        when {
            wallet != member -> "This wallet has no allowance."
            destination !in recipients -> "This wallet is outside the approved recipients."
            requested.signum() <= 0 -> "Enter a positive amount."
            requested > available(chainTime) -> "This exceeds your remaining allowance."
            requested > balance -> "The spending vault needs more USDC."
            else -> null
        }
}

internal data class AllowanceFunding(val authorized: BigInteger, val covered: BigInteger) {
    val shortfall: BigInteger get() = authorized - covered
}

internal fun allowanceFunding(limits: List<SpendingLimit>, spending: BigInteger?, chainTime: Long): AllowanceFunding? {
    if (spending == null) return null
    // Squads can give several wallets access to the same allowance account.
    val grants = limits.distinctBy { it.address }
    if (chainTime <= 0 && grants.any { it.period.seconds != null && it.remaining != it.amount }) return null
    val authorized = grants.fold(BigInteger.ZERO) { total, grant -> total + grant.available(chainTime) }
    return AllowanceFunding(authorized, authorized.min(spending))
}

data class BudgetCoverage(
    val netValue: BigDecimal?,
    val months: BigDecimal?,
    val spendingGap: BigInteger,
    private val usdcPrice: BigDecimal?,
) {
    fun canCover(amount: BigInteger): Boolean? {
        val net = netValue ?: return null
        val price = usdcPrice ?: return null
        return net >= amount.toBigDecimal(UsdcDecimals) * price
    }
}

fun calculateCoverage(
    holdings: Map<String, BigDecimal>,
    prices: Map<String, BigDecimal>,
    debt: BigInteger,
    spending: BigInteger,
    monthlyBudget: BigInteger,
): BudgetCoverage {
    val gap = monthlyBudget.subtract(spending).max(BigInteger.ZERO)
    val active = holdings.filterValues { it.signum() > 0 }
    val stable = prices["USDC"]?.takeIf { it.signum() > 0 }
    if (active.any { (asset, _) -> prices[asset]?.signum() != 1 } || (debt.signum() > 0 && stable == null)) {
        return BudgetCoverage(null, null, gap, stable)
    }
    val gross = active.entries.fold(BigDecimal.ZERO) { total, (asset, units) -> total + units * prices.getValue(asset) }
    val net = gross - debt.toBigDecimal(UsdcDecimals) * (stable ?: BigDecimal.ZERO)
    val monthlyValue = stable?.times(monthlyBudget.toBigDecimal(UsdcDecimals))
    val months = monthlyValue?.takeIf { it.signum() > 0 }?.let { net.max(BigDecimal.ZERO).divide(it, 2, RoundingMode.HALF_UP) }
    return BudgetCoverage(net, months, gap, stable)
}

data class FamilyLink(
    val kind: Kind,
    val address: String,
    val amount: String? = null,
    val merchant: MerchantDetails? = null,
    val targetFamily: String? = null,
) {
    enum class Kind(val segment: String) { Member("member"), Family("family"), Pay("pay") }

    data class MerchantDetails(val label: String?, val message: String?)

    fun encode(): String {
        require(addressPattern.matches(address)) { "Enter a Solana wallet address." }
        val fields = mutableMapOf("chain" to Devnet)
        if (targetFamily == null) {
            fields["address"] = address
        } else {
            require(kind == Kind.Member && addressPattern.matches(targetFamily)) { "The invitation family is invalid." }
            // Older clients require "address" for a member code. They must reject a reply whose family they cannot honor.
            fields["member"] = address
            fields["family"] = targetFamily
        }
        if (kind == Kind.Pay) {
            val requested = requireNotNull(amount) { "Enter a payment amount." }
            parseAmount(requested, UsdcDecimals)
            fields["mint"] = DevnetUsdcMint
            fields["amount"] = requested.trim()
        }
        val query = fields.entries.joinToString("&") { (key, value) -> "$key=${URLEncoder.encode(value, Charsets.UTF_8.name())}" }
        return "$KinrillLinkScheme://${kind.segment}?$query"
    }

    companion object {
        fun decode(value: String): FamilyLink {
            val uri = URI(value.trim())
            require(isKinrillLinkScheme(uri.scheme) && uri.userInfo == null && uri.port == -1 && uri.path.isNullOrEmpty() && uri.fragment == null) {
                "Scan a Kinrill invitation or payment code."
            }
            val kind = Kind.entries.firstOrNull { it.segment == uri.host }
                ?: error("Unknown Kinrill code.")
            val fields = uri.rawQuery.orEmpty().split('&').mapNotNull { field ->
                val parts = field.split('=', limit = 2)
                if (parts.size != 2) null else parts[0] to URLDecoder.decode(parts[1], Charsets.UTF_8.name())
            }.groupBy({ it.first }, { it.second })
            require(fields["chain"]?.singleOrNull() == Devnet) { "This code belongs to a different network." }
            val targetedReply = fields.containsKey("family") || fields.containsKey("member")
            val target = if (targetedReply) {
                val family = fields["family"]?.singleOrNull()
                require(kind == Kind.Member && "address" !in fields && family != null && addressPattern.matches(family)) {
                    "This invitation reply needs one family address."
                }
                family
            } else null
            val address = fields[if (targetedReply) "member" else "address"]?.singleOrNull()
            require(address != null && addressPattern.matches(address)) { "The wallet address is invalid." }
            val amount = if (kind == Kind.Pay) {
                require(fields["mint"]?.singleOrNull() == DevnetUsdcMint) { "Use Circle Devnet USDC for this payment." }
                requireNotNull(fields["amount"]?.singleOrNull()) { "This QR needs one payment amount." }.also { parseAmount(it, UsdcDecimals) }
            } else null
            return FamilyLink(kind, address, amount, targetFamily = target)
        }
    }
}
