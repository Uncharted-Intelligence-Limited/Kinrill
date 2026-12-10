package com.uncharted.familyvault

import com.uncharted.familyvault.domain.estimateBorrowInterest
import com.uncharted.familyvault.domain.estimateCreditScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigInteger

class CreditRiskTest {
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
