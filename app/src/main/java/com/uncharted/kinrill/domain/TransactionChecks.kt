package com.uncharted.kinrill.domain

import com.solana.publickey.ProgramDerivedAddress
import com.solana.publickey.SolanaPublicKey
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import java.security.MessageDigest

private const val SystemProgram = "11111111111111111111111111111111"
private const val SquadsProgram = "SQDS4ep65T869zMMBKyuUq6aD6EgTu8psMjkvj52pCf"
private const val TokenProgram = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
private const val AssociatedTokenProgram = "ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL"
private const val ComputeProgram = "ComputeBudget111111111111111111111111111111"
private const val MemoProgram = "MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr"
private const val KaminoProgram = "KLend2g3cP87fffoy8q1mQqGKjrxjC8boSyAYavgmjD"
private const val WrappedSolMint = "So11111111111111111111111111111111111111112"
private val configActions = setOf(FamilyAction.Limit, FamilyAction.Revoke, FamilyAction.AddAdministrator,
    FamilyAction.RemoveAdministrator, FamilyAction.SetApprovalThreshold)
private val vaultSeed = "vault".encodeToByteArray()
private val squadsSeed = "multisig".encodeToByteArray()
private val transactionSeed = "transaction".encodeToByteArray()
private val proposalSeed = "proposal".encodeToByteArray()
private val kaminoDecimalContext = MathContext(20, RoundingMode.HALF_UP)

internal suspend fun verifyWalletTransaction(bytes: ByteArray, review: TransactionReview): WireTransaction {
    val tx = decodeWalletTransaction(bytes, permitLookups = review.action == FamilyAction.Execute)
    require(tx.signers.first() == review.wallet) { "The connected wallet must be the fee payer." }
    require(tx.signers.size == if (review.action == FamilyAction.Create) 2 else 1) { "Unexpected wallet signers." }
    val instructions = tx.instructions
    val intent = review.intent
    when (review.action) {
        FamilyAction.Create -> verifyCreate(instructions.single(), review, tx.signers[1])
        FamilyAction.FundSol -> {
            val destination = vault(review.family, vaultIndex(intent.vault))
            verifySolTransfer(instructions.single(), review.wallet, destination, intent.amount)
        }
        FamilyAction.Fund -> verifyUsdcTransfer(instructions, review.wallet, vault(review.family, vaultIndex(intent.vault)), intent.amount)
        FamilyAction.Pay -> verifyAllowancePayment(instructions, review)
        FamilyAction.Move -> {
            if (intent.toVault == null) {
                verifyProposalCreation(instructions, review)
            } else {
                require(instructions.size == 4) { "Unexpected family transfer instructions." }
                verifyTokenSetup(instructions.first(), review.wallet, vault(review.family, vaultIndex(intent.toVault)), DevnetUsdcMint)
                verifyProposalCreation(instructions.drop(1), review)
            }
        }
        FamilyAction.Settle -> {
            val payments = intent.settlement
            require(payments.size in 1..MaxSettlementRecipients && instructions.size == payments.size + 3) {
                "Unexpected settlement instructions."
            }
            for ((index, payment) in payments.withIndex()) {
                verifyTokenSetup(instructions[index], review.wallet, payment.recipient, DevnetUsdcMint)
            }
            verifyProposalCreation(instructions.drop(payments.size), review)
        }
        FamilyAction.Approve -> verifyVote(instructions.single(), review, "proposal_approve", requireNotNull(intent.index))
        FamilyAction.Reject -> verifyVote(instructions.single(), review, "proposal_reject", requireNotNull(intent.index))
        FamilyAction.Cancel -> verifyVote(instructions.single(), review, "proposal_cancel", requireNotNull(intent.index))
        FamilyAction.Execute -> verifyExecution(instructions, review, requireNotNull(intent.index))
        else -> verifyProposalCreation(instructions, review)
    }
    return tx
}

private suspend fun verifyCreate(ix: WireInstruction, review: TransactionReview, createKey: String) {
    val args = ix.anchor(SquadsProgram, "multisig_create_v2")
    val config = derive(SquadsProgram, squadsSeed, "program_config".encodeToByteArray())
    val family = derive(SquadsProgram, squadsSeed, squadsSeed, keyBytes(createKey))
    require(review.family == family && ix.accounts.size == 6 && ix.accounts.first() == config &&
        ix.accounts.drop(2) == listOf(family, createKey, review.wallet, SystemProgram)) { "The new family address does not match." }
    require(args.byte() == 0 && args.u16() == 1 && args.length(1) == 1 && args.key() == review.wallet &&
        args.byte() == 7 && args.u32() == 0L && args.byte() == 1 && args.key() == review.wallet) {
        "The family has unexpected administrators or settings."
    }
    args.optionalMemo()
    args.requireEnd()
}

private fun verifySolTransfer(ix: WireInstruction, source: String, destination: String, amount: BigInteger?) {
    require(ix.program == SystemProgram && ix.accounts == listOf(source, destination)) { "The SOL transfer accounts do not match." }
    val data = WireReader(ix.data)
    require(data.u32() == 2L && data.u64() == amount) { "The SOL transfer amount does not match." }
    data.requireEnd()
}

private suspend fun verifyUsdcTransfer(instructions: List<WireInstruction>, source: String, destination: String, amount: BigInteger?) {
    require(instructions.size == 2) { "Unexpected token transfer instructions." }
    val destinationAta = verifyTokenSetup(instructions[0], source, destination, DevnetUsdcMint)
    verifyUsdcDebit(instructions[1], source, destinationAta, amount)
}

private suspend fun verifyUsdcDebit(transfer: WireInstruction, source: String, destinationAta: String, amount: BigInteger?) {
    require(transfer.program == TokenProgram &&
        transfer.accounts == listOf(tokenAccount(source, DevnetUsdcMint), DevnetUsdcMint, destinationAta, source)) {
        "The USDC source or recipient does not match."
    }
    val data = WireReader(transfer.data)
    require(data.byte() == 12 && data.u64() == amount && data.byte() == UsdcDecimals) { "The USDC transfer amount does not match." }
    data.requireEnd()
}

private suspend fun verifyAllowancePayment(instructions: List<WireInstruction>, review: TransactionReview) {
    require(instructions.size == 2) { "Unexpected allowance payment instructions." }
    val intent = review.intent
    val recipient = requireNotNull(intent.recipient)
    val destination = verifyTokenSetup(instructions[0], review.wallet, recipient, DevnetUsdcMint)
    val source = vault(review.family, 0)
    val payment = instructions[1]
    val allowance = payment.accounts.getOrNull(2)
    require(allowance != null && (intent.activeAllowances.isEmpty() || allowance in intent.activeAllowances) &&
        payment.accounts == listOf(review.family, review.wallet, allowance, source, recipient, SystemProgram, DevnetUsdcMint,
            tokenAccount(source, DevnetUsdcMint), destination, TokenProgram)) { "The allowance payment accounts do not match." }
    val data = payment.anchor(SquadsProgram, "spending_limit_use")
    require(data.u64() == intent.amount && data.byte() == UsdcDecimals) { "The allowance payment amount does not match." }
    data.optionalMemo()
    data.requireEnd()
}

private suspend fun verifyTokenSetup(ix: WireInstruction, payer: String, owner: String, mint: String): String {
    val associated = tokenAccount(owner, mint)
    require(ix.program == AssociatedTokenProgram && ix.data.contentEquals(byteArrayOf(1)) &&
        ix.accounts == listOf(payer, associated, owner, mint, SystemProgram, TokenProgram)) {
        "The token account does not match the recipient or mint."
    }
    return associated
}

private suspend fun verifyVote(ix: WireInstruction, review: TransactionReview, name: String, index: BigInteger) {
    require(ix.accounts == listOf(review.family, review.wallet, proposal(review.family, index))) { "The selected Squads proposal does not match." }
    val data = ix.anchor(SquadsProgram, name)
    data.optionalMemo()
    data.requireEnd()
}

private suspend fun verifyExecution(instructions: List<WireInstruction>, review: TransactionReview, index: BigInteger) {
    require(instructions.size == 2)
    val compute = instructions.first()
    val budget = WireReader(compute.data)
    require(compute.program == ComputeProgram && compute.accounts.isEmpty() &&
        budget.byte() == 2 && budget.u32() in 1..1_400_000L) { "Unexpected execution fee instructions." }
    budget.requireEnd()
    val ix = instructions.last()
    val proposal = proposal(review.family, index)
    val transaction = transaction(review.family, index)
    when {
        ix.hasTag("vault_transaction_execute") -> {
            require(ix.accounts.take(4) == listOf(review.family, proposal, transaction, review.wallet)) {
                "The approved vault proposal does not match."
            }
            ix.anchor(SquadsProgram, "vault_transaction_execute").requireEnd()
        }
        else -> verifyConfigExecution(ix, review, proposal, transaction)
    }
}

private fun verifyConfigExecution(ix: WireInstruction, review: TransactionReview, proposal: String, transaction: String) {
    require(ix.accounts.take(6) == listOf(review.family, review.wallet, proposal, transaction, review.wallet, SystemProgram)) {
        "The approved configuration proposal does not match."
    }
    ix.anchor(SquadsProgram, "config_transaction_execute").requireEnd()
}

private suspend fun verifyProposalCreation(instructions: List<WireInstruction>, review: TransactionReview) {
    val configure = review.action in configActions
    val deferred = review.proposalIndex != null
    require((configure || deferred) && instructions.size == if (deferred) 3 else 4) { "Unexpected proposal instructions." }
    val createProposal = instructions[1]
    val proposalArgs = createProposal.anchor(SquadsProgram, "proposal_create")
    val index = proposalArgs.u64()
    require(index.signum() > 0 && (!deferred || index.toString() == review.proposalIndex) && proposalArgs.byte() == 0) {
        "The created Squads proposal index does not match."
    }
    proposalArgs.requireEnd()
    val proposal = proposal(review.family, index)
    val transaction = transaction(review.family, index)
    require(createProposal.accounts == listOf(review.family, proposal, review.wallet, review.wallet, SystemProgram) &&
        instructions.first().accounts == listOf(review.family, transaction, review.wallet, review.wallet, SystemProgram)) {
        "The proposal belongs to an unexpected family or administrator."
    }
    verifyVote(instructions[2], review, "proposal_approve", index)
    if (configure) {
        val targets = verifyConfigChange(instructions.first(), review)
        if (!deferred) {
            verifyConfigExecution(instructions.last(), review, proposal, transaction)
            require(instructions.last().accounts.drop(6) == targets) { "The allowance accounts do not match." }
        }
    } else verifyVaultChange(instructions.first(), review)
}

private suspend fun verifyConfigChange(ix: WireInstruction, review: TransactionReview): List<String> {
    val data = ix.anchor(SquadsProgram, "config_transaction_create")
    val intent = review.intent
    val count = data.length(if (review.action == FamilyAction.Revoke) intent.revokedAllowances.size.coerceAtLeast(1) else 2)
    val targets = buildList {
        when (review.action) {
            FamilyAction.Limit -> {
                val expectedActions = if (intent.allowance == null) setOf(4) else setOf(4, 5)
                require(count == expectedActions.size) { "Unexpected allowance changes." }
                val verifiedActions = mutableSetOf<Int>()
                repeat(count) {
                    val action = data.byte()
                    require(action in expectedActions && verifiedActions.add(action)) { "Unexpected allowance changes." }
                    when (action) {
                        4 -> {
                            val createKey = data.take(32)
                            require(data.byte() == 0 && data.key() == DevnetUsdcMint && data.u64() == intent.amount &&
                                data.byte() == intent.period?.ordinal && data.length(1) == 1 && data.key() == intent.member) {
                                "The allowance member, amount or period does not match."
                            }
                            val recipients = List(data.length(8)) { data.key() }
                            require(recipients.size == intent.recipients.size && recipients.toSet() == intent.recipients) {
                                "The allowance recipients do not match."
                            }
                            add(derive(SquadsProgram, squadsSeed, keyBytes(review.family), "spending_limit".encodeToByteArray(), createKey))
                        }
                        5 -> {
                            val removed = data.key()
                            require(removed == intent.allowance) { "The allowance being replaced does not match." }
                            add(removed)
                        }
                    }
                }
            }
            FamilyAction.Revoke -> {
                val expected = intent.revokedAllowances.ifEmpty { setOf(requireNotNull(intent.allowance)) }
                require(count == expected.size) { "The allowances to revoke do not match." }
                val removed = List(count) {
                    require(data.byte() == 5) { "Unexpected allowance change." }
                    data.key()
                }
                require(removed.toSet() == expected) { "The allowances to revoke do not match." }
                addAll(removed)
            }
            FamilyAction.AddAdministrator -> {
                require(count == if (intent.threshold < 2) 2 else 1)
                require(data.byte() == 0 && data.key() == intent.member && data.byte() == 7) { "The new administrator does not match." }
                if (count == 2) require(data.byte() == 2 && data.u16() == 2) { "The approval threshold does not match." }
            }
            FamilyAction.RemoveAdministrator -> {
                val threshold = requireNotNull(intent.newThreshold)
                require(threshold in 1..intent.threshold && count == if (threshold == intent.threshold) 1 else 2) {
                    "The administrator removal settings do not match."
                }
                require(data.byte() == 1 && data.key() == intent.member) { "The removed administrator does not match." }
                if (count == 2) require(data.byte() == 2 && data.u16() == threshold) { "The approval threshold does not match." }
            }
            FamilyAction.SetApprovalThreshold -> {
                val threshold = requireNotNull(intent.newThreshold)
                require(threshold in 1..65_535 && threshold != intent.threshold && count == 1 && data.byte() == 2 && data.u16() == threshold) {
                    "The approval threshold does not match."
                }
            }
            else -> error("Unexpected proposal configuration.")
        }
    }
    data.optionalMemo()
    data.requireEnd()
    return targets
}

private suspend fun verifyVaultChange(ix: WireInstruction, review: TransactionReview) {
    val intent = review.intent
    val index = when (review.action) {
        FamilyAction.DirectPay, FamilyAction.Settle -> 0
        FamilyAction.Move, FamilyAction.WithdrawSol -> vaultIndex(intent.vault)
        FamilyAction.ShareYield, FamilyAction.Supply, FamilyAction.Redeem -> 1
        FamilyAction.Collateralize, FamilyAction.Release, FamilyAction.Borrow, FamilyAction.Repay -> 2
        else -> error("Unexpected vault operation.")
    }
    val data = ix.anchor(SquadsProgram, "vault_transaction_create")
    require(data.byte() == index && data.byte() == 0) { "The source vault or signers do not match." }
    val message = decodeVaultMessage(data.take(data.length(ix.data.size)))
    data.optionalMemo()
    data.requireEnd()
    val owner = vault(review.family, index)
    require(message.signer == owner) { "The vault message authority does not match." }
    when (review.action) {
        FamilyAction.DirectPay -> {
            val requestId = intent.trackedRequestId
            if (requestId != null) {
                require(message.instructions.size == 3) { "The payment request marker is missing." }
                val memo = message.instructions[2]
                require(memo.program == MemoProgram && memo.accounts == listOf(owner) &&
                    memo.data.decodeToString() == "Kinrill request $requestId") { "The proposal does not match this payment request." }
            }
            val transfer = if (requestId == null) message.instructions else message.instructions.take(2)
            verifyUsdcTransfer(transfer, owner, requireNotNull(intent.recipient), intent.amount)
        }
        FamilyAction.Settle -> {
            require(message.instructions.size == intent.settlement.size) { "The settlement transfers do not match." }
            for ((position, payment) in intent.settlement.withIndex()) {
                verifyUsdcDebit(message.instructions[position], owner, tokenAccount(payment.recipient, DevnetUsdcMint), payment.amount)
            }
        }
        FamilyAction.Move -> {
            val destinationIndex = vaultIndex(intent.toVault ?: "spending")
            require(destinationIndex != index) { "Use two different family vaults." }
            val destination = vault(review.family, destinationIndex)
            if (intent.toVault == null) verifyUsdcTransfer(message.instructions, owner, destination, intent.amount)
            else verifyUsdcDebit(message.instructions.single(), owner, tokenAccount(destination, DevnetUsdcMint), intent.amount)
        }
        FamilyAction.WithdrawSol -> verifySolTransfer(message.instructions.single(), owner, requireNotNull(intent.recipient), intent.amount)
        FamilyAction.ShareYield -> {
            require(message.instructions.size == 3)
            verifyUsdcTransfer(message.instructions.take(2), owner, vault(review.family, 0), intent.amount)
            val memo = message.instructions[2]
            require(memo.program == MemoProgram && memo.accounts == listOf(owner) &&
                memo.data.decodeToString() == "Kinrill earnings transfer") { "Unexpected savings transfer instructions." }
        }
        else -> verifyKaminoAction(message.instructions, review, owner)
    }
}

private suspend fun verifyKaminoAction(instructions: List<WireInstruction>, review: TransactionReview, owner: String) {
    val action = review.action
    val native = action == FamilyAction.Collateralize || action == FamilyAction.Release
    val mint = if (native) WrappedSolMint else DevnetUsdcMint
    val ata = verifyTokenSetup(instructions.first(), owner, owner, mint)
    var actions = instructions.drop(1)
    if (action == FamilyAction.Collateralize) {
        verifySolTransfer(actions[0], owner, ata, review.intent.amount)
        verifyTokenOperation(actions[1], 17, listOf(ata))
        actions = actions.drop(2)
    }
    if (action == FamilyAction.Release) {
        verifyTokenOperation(actions.last(), 9, listOf(ata, owner, owner))
        actions = actions.dropLast(1)
    }
    val (instructionName, account, mintIndex) = when (action) {
        FamilyAction.Supply, FamilyAction.Collateralize -> Triple("deposit_reserve_liquidity_and_obligation_collateral_v2", 9, 5)
        FamilyAction.Redeem, FamilyAction.Release -> Triple("withdraw_obligation_collateral_and_redeem_reserve_collateral_v2", 9, 5)
        FamilyAction.Borrow -> Triple("borrow_obligation_liquidity_v2", 8, 5)
        FamilyAction.Repay -> Triple("repay_obligation_liquidity_v2", 6, 4)
        else -> error("Unexpected Kamino operation.")
    }
    require(actions.all { it.program == KaminoProgram }) { "The proposal contains an unexpected lending program." }
    val operation = actions.single { it.hasTag(instructionName) }
    val market = requireNotNull(operation.accounts.getOrNull(2))
    val obligation = derive(KaminoProgram, byteArrayOf(0), byteArrayOf(0), keyBytes(owner), keyBytes(market), ByteArray(32), ByteArray(32))
    require(operation.accounts.take(2) == listOf(owner, obligation) && operation.accounts.getOrNull(mintIndex) == mint &&
        operation.accounts.getOrNull(account) == ata && (review.intent.market == null || market == review.intent.market)) {
        "The Kamino position or token account does not match."
    }
    val data = operation.anchor(KaminoProgram, instructionName)
    val amount = data.u64()
    val requested = requireNotNull(review.intent.amount)
    val isPartialWithdrawal = (action == FamilyAction.Redeem || action == FamilyAction.Release) && requested != MaxTokenAmount
    val expected = if (isPartialWithdrawal) {
        val rate = review.intent.withdrawalRate
        require(rate != null && rate.signum() > 0 && rate.scale() in 0..48 && rate.precision() <= kaminoDecimalContext.precision) {
            "The Kamino withdrawal quote is unavailable. Prepare the withdrawal again."
        }
        // KLend's SDK multiplies at Decimal's default precision, then rounds shares up.
        requested.toBigDecimal().multiply(rate, kaminoDecimalContext).setScale(0, RoundingMode.CEILING).toBigIntegerExact().also {
            require(it.signum() > 0 && it < MaxTokenAmount) { "The partial withdrawal is outside the supported range." }
        }
    } else requested
    require(amount == expected) { "The Kamino action amount does not match." }
    data.requireEnd()
    actions.filterNot { it === operation }.forEach { verifyKaminoSetup(it, owner, market, obligation) }
}

private suspend fun verifyKaminoSetup(ix: WireInstruction, owner: String, market: String, obligation: String) {
    val accounts = ix.accounts
    val matches = when {
        ix.hasTag("refresh_reserve") -> accounts.getOrNull(1) == market
        ix.hasTag("refresh_obligation") -> accounts.take(2) == listOf(market, obligation)
        ix.hasTag("init_user_metadata") -> accounts.take(3) ==
            listOf(owner, owner, derive(KaminoProgram, "user_meta".encodeToByteArray(), keyBytes(owner)))
        ix.hasTag("init_obligation") -> accounts.take(6) == listOf(owner, owner, obligation, market, SystemProgram, SystemProgram)
        ix.hasTag("init_obligation_farms_for_reserve") ->
            accounts.take(3) == listOf(owner, owner, obligation) && accounts.getOrNull(7) == market
        ix.hasTag("refresh_obligation_farms_for_reserve") ->
            accounts.take(2) == listOf(owner, obligation) && accounts.getOrNull(6) == market
        else -> false
    }
    require(matches) { "Kamino setup references a different family position." }
}

private fun verifyTokenOperation(ix: WireInstruction, opcode: Int, accounts: List<String>) {
    require(ix.program == TokenProgram && ix.accounts == accounts && ix.data.contentEquals(byteArrayOf(opcode.toByte()))) {
        "Unexpected wrapped SOL instructions."
    }
}

private fun WireInstruction.hasTag(name: String) = data.size >= 8 && data.copyOfRange(0, 8).contentEquals(
    MessageDigest.getInstance("SHA-256").digest("global:$name".encodeToByteArray()).copyOfRange(0, 8),
)

private fun WireInstruction.anchor(program: String, name: String): WireReader {
    require(this.program == program && hasTag(name)) { "The Solana instruction does not match the requested action." }
    return WireReader(data).also { it.take(8) }
}

private fun keyBytes(key: String) = SolanaPublicKey.from(key).bytes
private suspend fun derive(program: String, vararg seeds: ByteArray): String =
    ProgramDerivedAddress.find(seeds.toList(), SolanaPublicKey.from(program)).getOrThrow().base58()

private suspend fun tokenAccount(owner: String, mint: String) =
    derive(AssociatedTokenProgram, keyBytes(owner), keyBytes(TokenProgram), keyBytes(mint))

private fun vaultIndex(name: String?) = when (name) {
    "spending" -> 0
    "savings" -> 1
    "credit" -> 2
    else -> error("Choose a valid family vault.")
}

private suspend fun vault(family: String, index: Int) =
    derive(SquadsProgram, squadsSeed, keyBytes(family), vaultSeed, byteArrayOf(index.toByte()))

private fun indexBytes(index: BigInteger): ByteArray {
    require(index.signum() > 0 && index <= MaxTokenAmount) { "Invalid Squads proposal index." }
    return ByteArray(8) { index.shiftRight(it * 8).toByte() }
}

private suspend fun transaction(family: String, index: BigInteger) =
    derive(SquadsProgram, squadsSeed, keyBytes(family), transactionSeed, indexBytes(index))

private suspend fun proposal(family: String, index: BigInteger) =
    derive(SquadsProgram, squadsSeed, keyBytes(family), transactionSeed, indexBytes(index), proposalSeed)
