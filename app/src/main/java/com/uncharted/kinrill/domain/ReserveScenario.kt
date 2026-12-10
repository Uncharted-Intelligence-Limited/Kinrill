package com.uncharted.kinrill.domain

import java.math.BigDecimal
import java.math.BigInteger

internal data class ReservePortfolio(
    val holdings: Map<String, BigDecimal>,
    val spendableUsdc: BigInteger,
    val monthlyUsdc: BigInteger,
    val debtUsdc: BigInteger,
)

internal data class ReserveScenario(
    val reference: BudgetCoverage,
    val projected: BudgetCoverage,
    val projectedPrices: Map<String, BigDecimal>,
)

internal fun simulateReserve(
    portfolio: ReservePortfolio,
    prices: Map<String, BigDecimal>,
    priceChanges: Map<String, Int>,
): ReserveScenario {
    val projectedPrices = prices.mapValues { (asset, value) ->
        val change = priceChanges[asset] ?: 0
        require(change > -100)
        value.multiply(BigDecimal.ONE + change.toBigDecimal().movePointLeft(2))
    }
    fun coverage(quotes: Map<String, BigDecimal>) = calculateCoverage(
        portfolio.holdings, quotes, portfolio.debtUsdc, portfolio.spendableUsdc, portfolio.monthlyUsdc,
    )
    return ReserveScenario(coverage(prices), coverage(projectedPrices), projectedPrices)
}
