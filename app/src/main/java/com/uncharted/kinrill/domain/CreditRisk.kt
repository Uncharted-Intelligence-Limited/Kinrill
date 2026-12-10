package com.uncharted.kinrill.domain

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode

data class SolPriceSample(val at: Long, val usd: BigDecimal)

data class SolHistory(
    val samples: List<SolPriceSample>,
    val asOf: Long,
    val stale: Boolean,
    val drawdown: BigDecimal,
    val peak: SolPriceSample,
    val trough: SolPriceSample,
)

data class CreditScenario(
    val collateralUsd: BigDecimal,
    val liquidationBufferUsd: BigDecimal,
    val adjustedLtv: BigDecimal,
    val estimatedLiquidationSolUsd: BigDecimal?,
)

internal enum class LiquidationRisk {
    BelowWarning, LowBuffer, AtThreshold,
}

private val collateralWarningRatio = BigDecimal("0.85")

internal fun liquidationRisk(ltv: BigDecimal?, threshold: BigDecimal?): LiquidationRisk? {
    if (ltv == null || ltv.signum() < 0 || threshold == null || threshold.signum() <= 0 || threshold > BigDecimal.ONE) return null
    return when {
        ltv >= threshold -> LiquidationRisk.AtThreshold
        ltv >= threshold * collateralWarningRatio -> LiquidationRisk.LowBuffer
        else -> LiquidationRisk.BelowWarning
    }
}

fun estimateCreditScenario(
    collateral: BigDecimal,
    debt: BigDecimal,
    solUsd: BigDecimal,
    usdcUsd: BigDecimal,
    liquidationLtv: BigDecimal,
    borrowFactor: BigDecimal,
    drawdown: BigDecimal,
): CreditScenario? {
    if (collateral.signum() <= 0 || debt.signum() < 0 || solUsd.signum() <= 0 || usdcUsd.signum() <= 0 ||
        liquidationLtv.signum() <= 0 || liquidationLtv > BigDecimal.ONE || borrowFactor.signum() <= 0 ||
        drawdown.signum() < 0 || drawdown >= BigDecimal.ONE) return null
    val shockedCollateral = collateral * solUsd * (BigDecimal.ONE - drawdown)
    val adjustedDebt = debt * usdcUsd * borrowFactor
    val liquidation = if (adjustedDebt.signum() > 0) {
        adjustedDebt.divide(collateral * liquidationLtv, MathContext.DECIMAL128)
    } else null
    return CreditScenario(
        shockedCollateral, shockedCollateral * liquidationLtv - adjustedDebt,
        adjustedDebt.divide(shockedCollateral, MathContext.DECIMAL128), liquidation,
    )
}

fun estimateBorrowInterest(debt: BigInteger, annualYield: Double, days: Int): BigInteger? {
    if (!annualYield.isFinite() || annualYield < 0 || debt.signum() < 0 || days <= 0) return null
    val periodRate = Math.expm1(Math.log1p(annualYield) * days / 365.0)
    if (!periodRate.isFinite()) return null
    return (debt.toBigDecimal() * periodRate.toBigDecimal()).setScale(0, RoundingMode.HALF_UP).toBigIntegerExact()
}
