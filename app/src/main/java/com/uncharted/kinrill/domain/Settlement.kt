package com.uncharted.kinrill.domain

import com.solana.publickey.SolanaPublicKey
import java.math.BigInteger

internal const val MaxSettlementRecipients = 4

data class SettlementPayment(val recipient: String, val amount: BigInteger)
data class SettlementContribution(val wallet: String, val amount: BigInteger)
data class SettlementContributions(val complete: Boolean, val entries: List<SettlementContribution>)

internal fun settlementPayments(inputs: List<Pair<String, String>>): List<SettlementPayment> {
    require(inputs.size in 1..MaxSettlementRecipients) { "Enter between one and four settlement recipients." }
    val payments = inputs.map { (address, amount) ->
        val wallet = address.trim()
        require(wallet != "11111111111111111111111111111111" &&
            runCatching { SolanaPublicKey.from(wallet).base58() }.getOrNull() == wallet) {
            "Enter a valid Solana wallet for each recipient."
        }
        SettlementPayment(wallet, parseAmount(amount, UsdcDecimals))
    }
    require(payments.map { it.recipient }.distinct().size == payments.size) { "Enter each recipient only once." }
    return payments
}

internal fun splitSettlement(balance: BigInteger, count: Int): List<BigInteger> {
    require(count in 1..MaxSettlementRecipients && balance >= count.toBigInteger())
    val (equalAmount, remainder) = balance.divideAndRemainder(count.toBigInteger())
    return List(count) { index -> if (index < remainder.toInt()) equalAmount + BigInteger.ONE else equalAmount }
}

internal fun proportionalSettlement(balance: BigInteger, contributions: List<SettlementContribution>): List<SettlementPayment> {
    require(balance.signum() > 0 && contributions.size in 1..MaxSettlementRecipients)
    require(contributions.all { it.amount.signum() > 0 } && contributions.map { it.wallet }.distinct().size == contributions.size)
    val sorted = contributions.sortedBy { it.wallet }
    val total = sorted.fold(BigInteger.ZERO) { sum, contribution -> sum + contribution.amount }
    val shares = sorted.map { (balance * it.amount).divideAndRemainder(total) }
    val unallocated = balance - shares.fold(BigInteger.ZERO) { sum, share -> sum + share[0] }
    val roundingRecipients = shares.indices.sortedByDescending { shares[it][1] }.take(unallocated.toInt()).toSet()
    return sorted.mapIndexed { index, contribution ->
        val amount = shares[index][0] + if (index in roundingRecipients) BigInteger.ONE else BigInteger.ZERO
        SettlementPayment(contribution.wallet, amount)
    }.filter { it.amount.signum() > 0 }
}
