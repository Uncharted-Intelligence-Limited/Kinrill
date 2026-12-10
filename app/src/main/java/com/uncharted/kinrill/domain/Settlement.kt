package com.uncharted.kinrill.domain

import com.solana.publickey.SolanaPublicKey
import java.math.BigInteger

internal const val MaxSettlementRecipients = 4

data class SettlementPayment(val recipient: String, val amount: BigInteger)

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
