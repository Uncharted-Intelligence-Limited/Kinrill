package com.uncharted.kinrill.domain

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

internal const val SkrDecimals = 6

internal data class ReservePortfolio(
    val holdings: Map<String, BigDecimal>,
    val spendableUsdc: BigInteger,
    val monthlyUsdc: BigInteger,
    val debtUsdc: BigInteger,
    val liquidSol: BigDecimal = BigDecimal.ZERO,
)

internal data class ReserveConversion(val neededUnits: BigDecimal, val usdcValue: BigInteger)

internal data class ReserveScenario(
    val reference: BudgetCoverage,
    val projected: BudgetCoverage,
    val projectedPrices: Map<String, BigDecimal>,
    val conversions: Map<String, ReserveConversion>,
    val gapAfterConversion: BigInteger?,
)

internal fun simulateReserve(
    portfolio: ReservePortfolio,
    prices: Map<String, BigDecimal>,
    priceChanges: Map<String, Int>,
): ReserveScenario {
    require(portfolio.liquidSol.signum() >= 0 && portfolio.liquidSol <= (portfolio.holdings["SOL"] ?: BigDecimal.ZERO)) {
        "Liquid SOL must be within total SOL."
    }
    val projectedPrices = prices.mapValues { (asset, value) ->
        val change = priceChanges[asset] ?: 0
        require(change > -100)
        value.multiply(BigDecimal.ONE + change.toBigDecimal().movePointLeft(2))
    }
    fun coverage(quotes: Map<String, BigDecimal>) = calculateCoverage(
        portfolio.holdings, quotes, portfolio.debtUsdc, portfolio.spendableUsdc, portfolio.monthlyUsdc,
    )
    val projected = coverage(projectedPrices)
    val gap = projected.spendingGap
    val usdcPrice = projectedPrices["USDC"]?.takeIf { it.signum() > 0 }
    val liquid = mapOf("SOL" to portfolio.liquidSol, "SKR" to (portfolio.holdings["SKR"] ?: BigDecimal.ZERO))
        .filterValues { it.signum() > 0 }
    val conversions = if (usdcPrice == null || gap.signum() <= 0) emptyMap() else liquid.mapNotNull { (asset, units) ->
        val price = projectedPrices[asset]?.takeIf { it.signum() > 0 } ?: return@mapNotNull null
        val value = (units * price).divide(usdcPrice, UsdcDecimals, RoundingMode.DOWN).movePointRight(UsdcDecimals).toBigIntegerExact()
        val decimals = if (asset == "SOL") SolDecimals else SkrDecimals
        val needed = (gap.toBigDecimal(UsdcDecimals) * usdcPrice).divide(price, decimals, RoundingMode.CEILING)
        asset to ReserveConversion(needed, value)
    }.toMap()
    val remaining = if (conversions.isNotEmpty() && conversions.size == liquid.size) {
        (gap - conversions.values.fold(BigInteger.ZERO) { total, item -> total + item.usdcValue }).max(BigInteger.ZERO)
    } else null
    return ReserveScenario(coverage(prices), projected, projectedPrices, conversions, remaining)
}
