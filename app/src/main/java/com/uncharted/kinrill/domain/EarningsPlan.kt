package com.uncharted.kinrill.domain

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

internal data class EarningsPlan(
    val annualEarnings: BigDecimal,
    val annualShared: BigDecimal,
    val annualRetained: BigDecimal,
    val monthlyShared: BigDecimal,
)

internal fun estimateEarningsPlan(principal: BigInteger, apyPercent: BigDecimal, sharePercent: Int): EarningsPlan {
    require(principal.signum() >= 0 && apyPercent.signum() >= 0 && sharePercent in 0..100)
    val projected = principal.toBigDecimal(UsdcDecimals) * apyPercent.movePointLeft(2)
    val annual = projected.setScale(2, RoundingMode.HALF_UP)
    val shared = projected.multiply(sharePercent.toBigDecimal().movePointLeft(2)).setScale(2, RoundingMode.HALF_UP)
    val monthly = shared.divide(12.toBigDecimal(), 2, RoundingMode.HALF_UP)
    return EarningsPlan(annual, shared, annual - shared, monthly)
}

internal fun SavingsEarnings.suggestedShare(sharePercent: Int): BigInteger? {
    if (!complete || sharePercent !in 0..100) return null
    val confirmedEarnings = realized ?: return null
    val alreadyShared = shared?.takeIf { it.signum() >= 0 } ?: return null
    val availableCash = available?.takeIf { it.signum() >= 0 } ?: return null
    val cumulativeTarget = confirmedEarnings.max(BigInteger.ZERO) * sharePercent.toBigInteger() / 100.toBigInteger()
    return (cumulativeTarget - alreadyShared).coerceIn(BigInteger.ZERO, availableCash)
}
