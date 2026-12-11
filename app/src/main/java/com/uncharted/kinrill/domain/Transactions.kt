package com.uncharted.kinrill.domain

import java.math.BigDecimal
import java.math.BigInteger

enum class FamilyAction(val code: String, val title: String) {
    Create("create", "Create family"),
    Fund("fund", "Add USDC"),
    FundSol("fundSol", "Add SOL to vault"),
    Limit("limit", "Set allowance"),
    Revoke("revoke", "Revoke allowance"),
    AddAdministrator("addAdmin", "Add co-administrator"),
    RemoveAdministrator("removeAdmin", "Remove administrator"),
    SetApprovalThreshold("approvalThreshold", "Change required approvals"),
    Approve("approve", "Approve family proposal"),
    Reject("reject", "Reject family proposal"),
    Cancel("cancel", "Cancel approved proposal"),
    Pay("pay", "Pay from allowance"),
    Move("move", "Move USDC between vaults"),
    ShareYield("shareYield", "Share redeemed earnings"),
    DirectPay("directPay", "Pay as administrator"),
    Settle("settle", "Settle spending balance"),
    WithdrawSol("withdrawSol", "Withdraw SOL from vault"),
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
    val intent: TransactionIntent = TransactionIntent(),
    val paymentRequestId: String? = null,
    val feePayerLamportChange: BigInteger? = null,
)

data class AllowancePaymentFailure(val recipient: String, val amount: String, val message: String)

data class TransactionIntent(
    val amount: BigInteger? = null,
    val recipient: String? = null,
    val vault: String? = null,
    val member: String? = null,
    val recipients: Set<String> = emptySet(),
    val period: SpendingPeriod? = null,
    val allowance: String? = null,
    val activeAllowances: Set<String> = emptySet(),
    val index: BigInteger? = null,
    val market: String? = null,
    val threshold: Int = 1,
    val withdrawalRate: BigDecimal? = null,
    val settlement: List<SettlementPayment> = emptyList(),
    val newThreshold: Int? = null,
    val trackedRequestId: String? = null,
    val toVault: String? = null,
    val revokedAllowances: Set<String> = emptySet(),
)
internal fun TransactionReview.recoveryOperationKey(): String {
    val payments = intent.settlement.sortedBy { it.recipient }
        .joinToString(",") { "${it.recipient}:${it.amount}" }
    val fields = listOf(
        action.name, family.takeUnless { action == FamilyAction.Create }, intent.amount, intent.recipient,
        intent.vault, intent.toVault, intent.member, intent.recipients.sorted().joinToString(","),
        intent.period, intent.revokedAllowances.sorted().joinToString(",").ifEmpty { intent.allowance.orEmpty() }
            .takeIf { action == FamilyAction.Revoke }, intent.index,
        intent.newThreshold, payments,
    )
    return sha256(fields.joinToString("|") { it?.toString().orEmpty() }.encodeToByteArray())
}

enum class ReceiptAsset(val decimals: Int) { USDC(UsdcDecimals), SOL(SolDecimals) }

data class FamilyReceipt(
    val signature: String?,
    val title: String,
    val status: String,
    val amount: BigInteger?,
    val member: String? = null,
    val timestampSeconds: Long? = null,
    val feePayer: String? = null,
    val recipient: String? = null,
    val allowance: String? = null,
    val submittedAtSeconds: Long? = null,
    val localId: String? = null,
    val allowances: List<String> = emptyList(),
    val asset: ReceiptAsset = ReceiptAsset.USDC,
    val slot: Long? = null,
    val contributor: String? = null,
) {
    val id: String get() = signature ?: requireNotNull(localId)
    val activityWallet: String? get() = member ?: contributor
    fun amountText(): String? = amount?.let { "${formatAmount(it, asset.decimals)} ${asset.name}" }
    fun explorerUrl(): String? = signature?.takeIf { status != "Expired" && Regex("[1-9A-HJ-NP-Za-km-z]{80,90}").matches(it) }
        ?.let { "https://explorer.solana.com/tx/$it?cluster=devnet" }

    fun paymentShareText(): String? {
        if (asset != ReceiptAsset.USDC) return null
        val debit = amount?.takeIf { it.signum() < 0 } ?: return null
        val destination = recipient?.takeIf { Regex("[1-9A-HJ-NP-Za-km-z]{32,44}").matches(it) } ?: return null
        val link = explorerUrl() ?: return null
        if (status != "Confirmed") return null
        return "Kinrill payment receipt\nConfirmed on Solana Devnet\n${formatAmount(debit.abs())} USDC\nRecipient $destination\n$link"
    }
}

data class FamilyProposal(
    val index: String,
    val status: String,
    val approved: Set<String>,
    val description: String,
    val cancelled: Set<String> = emptySet(),
    val address: String? = null,
    val reviewHash: String? = null,
    val rejected: Set<String> = emptySet(),
)

data class SavingsEarnings(
    val complete: Boolean,
    val available: BigInteger?,
    val realized: BigInteger?,
    val principal: BigInteger?,
    val receipts: List<SavingsReceipt>,
    val shared: BigInteger? = null,
)

data class SavingsReceipt(
    val kind: String,
    val signature: String,
    val timestampSeconds: Long?,
    val amount: BigInteger,
    val earnings: BigInteger?,
)
