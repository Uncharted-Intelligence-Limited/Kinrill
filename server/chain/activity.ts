import { createHash } from 'node:crypto'
import kamino from '@kamino-finance/klend-sdk'
import { getBase58Encoder } from '@solana/kit'
import { NATIVE_MINT, TOKEN_PROGRAM_ID } from '@solana/spl-token'
import { generated, getProposalPda, getTransactionPda, PROGRAM_ID as SQUADS_PROGRAM } from '@sqds/multisig'
import { PublicKey } from '@solana/web3.js'
import type { ParsedTransactionWithMeta } from '@solana/web3.js'
import { findPaymentReceipt } from '../approval.mjs'
import { getUsdcAccount, getVault } from './squads.ts'
import { connection } from './transactions.ts'
import { MEMO_PROGRAM, USDC_MINT, YIELD_SHARE_MEMO } from './types.ts'

export type ActivityItem = {
  signature: string
  timestamp: number | null
  amount?: bigint
  title: string
  failed: boolean
  member?: string
  feePayer?: string
  detailsAvailable: boolean
}

const base58 = getBase58Encoder()
const allowanceUse = Buffer.from(generated.spendingLimitUseInstructionDiscriminator).toString('hex')
const vaultExecute = Buffer.from(generated.vaultTransactionExecuteInstructionDiscriminator).toString('hex')
const requestMemo = /^Kinrill request ([a-f0-9]{64})$/
const lendingActions = new Map(Object.entries({
  deposit_reserve_liquidity_and_obligation_collateral_v2: { mintIndex: 5, savings: 'Supplied USDC to savings', credit: 'Placed SOL as collateral', creditMint: NATIVE_MINT.toBase58() },
  withdraw_obligation_collateral_and_redeem_reserve_collateral_v2: { mintIndex: 5, savings: 'Redeemed USDC savings', credit: 'Released SOL collateral', creditMint: NATIVE_MINT.toBase58() },
  borrow_obligation_liquidity_v2: { mintIndex: 5, savings: null, credit: 'Borrowed USDC', creditMint: USDC_MINT },
  repay_obligation_liquidity_v2: { mintIndex: 4, savings: null, credit: 'Repaid USDC', creditMint: USDC_MINT },
}).map(([name, titles]) => [createHash('sha256').update(`global:${name}`).digest('hex').slice(0, 16), titles]))

function vaultAccounts(multisig: PublicKey) {
  const spending = getVault(multisig, 'spending')
  const savings = getVault(multisig, 'savings')
  const credit = getVault(multisig, 'credit')
  return {
    spending, savings, credit,
    spendingUsdc: getUsdcAccount(spending), savingsUsdc: getUsdcAccount(savings), creditUsdc: getUsdcAccount(credit),
  }
}

export async function loadActivity(multisigPda: PublicKey, wallet?: PublicKey): Promise<{ activity: ActivityItem[]; detailsIncomplete: boolean }> {
  const vaults = vaultAccounts(multisigPda)
  const addresses = [multisigPda, ...Object.values(vaults)]
  const historyAddresses = wallet ? [wallet] : addresses
  const recent = historyAddresses.map((address) =>
    connection.getSignaturesForAddress(address, { limit: wallet ? 48 : 12 }, 'confirmed'))
  let familyHistoryUnavailable = false
  if (wallet) recent.push(connection.getSignaturesForAddress(vaults.spendingUsdc, { limit: 12 }, 'confirmed').catch(() => {
    familyHistoryUnavailable = true
    return []
  }))
  const groups = await Promise.all(recent)
  const entries = [...new Map(groups.flat().map((entry) => [entry.signature, entry])).values()]
    .sort((a, b) => b.slot - a.slot).slice(0, wallet ? 60 : 16)
  if (!entries.length) return { activity: [], detailsIncomplete: familyHistoryUnavailable }
  const transactions: (ParsedTransactionWithMeta | null)[] = []
  for (let offset = 0; offset < entries.length; offset += 4) {
    try {
      const signatures = entries.slice(offset, offset + 4).map(({ signature }) => signature)
      transactions.push(...await connection.getParsedTransactions(signatures, {
        commitment: 'confirmed', maxSupportedTransactionVersion: 1,
      }))
    } catch {
      // Keep confirmed signatures already returned by the RPC if its detail quota is exhausted.
      break
    }
  }
  const familyAddresses = new Set(addresses.map((address) => address.toBase58()))
  const personalWallet = wallet?.toBase58()
  const activity = entries.flatMap((entry, index) => {
    const transaction = transactions[index]
    const accounts = transaction?.transaction.message.accountKeys
    const feePayer = accounts?.[0]?.pubkey.toBase58()
    if (personalWallet && !accounts?.some(({ pubkey }) => familyAddresses.has(pubkey.toBase58()))) return []
    const details = describeActivity(transaction ?? null, multisigPda, vaults)
    if (personalWallet && feePayer !== personalWallet && details.member !== personalWallet) return []
    return [{ signature: entry.signature, timestamp: entry.blockTime ?? null, failed: !!entry.err,
      feePayer, detailsAvailable: !!transaction, ...details }]
  }).slice(0, 16)
  return { activity, detailsIncomplete: familyHistoryUnavailable || entries.some((_entry, index) => !transactions[index]) }
}

export function describeActivity(
  transaction: ParsedTransactionWithMeta | null,
  multisig: PublicKey,
  vaults = vaultAccounts(multisig),
): Pick<ActivityItem, 'title' | 'amount' | 'member'> {
  if (!transaction) return { title: 'Family account transaction' }
  const { meta, transaction: { message } } = transaction
  const delta = (account: PublicKey) => {
    const index = message.accountKeys.findIndex(({ pubkey }) => pubkey.equals(account))
    const match = ({ accountIndex, mint }: { accountIndex: number; mint: string }) => accountIndex === index && mint === USDC_MINT
    const before = meta?.preTokenBalances?.find(match)
    const after = meta?.postTokenBalances?.find(match)
    return BigInt(after?.uiTokenAmount.amount ?? '0') - BigInt(before?.uiTokenAmount.amount ?? '0')
  }
  const spending = delta(vaults.spendingUsdc)
  const savings = delta(vaults.savingsUsdc)
  const credit = delta(vaults.creditUsdc)
  const instructions = [...message.instructions, ...(meta?.innerInstructions?.flatMap(({ instructions }) => instructions) ?? [])]
  const actions: Pick<ActivityItem, 'title' | 'amount' | 'member'>[] = []
  for (const instruction of instructions) {
    if (!('data' in instruction)) continue
    const program = instruction.programId
    if (!program.equals(SQUADS_PROGRAM) && program.toBase58() !== kamino.PROGRAM_ID) continue
    const discriminator = Buffer.from(base58.encode(instruction.data).slice(0, 8)).toString('hex')
    const [first, member, , spendingVault, , , mint] = instruction.accounts
    if (program.equals(SQUADS_PROGRAM)) {
      if (discriminator === allowanceUse && first?.equals(multisig) && spendingVault?.equals(vaults.spending) &&
          mint?.toBase58() === USDC_MINT && member) {
        actions.push({ title: 'Allowance payment', amount: spending || undefined, member: member.toBase58() })
      }
      continue
    }
    const action = lendingActions.get(discriminator)
    if (!action) continue
    const liquidityMint = instruction.accounts[action.mintIndex]?.toBase58()
    if (liquidityMint === USDC_MINT && first?.equals(vaults.savings) && action.savings) {
      actions.push({ title: action.savings, amount: savings || undefined })
    } else if (liquidityMint === action.creditMint && first?.equals(vaults.credit)) {
      actions.push({ title: action.credit, amount: liquidityMint === USDC_MINT ? credit || undefined : undefined })
    }
  }
  if (actions.length === 1) return actions[0]
  if (actions.length > 1) return { title: 'Family account operations' }
  if (spending < 0n && meta?.err === null) {
    const member = requestedPaymentMember(transaction, multisig, vaults, -spending)
    if (member) return { title: 'Approved payment request', amount: spending, member }
  }
  const balances = [
    { name: 'spending', account: vaults.spendingUsdc.toBase58(), owner: vaults.spending.toBase58(), delta: spending },
    { name: 'savings', account: vaults.savingsUsdc.toBase58(), owner: vaults.savings.toBase58(), delta: savings },
    { name: 'credit', account: vaults.creditUsdc.toBase58(), owner: vaults.credit.toBase58(), delta: credit },
  ]
  const moves = instructions.flatMap((instruction) => {
    if (!('parsed' in instruction) || !instruction.programId.equals(TOKEN_PROGRAM_ID)) return []
    const { type, info } = instruction.parsed
    if (type !== 'transferChecked' || info?.mint !== USDC_MINT) return []
    const source = balances.find(({ account, owner }) => account === info.source && owner === info.authority)
    const target = balances.find(({ account }) => account === info.destination)
    if (!source || !target || target.delta <= 0n || target.delta !== -source.delta ||
        info.tokenAmount?.amount !== target.delta.toString()) return []
    return [{ source, target }]
  })
  if (moves.length === 1) {
    const { source, target } = moves[0]
    const earnings = source.name === 'savings' && target.name === 'spending' && instructions.some((instruction) =>
      'parsed' in instruction && instruction.programId.equals(MEMO_PROGRAM) && instruction.parsed === YIELD_SHARE_MEMO)
    return { title: earnings ? 'Shared savings earnings' : `Moved ${source.name} to ${target.name}`, amount: target.delta }
  }
  if (spending !== 0n) return { title: spending < 0n ? 'Spending vault payment' : 'Spending vault funded', amount: spending }
  if (savings > 0n) return { title: 'Savings vault funded', amount: savings }
  if (credit > 0n) return { title: 'Credit vault funded', amount: credit }
  return { title: 'Family account transaction' }
}

function requestedPaymentMember(
  transaction: ParsedTransactionWithMeta, family: PublicKey, vaults: ReturnType<typeof vaultAccounts>, amount: bigint,
) {
  const matches: string[] = []
  for (const { index, instructions } of transaction.meta?.innerInstructions ?? []) {
    const parent = transaction.transaction.message.instructions[index]
    if (!parent || !('data' in parent) || !parent.programId.equals(SQUADS_PROGRAM) ||
        Buffer.from(base58.encode(parent.data)).toString('hex') !== vaultExecute || !parent.accounts[0]?.equals(family)) continue
    const memos = instructions.flatMap((instruction) => {
      if (!instruction.programId.equals(MEMO_PROGRAM) || !('parsed' in instruction) || typeof instruction.parsed !== 'string') return []
      const id = requestMemo.exec(instruction.parsed)?.[1]
      return id ? [id] : []
    })
    if (memos.length !== 1) continue
    const receipt = findPaymentReceipt(memos[0], family.toBase58())
    if (!receipt || BigInt(receipt.amount) !== amount) continue
    const proposalIndex = BigInt(receipt.proposalIndex)
    const [proposal] = getProposalPda({ multisigPda: family, transactionIndex: proposalIndex })
    const [payment] = getTransactionPda({ multisigPda: family, index: proposalIndex })
    if (!parent.accounts[1]?.equals(proposal) || !parent.accounts[2]?.equals(payment)) continue
    const destination = getUsdcAccount(new PublicKey(receipt.recipient))
    const transfers = instructions.filter((instruction) => {
      if (!instruction.programId.equals(TOKEN_PROGRAM_ID) || !('parsed' in instruction)) return false
      const { type, info } = instruction.parsed
      return type === 'transferChecked' && info?.source === vaults.spendingUsdc.toBase58() &&
        info?.authority === vaults.spending.toBase58() && info?.mint === USDC_MINT &&
        info?.destination === destination.toBase58() && info?.tokenAmount?.amount === amount.toString()
    })
    if (transfers.length === 1) matches.push(receipt.requester)
  }
  return matches.length === 1 ? matches[0] : undefined
}
