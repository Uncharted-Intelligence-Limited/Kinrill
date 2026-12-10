package com.uncharted.kinrill.data

import com.uncharted.kinrill.domain.UsdcDecimals
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

const val DefaultReferenceCurrency = "USD"

data class MarketPrices(
    val prices: Map<String, BigDecimal>,
    val asOf: Long?,
    val stale: Boolean,
    val fiatPrices: Map<String, Map<String, BigDecimal>> = emptyMap(),
) {
    fun forCurrency(code: String): Map<String, BigDecimal> =
        if (code == DefaultReferenceCurrency) prices else fiatPrices[code].orEmpty()

    fun valueOfUsdc(amount: BigInteger, code: String): BigDecimal? =
        forCurrency(code)["USDC"]?.let { amount.toBigDecimal(UsdcDecimals) * it }

    fun displayUsdIn(value: BigDecimal, code: String): BigDecimal? {
        if (code == DefaultReferenceCurrency) return value
        // Both prices are from the same CoinGecko USDC quote, including any change in the USDC peg.
        val usd = prices["USDC"]?.takeIf { it.signum() > 0 } ?: return null
        val local = forCurrency(code)["USDC"] ?: return null
        return value.multiply(local).divide(usd, MathContext.DECIMAL128)
    }
}

internal fun referenceCurrency(code: String): Currency? =
    runCatching { Currency.getInstance(code) }.getOrNull()?.takeIf { it.defaultFractionDigits >= 0 }

internal fun referenceMoneyFormatter(code: String, tokenPrice: Boolean = false): NumberFormat {
    val denomination = requireNotNull(referenceCurrency(code))
    return NumberFormat.getCurrencyInstance(Locale.getDefault()).apply {
        currency = denomination
        minimumFractionDigits = denomination.defaultFractionDigits
        maximumFractionDigits = if (tokenPrice) 6 else denomination.defaultFractionDigits
    }
}
