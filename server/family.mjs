import { ComputeBudgetProgram, PublicKey, SystemProgram, TransactionInstruction } from '@solana/web3.js'
import { createAssociatedTokenAccountIdempotentInstruction, createCloseAccountInstruction, createSyncNativeInstruction, createTransferCheckedInstruction, getAssociatedTokenAddressSync, NATIVE_MINT } from '@solana/spl-token'
import { loadActivity } from './chain/activity.ts'
import { loadMonthlySpending } from './chain/budget.ts'
import {
  addAdministrator, approveProposal, buildLimitChange, changeApprovalThreshold, createFamily, declineProposal, fundVault, fundVaultWithSol, getUsdcAccount, getVault, loadSquad, payWithAllowance,
  proposeVaultAction, readFamily, readLimits, readWalletFunds, removeAdministrator, requireAdministrator, requireUnsubmittedPaymentReservation,
  revokeLimits, usdcTransfer, executeVaultAction, paymentRequestMemo,
} from './chain/squads.ts'
import { connection, prepareTransaction, TransactionSimulationError } from './chain/transactions.ts'
import { MEMO_PROGRAM, USDC_DECIMALS, USDC_MINT, YIELD_SHARE_MEMO } from './chain/types.ts'

const MAX_U64 = (1n << 64n) - 1n
const vaultNames = ['spending', 'savings', 'credit']
const periods = {
  OneTime: null, Day: 86_400, Week: 604_800, Month: 2_592_000,
}

function units(value) {
  if (typeof value !== 'string' || !/^\d{1,20}$/.test(value)) throw new Error('Invalid amount.')
  const amount = BigInt(value)
  if (amount <= 0n || amount > MAX_U64) throw new Error('Invalid amount.')
  return amount
}

function key(value) {
  if (typeof value !== 'string' || !/^[1-9A-HJ-NP-Za-km-z]{32,44}$/.test(value)) throw new Error('Invalid Solana address.')
  return new PublicKey(value)
}

function approvalCount(value) {
  if (typeof value !== 'string' || !/^[1-9]\d{0,4}$/.test(value) || Number(value) > 65_535) {
    throw new Error('Enter a valid approval count.')
  }
  return Number(value)
}

async function requireWalletRecipients(recipients) {
  const accounts = await connection.getMultipleAccountsInfo(recipients, 'confirmed')
  if (accounts.some((account) => account && !account.owner.equals(SystemProgram.programId))) {
    throw new Error('Enter recipient wallet addresses, including for wallets with a USDC token account.')
  }
}

export function getFamily(address) {
  return readFamily(key(address))
}

export function getWalletFunds(address) {
  return readWalletFunds(key(address))
}

export async function getActivity(address, wallet, cursor) {
  return loadActivity(key(address), wallet ? key(wallet) : undefined, cursor)
}

export async function getMonthlySpending(address) {
  const multisig = key(address)
  await loadSquad(multisig)
  return loadMonthlySpending(multisig)
}

export async function getEarnings(address) {
  const { getSavingsEarnings } = await import('./kamino.mjs')
  return getSavingsEarnings(key(address))
}

async function validateYieldShare(multisig, amount) {
  const earnings = await getEarnings(multisig.toBase58())
  if (!earnings.complete) throw new Error('Savings history is incomplete. Refresh before sharing earnings.')
  if (amount > earnings.available) throw new Error('This exceeds the redeemed earnings available to share.')
}

export async function getReceipt(signature, lastValidBlockHeight = null) {
  if (typeof signature !== 'string' || !/^[1-9A-HJ-NP-Za-km-z]{80,90}$/.test(signature)) {
    throw new Error('Invalid transaction signature.')
  }
  if (lastValidBlockHeight !== null &&
      (!/^\d+$/.test(lastValidBlockHeight) || !Number.isSafeInteger(Number(lastValidBlockHeight)))) {
    throw new Error('Invalid transaction validity height.')
  }
  const lookup = async () => (await connection.getSignatureStatuses([signature], { searchTransactionHistory: true })).value[0]
  let status = await lookup()
  if (!status && lastValidBlockHeight !== null &&
      await connection.getBlockHeight('finalized') > Number(lastValidBlockHeight)) {
    status = await lookup()
    if (!status) return { status: 'expired' }
  }
  if (status?.confirmationStatus === 'confirmed' || status?.confirmationStatus === 'finalized') {
    return { status: status.err ? 'failed' : status.confirmationStatus }
  }
  return { status: 'pending' }
}

export function prepareFamilyAction(action) {
  return prepareAction(action)
}

async function prepareAction(action, trackedRequestId) {
  const payer = key(action.wallet)
  if (action.kind === 'create') {
    const { multisigPda, plan } = await createFamily(payer)
    return { ...await prepareTransaction(plan), family: multisigPda.toBase58(), action: action.kind }
  }

  const multisig = key(action.family)
  if (action.kind === 'pay') return prepareAllowancePayment(action, payer, multisig)
  if (action.kind === 'directPay' && action.approval) {
    const { reservePayment, verifyApproval } = await import('./approval.mjs')
    const request = await verifyApproval(action.approval)
    if (request.family !== action.family || request.recipient !== action.recipient || request.amount !== action.amount) {
      throw new Error('The payment differs from the signed approval request.')
    }
    requireAdministrator(await loadSquad(multisig), payer)
    const build = (track) => prepareAction({ ...action, approval: undefined }, track ? request.id : undefined)
    return reservePayment(request, {
      wallet: action.wallet,
      build: () => build(action.trackApproval === true),
      finalizedLifetime: () => connection.getEpochInfo('finalized'),
      renew: async (previous, slot) => {
        const tracked = previous.trackedRequestId === request.id
        await requireUnsubmittedPaymentReservation(multisig, units(previous.proposalIndex), tracked ? request.id : undefined, slot)
        return build(tracked || action.trackApproval === true)
      },
    })
  }
  let plan
  let proposalIndex
  let reviewHash
  let withdrawalRate
  switch (action.kind) {
    case 'fund': {
      if (!vaultNames.includes(action.vault)) throw new Error('Unknown vault.')
      plan = await fundVault(payer, multisig, action.vault, units(action.amount))
      break
    }
    case 'fundSol': {
      const vault = action.vault ?? 'credit'
      if (!['savings', 'credit'].includes(vault)) throw new Error('Choose the savings or credit vault for SOL funding.')
      plan = await fundVaultWithSol(payer, multisig, vault, units(action.amount))
      break
    }
    case 'limit': {
      if (!Object.hasOwn(periods, action.period) || !Array.isArray(action.recipients) || action.recipients.length > 8) {
        throw new Error('Choose a period and up to eight approved recipients.')
      }
      const member = key(action.member)
      const memberAddress = member.toBase58()
      const replaces = action.limit === undefined ? undefined : key(action.limit).toBase58()
      const limits = await readLimits(multisig)
      const memberLimits = limits.filter((limit) => limit.member === memberAddress)
      if (!replaces && new Set(memberLimits.map(({ address }) => address)).size > 1) {
        throw new Error('Open the specific allowance you want to edit.')
      }
      const current = memberLimits.find((limit) => !replaces || limit.address === replaces)
      if (replaces && !current) throw new Error('This allowance changed. Refresh the family and reopen it.')
      if (current && limits.some((limit) => limit.address === current.address && limit.member !== memberAddress)) {
        throw new Error('This allowance is shared by several wallets. Manage it where it was created.')
      }
      plan = await buildLimitChange({
        payer, multisigPda: multisig, member, destinations: action.recipients.map(key),
        amount: units(action.amount), period: action.period, replace: current ? key(current.address) : undefined,
      })
      break
    }
    case 'revoke': {
      const limits = await readLimits(multisig)
      if (action.limits === undefined) {
        const limit = key(action.limit)
        if (!limits.some(({ address }) => address === limit.toBase58())) throw new Error('This allowance is inactive.')
        plan = await revokeLimits(payer, multisig, [limit])
        break
      }
      if (action.limit !== undefined || !Array.isArray(action.limits) || action.limits.length < 2) {
        throw new Error('Review the allowances for one wallet before revoking them together.')
      }
      const member = key(action.member).toBase58()
      const selected = action.limits.map(key)
      const addresses = new Set(selected.map((limit) => limit.toBase58()))
      const current = new Set(limits.filter((limit) => limit.member === member).map(({ address }) => address))
      if (selected.length !== addresses.size || addresses.size !== current.size || ![...addresses].every((address) => current.has(address))) {
        throw new Error('The wallet’s allowances changed. Refresh the family and review them again.')
      }
      if (limits.some((limit) => addresses.has(limit.address) && limit.member !== member)) {
        throw new Error('Review shared allowances individually to see which wallets lose access.')
      }
      plan = await revokeLimits(payer, multisig, selected)
      break
    }
    case 'addAdmin': {
      plan = await addAdministrator(payer, multisig, key(action.member))
      break
    }
    case 'removeAdmin': {
      plan = await removeAdministrator(payer, multisig, key(action.member), approvalCount(action.currentThreshold), approvalCount(action.newThreshold))
      break
    }
    case 'approvalThreshold': {
      plan = await changeApprovalThreshold(payer, multisig, approvalCount(action.currentThreshold), approvalCount(action.newThreshold))
      break
    }
    case 'approve': {
      plan = await approveProposal(payer, multisig, units(action.index), action.reviewHash)
      reviewHash = action.reviewHash
      break
    }
    case 'reject':
    case 'cancel': {
      plan = await declineProposal(payer, multisig, units(action.index), action.kind)
      break
    }
    case 'move': {
      const source = action.vault
      const target = action.toVault === undefined ? 'spending' : action.toVault
      if (!vaultNames.includes(source) || !vaultNames.includes(target) || target === source) {
        throw new Error('Choose two different family vaults.')
      }
      const amount = units(action.amount)
      const owner = getVault(multisig, source)
      const destination = getVault(multisig, target)
      const legacy = action.toVault === undefined
      if (!legacy) {
        const funds = await readWalletFunds(owner)
        if (funds.usdcFrozen) throw new Error('The source vault’s USDC account is frozen.')
        if (funds.usdc < amount) throw new Error('The transfer exceeds the source vault’s USDC balance.')
      }
      // Older Android builds expect token account creation inside the proposal.
      const [setup, transfer] = usdcTransfer(legacy ? owner : payer, owner, destination, amount)
      const result = await proposeVaultAction(payer, multisig, source, legacy ? [setup, transfer] : [transfer], 'Kinrill USDC transfer')
      plan = result.plan
      if (!legacy) plan.instructions.unshift(setup)
      proposalIndex = String(result.transactionIndex)
      break
    }
    case 'shareYield':
    case 'directPay': {
      const shareYield = action.kind === 'shareYield'
      const amount = units(action.amount)
      if (shareYield) await validateYieldShare(multisig, amount)
      const source = shareYield ? 'savings' : 'spending'
      const destination = action.kind === 'directPay' ? key(action.recipient) : getVault(multisig, 'spending')
      const owner = getVault(multisig, source)
      const instructions = usdcTransfer(owner, owner, destination, amount)
      if (trackedRequestId) instructions.push(new TransactionInstruction(paymentRequestMemo(owner, trackedRequestId)))
      if (shareYield) instructions.push(new TransactionInstruction({
        programId: MEMO_PROGRAM, keys: [{ pubkey: owner, isSigner: true, isWritable: false }], data: Buffer.from(YIELD_SHARE_MEMO),
      }))
      const result = await proposeVaultAction(payer, multisig, source, instructions,
        shareYield ? YIELD_SHARE_MEMO : 'Kinrill USDC transfer', shareYield)
      plan = result.plan
      proposalIndex = String(result.transactionIndex)
      break
    }
    case 'settle': {
      const payments = action.payments
      // Five recipients with account setup exceed the 1232-byte transaction limit.
      if (!Array.isArray(payments) || !payments.length || payments.length > 4) throw new Error('Enter between one and four settlement recipients.')
      const vaults = vaultNames.map((name) => getVault(multisig, name))
      const recipients = payments.map((payment) => key(payment?.recipient))
      if (new Set(recipients.map((recipient) => recipient.toBase58())).size !== recipients.length ||
          recipients.some((recipient) => recipient.equals(PublicKey.default) || recipient.equals(multisig) || vaults.some((vault) => recipient.equals(vault)))) {
        throw new Error('Choose distinct recipient wallets outside the family vaults.')
      }
      await requireWalletRecipients(recipients)
      const amounts = payments.map(({ amount }) => units(amount))
      const total = amounts.reduce((sum, amount) => sum + amount, 0n)
      if (total > (await readFamily(multisig)).spending) throw new Error('The settlement exceeds the Spending balance.')
      const owner = getVault(multisig, 'spending')
      const source = getUsdcAccount(owner)
      const mint = key(USDC_MINT)
      const destinations = recipients.map(getUsdcAccount)
      const transfers = destinations.map((destination, index) =>
        createTransferCheckedInstruction(source, mint, destination, owner, amounts[index], USDC_DECIMALS))
      const result = await proposeVaultAction(payer, multisig, 'spending', transfers, 'Kinrill group settlement')
      plan = result.plan
      plan.instructions.unshift(...recipients.map((recipient, index) =>
        createAssociatedTokenAccountIdempotentInstruction(payer, destinations[index], recipient, mint)))
      proposalIndex = String(result.transactionIndex)
      break
    }
    case 'withdrawSol': {
      if (!vaultNames.includes(action.vault)) throw new Error('Choose a valid family vault.')
      const owner = getVault(multisig, action.vault)
      const recipient = key(action.recipient)
      if (owner.equals(recipient) || multisig.equals(recipient) || recipient.equals(PublicKey.default)) throw new Error('Choose a different recipient wallet.')
      await requireWalletRecipients([recipient])
      const amount = units(action.amount)
      if (amount > BigInt(await connection.getBalance(owner, 'confirmed'))) throw new Error('The withdrawal exceeds the SOL balance.')
      const result = await proposeVaultAction(payer, multisig, action.vault,
        [SystemProgram.transfer({ fromPubkey: owner, toPubkey: recipient, lamports: amount })], 'Kinrill SOL withdrawal')
      plan = result.plan
      proposalIndex = String(result.transactionIndex)
      break
    }
    case 'execute': {
      plan = await executeVaultAction(payer, multisig, units(action.index), (amount) => validateYieldShare(multisig, amount), action.reviewHash)
      reviewHash = action.reviewHash
      plan.instructions.unshift(ComputeBudgetProgram.setComputeUnitLimit({ units: 1_100_000 }))
      break
    }
    case 'kamino': {
      const { buildKaminoAction } = await import('./kamino.mjs')
      const amount = units(action.amount)
      const savings = ['supply', 'redeem'].includes(action.operation)
      const nativeSol = ['collateralize', 'release'].includes(action.operation)
      const vaultName = savings ? 'savings' : 'credit'
      const owner = getVault(multisig, vaultName)
      const mint = nativeSol ? NATIVE_MINT : key(USDC_MINT)
      const ata = getAssociatedTokenAddressSync(mint, owner, true)
      const instructions = [createAssociatedTokenAccountIdempotentInstruction(owner, ata, owner, mint)]
      if (action.operation === 'collateralize') {
        instructions.push(SystemProgram.transfer({ fromPubkey: owner, toPubkey: ata, lamports: amount }))
        instructions.push(createSyncNativeInstruction(ata))
      }
      const built = await buildKaminoAction(multisig.toBase58(), action.operation, amount.toString())
      if (!owner.equals(key(built.owner))) throw new Error('Kamino vault owner mismatch.')
      withdrawalRate = built.withdrawalRate
      instructions.push(...built.instructions.map(({ program, data, keys }) => new TransactionInstruction({
        programId: key(program), data: Buffer.from(data, 'base64'),
        keys: keys.map(({ address, role }) => ({ pubkey: key(address), isWritable: !!(role & 1), isSigner: !!(role & 2) })),
      })))
      if (action.operation === 'release') instructions.push(createCloseAccountInstruction(ata, owner, owner))
      const result = await proposeVaultAction(payer, multisig, vaultName, instructions, `Kinrill Kamino ${action.operation}`)
      plan = result.plan
      proposalIndex = String(result.transactionIndex)
      break
    }
    default: throw new Error('Unknown Kinrill action.')
  }
  if (plan.deferredIndex) proposalIndex = String(plan.deferredIndex)
  return { ...await prepareTransaction(plan), family: multisig.toBase58(), action: action.kind, proposalIndex, withdrawalRate, trackedRequestId, reviewHash }
}

async function prepareAllowancePayment(action, payer, multisig) {
  const amount = units(action.amount)
  const recipient = key(action.recipient)
  const destination = recipient.toBase58()
  const snapshot = await readFamily(multisig)
  const allowances = snapshot.limits.filter(({ member }) => member === payer.toBase58())
  if (!allowances.length) throw new Error('No active allowance for this wallet.')
  const matching = allowances.filter(({ destinations }) => destinations.includes(destination))
  const approved = matching.find((entry) => availableAllowance(entry, snapshot.chainTime) >= amount) ?? matching[0]
  const limit = approved ?? allowances.find(({ destinations }) => destinations.length > 0)
  if (!limit) throw new Error('This wallet is outside the approved recipients.')

  let prepared
  try {
    prepared = await prepareTransaction(payWithAllowance(payer, multisig, key(limit.address), recipient, amount))
  } catch (error) {
    if (error instanceof TransactionSimulationError) {
      throw new Error(`Devnet rejected this payment in simulation. ${error.message}`, { cause: error })
    }
    throw error
  }
  // Only a matching explicit allowance may be returned, even if the index changed during simulation.
  if (!approved) throw new Error('The approved recipients changed. Refresh the family and try again.')
  const available = availableAllowance(limit, snapshot.chainTime)
  const remainingAfter = snapshot.chainTime !== null && available >= amount ? String(available - amount) : undefined
  return { ...prepared, family: multisig.toBase58(), action: action.kind, remainingAfter }
}

function availableAllowance(limit, chainTime) {
  const seconds = periods[limit.period]
  return chainTime !== null && seconds !== null && chainTime - limit.lastReset > seconds ? limit.amount : limit.remaining
}
