package com.uncharted.kinrill

import com.uncharted.kinrill.domain.LiquidationRisk
import com.uncharted.kinrill.domain.estimateBorrowInterest
import com.uncharted.kinrill.domain.estimateCreditScenario
import com.uncharted.kinrill.domain.liquidationRisk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigInteger

class CreditRiskTest {
    @Test
    fun warningAndLiquidationThresholdsIncludeTheirBoundaries() {
        val threshold = "0.8".toBigDecimal()
        assertEquals(LiquidationRisk.BelowWarning, liquidationRisk("0.67999".toBigDecimal(), threshold))
        assertEquals(LiquidationRisk.LowBuffer, liquidationRisk("0.68".toBigDecimal(), threshold))
        assertEquals(LiquidationRisk.AtThreshold, liquidationRisk("0.8".toBigDecimal(), threshold))
        assertEquals(LiquidationRisk.AtThreshold, liquidationRisk("1.1".toBigDecimal(), threshold))
        assertNull(liquidationRisk(null, threshold))
        assertNull(liquidationRisk("0.6".toBigDecimal(), "0".toBigDecimal()))
    }

    @Test
    fun scenarioAppliesBorrowFactorAndKeepsLiquidationPriceIndependentOfTheShock() {
        val scenario = checkNotNull(estimateCreditScenario(
            "20".toBigDecimal(), "400".toBigDecimal(), "100".toBigDecimal(), "1".toBigDecimal(),
            "0.8".toBigDecimal(), "1.25".toBigDecimal(), "0.5".toBigDecimal(),
        ))
        assertEquals(1000.0, scenario.collateralUsd.toDouble(), 0.0)
        assertEquals(300.0, scenario.liquidationBufferUsd.toDouble(), 0.0)
        assertEquals(0.5, scenario.adjustedLtv.toDouble(), 0.0)
        assertEquals(31.25, scenario.estimatedLiquidationSolUsd!!.toDouble(), 0.0)
    }

    @Test
    fun annualEffectiveInterestUsesTokenBaseUnits() {
        val debt = BigInteger("100000000")
        assertEquals(BigInteger("12000000"), estimateBorrowInterest(debt, 0.12, 365))
        assertEquals(BigInteger.ZERO, estimateBorrowInterest(debt, 0.0, 30))
        assertNull(estimateBorrowInterest(debt, Double.NaN, 30))
    }
}
