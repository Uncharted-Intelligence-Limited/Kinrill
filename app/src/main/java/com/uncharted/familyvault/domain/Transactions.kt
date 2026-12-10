package com.uncharted.familyvault.domain

import com.funkatronics.encoders.Base58
import java.math.BigInteger

enum class FamilyAction(val code: String, val title: String) {
    Create("create", "Create family"),
    Fund("fund", "Add USDC"),
    FundSol("fundSol", "Add SOL to vault"),
    Limit("limit", "Set allowance"),
    Revoke("revoke", "Revoke allowance"),
    AddAdministrator("addAdmin", "Add co-administrator"),
    Approve("approve", "Approve family proposal"),
    Reject("reject", "Reject family proposal"),
    Cancel("cancel", "Cancel approved proposal"),
    Pay("pay", "Pay from allowance"),
    Move("move", "Move USDC to spending"),
    ShareYield("shareYield", "Share redeemed earnings"),
    DirectPay("directPay", "Pay as administrator"),
    Execute("execute", "Execute approved proposal"),
    Supply("kamino", "Supply USDC"),
    Redeem("kamino", "Redeem savings"),
    Collateralize("kamino", "Place SOL as collateral"),
    Release("kamino", "Withdraw SOL collateral"),
    Borrow("kamino", "Borrow USDC"),
    Repay("kamino", "Repay USDC"),
}

data class TransactionReview(
    val action: FamilyAction,
    val wallet: String,
    val family: String,
    val transactionBase64: String,
    val fee: BigInteger,
    val description: String,
    val minimumSlot: Int,
    val proposalIndex: String?,
    val lastValidBlockHeight: Long,
)

data class FamilyReceipt(
    val signature: String,
    val title: String,
    val status: String,
    val amount: BigInteger?,
    val member: String? = null,
    val timestampSeconds: Long? = null,
    val feePayer: String? = null,
)

data class FamilyProposal(
    val index: String,
    val status: String,
    val approved: Set<String>,
    val description: String,
    val cancelled: Set<String> = emptySet(),
)

data class SavingsEarnings(
    val complete: Boolean,
    val available: BigInteger?,
    val realized: BigInteger?,
    val principal: BigInteger?,
    val receipts: List<SavingsReceipt>,
)

data class SavingsReceipt(
    val kind: String,
    val signature: String,
    val timestampSeconds: Long?,
    val amount: BigInteger,
    val earnings: BigInteger?,
)

private const val SystemProgram = "11111111111111111111111111111111"
private const val SquadsProgram = "SQDS4ep65T869zMMBKyuUq6aD6EgTu8psMjkvj52pCf"
private const val TokenProgram = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
private const val AssociatedTokenProgram = "ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL"
private const val ComputeProgram = "ComputeBudget111111111111111111111111111111"

fun verifyWalletTransaction(bytes: ByteArray, review: TransactionReview) {
    require(bytes.size in 80..1232) { "The transaction size is invalid." }
    val reader = WireReader(bytes)
    val signatures = reader.shortVec()
    require(signatures in 1..2) { "The transaction has unexpected signers." }
    reader.take(signatures * 64)
    require(reader.byte() == 0x80 && reader.byte() == signatures) { "Expected a Solana v0 transaction." }
    reader.take(2)
    val count = reader.shortVec()
    require(count in 1..64) { "The account list is invalid." }
    val keys = List(count) { Base58.encodeToString(reader.take(32)) }
    require(keys.first() == review.wallet) { "The connected wallet must be the transaction fee payer." }
    reader.take(32)
    val instructionCount = reader.shortVec()
    require(instructionCount in 1..12) { "Unexpected number of transaction instructions." }
    val programs = List(instructionCount) {
        val program = keys.getOrNull(reader.byte()) ?: error("Unexpected transaction program.")
        reader.take(reader.shortVec())
        reader.take(reader.shortVec())
        program
    }
    val expected = when (review.action) {
        FamilyAction.Fund -> listOf(AssociatedTokenProgram, TokenProgram)
        FamilyAction.FundSol -> listOf(SystemProgram)
        FamilyAction.Pay -> listOf(AssociatedTokenProgram, SquadsProgram)
        FamilyAction.Execute -> listOf(ComputeProgram, SquadsProgram)
        FamilyAction.Create, FamilyAction.Approve, FamilyAction.Reject, FamilyAction.Cancel -> listOf(SquadsProgram)
        else -> List(if (review.action in setOf(FamilyAction.Limit, FamilyAction.Revoke, FamilyAction.AddAdministrator) && review.proposalIndex == null) 4 else 3) { SquadsProgram }
    }
    require(programs == expected) { "The server returned an unexpected instruction sequence." }
    val lookupCount = reader.shortVec()
    require(lookupCount in 0..4 && (lookupCount == 0 || review.action == FamilyAction.Execute)) { "Unexpected address lookup tables." }
    repeat(lookupCount) {
        reader.take(32)
        reader.take(reader.shortVec())
        reader.take(reader.shortVec())
    }
    require(reader.finished()) { "The transaction contains unexpected trailing data." }
}

private class WireReader(private val source: ByteArray) {
    private var offset = 0

    fun byte() = take(1)[0].toInt() and 255

    fun take(size: Int): ByteArray {
        require(size >= 0 && offset + size <= source.size) { "The Solana transaction is truncated." }
        return source.copyOfRange(offset, offset + size).also { offset += size }
    }

    fun shortVec(): Int {
        var value = 0
        for (shift in 0..14 step 7) {
            val next = byte()
            value = value or ((next and 127) shl shift)
            if (next and 128 == 0) return value.also { require(it <= 65_535) { "Invalid short-vector length." } }
        }
        error("Invalid Solana short-vector length.")
    }

    fun finished() = offset == source.size
}
