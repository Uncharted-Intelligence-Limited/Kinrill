package com.uncharted.familyvault

import com.uncharted.familyvault.domain.FamilyLink
import com.uncharted.familyvault.domain.SpendingLimit
import com.uncharted.familyvault.domain.SpendingPeriod
import com.uncharted.familyvault.domain.calculateCoverage
import com.uncharted.familyvault.domain.formatAmount
import com.uncharted.familyvault.domain.parseAmount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class FamilyRulesTest {
    private val wallet = "7u3HeHxYDLhnCoErrtycNokbQYbWGzLs6JSDqGAv5PfF"
    private val recipient = "11111111111111111111111111111111"

    @Test
    fun exactUsdcAmounts() {
        assertEquals("12345000001", parseAmount("12345.000001", 6).toString())
        assertEquals("12,345.000001", formatAmount("12345000001".toBigInteger(), 6))
        listOf("1e-6", "0", "0.0000001", "18446744073710").forEach {
            assertThrows(IllegalArgumentException::class.java) { parseAmount(it, 6) }
        }
    }

    @Test
    fun qrRejectsAmbiguousAmountAndNonDevnetNetwork() {
        val request = FamilyLink(FamilyLink.Kind.Pay, recipient, "0.12")
        assertEquals(request, FamilyLink.decode(request.encode()))
        assertThrows(IllegalArgumentException::class.java) { FamilyLink.decode(request.encode() + "&amount=10") }
        assertThrows(IllegalArgumentException::class.java) { FamilyLink.decode(request.encode().replace("devnet", "mainnet")) }
    }

    @Test
    fun elapsedSquadsPeriodAndVaultLiquidityAreIndependent() {
        val limit = SpendingLimit(wallet, wallet, setOf(recipient), "200000".toBigInteger(), "100000".toBigInteger(), SpendingPeriod.Month, 100)
        assertEquals("100000", limit.available(2_592_100).toString())
        assertEquals("200000", limit.available(2_592_101).toString())
        assertEquals("This exceeds your remaining allowance.", limit.paymentError(wallet, recipient, "120000".toBigInteger(), "150000".toBigInteger(), 100))
        assertEquals("The spending vault needs more USDC.", limit.paymentError(wallet, recipient, "120000".toBigInteger(), "80000".toBigInteger(), 2_592_101))
    }

    @Test
    fun netAssetsSubtractDebtAndMissingMarketPriceStaysUnknown() {
        val holdings = mapOf("SOL" to "5".toBigDecimal(), "USDC" to "100".toBigDecimal())
        val prices = mapOf("SOL" to "100".toBigDecimal(), "USDC" to "1".toBigDecimal())
        val coverage = calculateCoverage(holdings, prices, "20000000".toBigInteger(), "100000000".toBigInteger(), "300000000".toBigInteger())
        assertEquals("580", coverage.netUsd?.stripTrailingZeros()?.toPlainString())
        assertEquals("200000000", coverage.spendingGap.toString())
        assertNull(calculateCoverage(holdings, emptyMap(), "0".toBigInteger(), "0".toBigInteger(), "0".toBigInteger()).netUsd)
    }
}
