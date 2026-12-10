import { createHash } from 'node:crypto'
import kamino from '@kamino-finance/klend-sdk'
import { getBase58Encoder } from '@solana/kit'
import { NATIVE_MINT, TOKEN_PROGRAM_ID } from '@solana/spl-token'
import { generated, PROGRAM_ID as SQUADS_PROGRAM } from '@sqds/multisig'
import type { ParsedTransactionWithMeta, PublicKey } from '@solana/web3.js'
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

export async function loadActivity(multisigPda: PublicKey, wallet?: PublicKey): Promise<ActivityItem[]> {
  const vaults = vaultAccounts(multisigPda)
  const addresses = [multisigPda, ...Object.values(vaults)]
  const historyAddresses = wallet ? [wallet] : addresses
  const groups = await Promise.all(historyAddresses.map((address) =>
    connection.getSignaturesForAddress(address, { limit: wallet ? 48 : 12 }, 'confirmed'),
  ))
  const entries = [...new Map(groups.flat().map((entry) => [entry.signature, entry])).values()]
    .sort((a, b) => b.slot - a.slot).slice(0, wallet ? 48 : 16)
  if (!entries.length) return []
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
  return entries.flatMap((entry, index) => {
    const transaction = transactions[index]
    const accounts = transaction?.transaction.message.accountKeys
    const feePayer = accounts?.[0]?.pubkey.toBase58()
    if (personalWallet && !accounts?.some(({ pubkey }) => familyAddresses.has(pubkey.toBase58()))) return []
    const details = describeActivity(transaction ?? null, multisigPda, vaults)
    if (personalWallet && feePayer !== personalWallet && details.member !== personalWallet) return []
    return [{ signature: entry.signature, timestamp: entry.blockTime ?? null, failed: !!entry.err,
      feePayer, detailsAvailable: !!transaction, ...details }]
  }).slice(0, 16)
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
  const movedToSpending = (source: PublicKey) => instructions.some((instruction) => {
    if (!('parsed' in instruction) || !instruction.programId.equals(TOKEN_PROGRAM_ID)) return false
    const { type, info } = instruction.parsed
    return type === 'transferChecked' && info?.mint === USDC_MINT && info?.source === source.toBase58() &&
      info?.destination === vaults.spendingUsdc.toBase58() && info?.tokenAmount?.amount === spending.toString()
  })
  if (spending > 0n && savings === -spending && movedToSpending(vaults.savingsUsdc)) {
    const earnings = instructions.some((instruction) => 'parsed' in instruction &&
      instruction.programId.equals(MEMO_PROGRAM) && instruction.parsed === YIELD_SHARE_MEMO)
    return { title: earnings ? 'Shared savings earnings' : 'Moved savings to spending', amount: spending }
  }
  if (spending > 0n && credit === -spending && movedToSpending(vaults.creditUsdc)) {
    return { title: 'Moved credit to spending', amount: spending }
  }
  if (spending !== 0n) return { title: spending < 0n ? 'Spending vault payment' : 'Spending vault funded', amount: spending }
  if (savings > 0n) return { title: 'Savings vault funded', amount: savings }
  if (credit > 0n) return { title: 'Credit vault funded', amount: credit }
  return { title: 'Family account transaction' }
}
