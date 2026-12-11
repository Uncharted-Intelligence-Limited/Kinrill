package com.uncharted.kinrill

import com.uncharted.kinrill.data.MarketPrices
import com.uncharted.kinrill.domain.FamilyLink
import com.uncharted.kinrill.domain.FamilyReceipt
import com.uncharted.kinrill.domain.ReservePortfolio
import com.uncharted.kinrill.domain.SavingsEarnings
import com.uncharted.kinrill.domain.SettlementContribution
import com.uncharted.kinrill.domain.SettlementPayment
import com.uncharted.kinrill.domain.SpendingLimit
import com.uncharted.kinrill.domain.SpendingPeriod
import com.uncharted.kinrill.domain.allowanceFunding
import com.uncharted.kinrill.domain.calculateCoverage
import com.uncharted.kinrill.domain.estimateEarningsPlan
import com.uncharted.kinrill.domain.formatAmount
import com.uncharted.kinrill.domain.parseAmount
import com.uncharted.kinrill.domain.paymentFunding
import com.uncharted.kinrill.domain.proportionalSettlement
import com.uncharted.kinrill.domain.simulateReserve
import com.uncharted.kinrill.domain.suggestedShare
import com.uncharted.kinrill.domain.walletMessageSignature
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.math.BigInteger

class FamilyRulesTest {
    private val wallet = "7u3HeHxYDLhnCoErrtycNokbQYbWGzLs6JSDqGAv5PfF"
    private val recipient = "11111111111111111111111111111111"

    @Test
    fun proportionalSettlementOmitsZeroPayoutsAndBreaksRoundingTiesByWallet() {
        val contributions = listOf(SettlementContribution("wallet-b", BigInteger.TEN), SettlementContribution("wallet-a", BigInteger.TEN))
        assertEquals(listOf(SettlementPayment("wallet-a", BigInteger.ONE)), proportionalSettlement(BigInteger.ONE, contributions))
        assertEquals(listOf(SettlementPayment("wallet-a", BigInteger.TWO), SettlementPayment("wallet-b", BigInteger.ONE)),
            proportionalSettlement(3.toBigInteger(), contributions.reversed()))
    }

    @Test
    fun walletApprovalAcceptsDetachedSignaturesAndRejectsOtherSignedMessages() {
        val message = "A family payment request".encodeToByteArray()
        val signature = ByteArray(64) { it.toByte() }
        assertArrayEquals(signature, walletMessageSignature(message, signature))
        assertArrayEquals(signature, walletMessageSignature(message, message + signature))
        val different = message.copyOf().apply { this[0] = 0 }
        assertThrows(IllegalArgumentException::class.java) { walletMessageSignature(message, different + signature) }
        assertThrows(IllegalArgumentException::class.java) { walletMessageSignature(message, message + signature.copyOf(63)) }
        assertThrows(IllegalArgumentException::class.java) { walletMessageSignature(message, message + signature + signature) }
    }

    @Test
    fun onlyConfirmedPaymentsWithAVerifiedRecipientProduceShareText() {
        val signature = "2".repeat(88)
        val payment = FamilyReceipt(signature, "Allowance payment", "Confirmed", -5_500_000.toBigInteger(), recipient = recipient)
        assertEquals("Kinrill payment receipt\nConfirmed on Solana Devnet\n5.50 USDC\nRecipient $recipient\n" +
            "https://explorer.solana.com/tx/$signature?cluster=devnet", payment.paymentShareText())
        assertNull(payment.copy(status = "Failed").paymentShareText())
        assertNull(payment.copy(recipient = null).paymentShareText())
        assertNull(payment.copy(signature = "invalid").paymentShareText())
        assertNull(payment.copy(amount = BigInteger.ONE).paymentShareText())
    }

    @Test
    fun exactUsdcAmounts() {
        assertEquals("12345000001", parseAmount("12345.000001", 6).toString())
        assertEquals("12,345.000001", formatAmount("12345000001".toBigInteger(), 6))
        listOf("1e-6", "0", "0.0000001", "18446744073710").forEach {
            assertThrows(IllegalArgumentException::class.java) { parseAmount(it, 6) }
        }
        assertEquals(BigInteger.ZERO, parseAmount("0", 6, allowZero = true))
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
        assertEquals(2_592_101L, limit.nextRefill(2_592_100))
        assertEquals(5_184_101L, limit.nextRefill(2_592_101))
        assertEquals(7_776_101L, limit.nextRefill(5_184_100))
        assertNull(limit.nextRefill(0))
        assertNull(limit.copy(period = SpendingPeriod.OneTime).nextRefill(2_592_101))
        assertEquals("This exceeds your remaining allowance.", limit.paymentError(wallet, recipient, "120000".toBigInteger(), "150000".toBigInteger(), 100))
        assertEquals("The spending vault needs more USDC.", limit.paymentError(wallet, recipient, "120000".toBigInteger(), "80000".toBigInteger(), 2_592_101))
    }

    @Test
    fun allowanceFundingCountsEachSquadsAccountOnceAndIncludesEligibleRefills() {
        val shared = SpendingLimit("shared", wallet, setOf(recipient), 200.toBigInteger(), 100.toBigInteger(), SpendingPeriod.Day, 100)
        val oneTime = SpendingLimit("once", wallet, emptySet(), 500.toBigInteger(), 50.toBigInteger(), SpendingPeriod.OneTime, 100)
        val grants = listOf(shared, shared.copy(member = recipient), oneTime)
        val spending = 180.toBigInteger()

        val beforeRefill = requireNotNull(allowanceFunding(grants, spending, 86_500))
        assertEquals(150.toBigInteger(), beforeRefill.authorized)
        assertEquals(150.toBigInteger(), beforeRefill.covered)
        assertEquals(BigInteger.ZERO, beforeRefill.shortfall)

        val afterRefill = requireNotNull(allowanceFunding(grants, spending, 86_501))
        assertEquals(250.toBigInteger(), afterRefill.authorized)
        assertEquals(spending, afterRefill.covered)
        assertEquals(70.toBigInteger(), afterRefill.shortfall)
    }

    @Test
    fun allowanceFundingRequiresAClockOnlyWhenItCouldChangeTheTotal() {
        val grant = SpendingLimit("periodic", wallet, setOf(recipient), 100.toBigInteger(), 80.toBigInteger(), SpendingPeriod.Week, 100)
        assertNull(allowanceFunding(listOf(grant), 50.toBigInteger(), 0))
        assertNull(allowanceFunding(listOf(grant), null, 100))

        val full = grant.copy(remaining = grant.amount)
        val oneTime = grant.copy(address = "once", period = SpendingPeriod.OneTime)
        val funding = requireNotNull(allowanceFunding(listOf(full, oneTime), BigInteger.ZERO, 0))
        assertEquals(180.toBigInteger(), funding.authorized)
        assertEquals(BigInteger.ZERO, funding.covered)
    }

    @Test
    fun netAssetsSubtractDebtAndMissingMarketPriceStaysUnknown() {
        val holdings = mapOf("SOL" to "5".toBigDecimal(), "USDC" to "100".toBigDecimal())
        val prices = mapOf("SOL" to "100".toBigDecimal(), "USDC" to "1".toBigDecimal())
        val coverage = calculateCoverage(holdings, prices, "20000000".toBigInteger(), "100000000".toBigInteger(), "300000000".toBigInteger())
        assertEquals("580", coverage.netValue?.stripTrailingZeros()?.toPlainString())
        assertEquals("200000000", coverage.spendingGap.toString())
        assertNull(calculateCoverage(holdings, emptyMap(), "0".toBigInteger(), "0".toBigInteger(), "0".toBigInteger()).netValue)
    }

    @Test
    fun roundedMonthsCannotHideASmallReserveShortfall() {
        val budget = parseAmount("300", 6)
        val holdings = mapOf("USDC" to "299.999999".toBigDecimal())
        val prices = mapOf("USDC" to "0.97".toBigDecimal())
        val coverage = calculateCoverage(holdings, prices, BigInteger.ZERO, BigInteger.ZERO, budget)
        assertEquals("1.00", coverage.months?.toPlainString())
        assertEquals(false, coverage.canCover(budget))
        assertEquals(true, coverage.canCover(budget - BigInteger.ONE))
        assertNull(calculateCoverage(holdings, emptyMap(), BigInteger.ZERO, BigInteger.ZERO, budget).canCover(budget))
    }

    @Test
    fun changingSolAndSkrPricesChangesCoverageWithoutIncreasingSpendableUsdc() {
        val portfolio = ReservePortfolio(
            holdings = mapOf("SOL" to "5".toBigDecimal(), "SKR" to "5000".toBigDecimal(), "USDC" to "100".toBigDecimal()),
            spendableUsdc = BigInteger.valueOf(100_000_000), monthlyUsdc = BigInteger.valueOf(300_000_000), debtUsdc = BigInteger.ZERO,
        )
        val prices = mapOf("SOL" to "100".toBigDecimal(), "SKR" to "0.02".toBigDecimal(), "USDC" to "1".toBigDecimal())
        val scenario = simulateReserve(portfolio, prices, mapOf("SOL" to -30, "SKR" to -50))
        assertEquals("700", scenario.reference.netValue?.stripTrailingZeros()?.toPlainString())
        assertEquals("2.33", scenario.reference.months?.toPlainString())
        assertEquals("500", scenario.projected.netValue?.stripTrailingZeros()?.toPlainString())
        assertEquals("1.67", scenario.projected.months?.toPlainString())
        assertEquals(BigInteger.valueOf(200_000_000), scenario.projected.spendingGap)
        val missing = simulateReserve(portfolio, prices - "SKR", emptyMap())
        assertNull(missing.projected.netValue)
        assertNull(missing.projected.months)
        assertEquals(scenario.projected.spendingGap, missing.projected.spendingGap)
    }

    @Test
    fun conversionUsesLiquidSolAndTheUsdcQuoteWithoutCountingCollateral() {
        val portfolio = ReservePortfolio(
            holdings = mapOf("SOL" to "5".toBigDecimal(), "SKR" to "5000".toBigDecimal(), "USDC" to "100".toBigDecimal()),
            spendableUsdc = parseAmount("100", 6), monthlyUsdc = parseAmount("300", 6), debtUsdc = BigInteger.ZERO,
            liquidSol = "1".toBigDecimal(),
        )
        val prices = mapOf("SOL" to "100".toBigDecimal(), "SKR" to "0.02".toBigDecimal(), "USDC" to "0.90".toBigDecimal())
        val shocks = mapOf("SOL" to -30, "SKR" to -50)
        val scenario = simulateReserve(portfolio, prices, shocks)
        assertEquals("2.571428572", scenario.conversions.getValue("SOL").neededUnits.toPlainString())
        assertEquals(parseAmount("77.777777", 6), scenario.conversions.getValue("SOL").usdcValue)
        assertEquals(parseAmount("55.555555", 6), scenario.conversions.getValue("SKR").usdcValue)
        assertEquals(parseAmount("66.666668", 6), scenario.gapAfterConversion)
        assertEquals(parseAmount("200", 6), scenario.projected.spendingGap)

        val missing = simulateReserve(portfolio, prices - "SKR", shocks)
        assertEquals(setOf("SOL"), missing.conversions.keys)
        assertNull(missing.gapAfterConversion)
        val noLiquidSol = simulateReserve(portfolio.copy(liquidSol = "0".toBigDecimal()), prices, shocks)
        assertEquals(setOf("SKR"), noLiquidSol.conversions.keys)
        assertThrows(IllegalArgumentException::class.java) { simulateReserve(portfolio.copy(liquidSol = "6".toBigDecimal()), prices, shocks) }
    }

    @Test
    fun localReferencesUseTheUsdcQuoteAndLeaveMissingPricesUnknown() {
        val prices = MarketPrices(prices = mapOf("USDC" to "0.97".toBigDecimal()), asOf = 1, stale = false,
            fiatPrices = mapOf("EUR" to mapOf("USDC" to "0.873".toBigDecimal())))
        val amount = parseAmount("100", 6)
        assertEquals("87.3", prices.valueOfUsdc(amount, "EUR")?.stripTrailingZeros()?.toPlainString())
        assertEquals("90", prices.displayUsdIn("100".toBigDecimal(), "EUR")?.stripTrailingZeros()?.toPlainString())
        assertEquals(0, prices.valueOfUsdc(BigInteger.ZERO, "EUR")?.signum())
        assertNull(prices.valueOfUsdc(amount, "HKD"))
        assertNull(prices.displayUsdIn("100".toBigDecimal(), "HKD"))
    }

    @Test
    fun earningsPlanSplitsAnnualYieldAndShowsTheMonthlyAverage() {
        val principal = parseAmount("20000", 6)
        val plan = estimateEarningsPlan(principal, "5".toBigDecimal(), 60)
        assertEquals("1000.00", plan.annualEarnings.toPlainString())
        assertEquals("600.00", plan.annualShared.toPlainString())
        assertEquals("400.00", plan.annualRetained.toPlainString())
        assertEquals("50.00", plan.monthlyShared.toPlainString())

        val allShared = estimateEarningsPlan(principal, "5".toBigDecimal(), 100)
        val allRetained = estimateEarningsPlan(principal, "5".toBigDecimal(), 0)
        assertEquals(allShared.annualEarnings, allShared.annualShared)
        assertEquals(allRetained.annualEarnings, allRetained.annualRetained)
        assertEquals("83.33", allShared.monthlyShared.toPlainString())
    }

    @Test
    fun suggestedEarningsShareAccountsForConfirmedTransfersAndAvailableCash() {
        val history = SavingsEarnings(complete = true, available = parseAmount("80", 6), realized = parseAmount("100", 6),
            principal = BigInteger.ZERO, receipts = emptyList(), shared = parseAmount("20", 6))
        assertEquals(parseAmount("40", 6), history.suggestedShare(60))
        assertEquals(BigInteger.ZERO, history.copy(shared = parseAmount("60", 6)).suggestedShare(60))
        assertEquals(parseAmount("15", 6), history.copy(available = parseAmount("15", 6)).suggestedShare(60))
        assertEquals(BigInteger.ZERO, history.copy(realized = BigInteger.ONE).suggestedShare(60))
        assertNull(history.copy(shared = null).suggestedShare(60))
        assertNull(history.copy(complete = false).suggestedShare(60))
    }

    @Test
    fun paymentFundingCapsEachTransferAndKeepsUnknownFundingGapsUnknown() {
        val amount = BigInteger.valueOf(100)
        val spending = BigInteger.valueOf(40)
        val withUnknownSpending = paymentFunding(amount, null, amount, amount)
        assertNull(withUnknownSpending.gap)
        assertNull(withUnknownSpending.moveFromSavings)
        assertNull(withUnknownSpending.moveFromCredit)
        assertNull(withUnknownSpending.gapAfterLiquidFunds)
        val withUnknownCredit = paymentFunding(amount, spending, BigInteger.ZERO, null)
        assertEquals(BigInteger.valueOf(60), withUnknownCredit.gap)
        assertNull(withUnknownCredit.gapAfterLiquidFunds)
        val coveredByCredit = paymentFunding(amount, spending, null, amount)
        assertEquals(BigInteger.valueOf(60), coveredByCredit.moveFromCredit)
        assertEquals(BigInteger.ZERO, coveredByCredit.gapAfterLiquidFunds)
        val coveredBySavings = paymentFunding(amount, spending, amount, BigInteger.ZERO)
        assertEquals(BigInteger.valueOf(60), coveredBySavings.moveFromSavings)
        assertEquals(BigInteger.ZERO, coveredBySavings.gapAfterLiquidFunds)
        val coveredInPart = paymentFunding(amount, spending, BigInteger.valueOf(15), BigInteger.valueOf(20))
        assertEquals(BigInteger.valueOf(25), coveredInPart.gapAfterLiquidFunds)
    }
}
