import { createHash } from 'node:crypto'
import kamino from '@kamino-finance/klend-sdk'
import { getBase58Encoder } from '@solana/kit'
import { getAssociatedTokenAddressSync, NATIVE_MINT, TOKEN_PROGRAM_ID } from '@solana/spl-token'
import { generated, getProposalPda, getSpendingLimitPda, getTransactionPda, PROGRAM_ID as SQUADS_PROGRAM } from '@sqds/multisig'
import { PublicKey, SolanaJSONRPCError, SystemProgram } from '@solana/web3.js'
import type { ConfirmedSignatureInfo, ParsedInstruction, ParsedTransactionWithMeta, PartiallyDecodedInstruction } from '@solana/web3.js'
import { findPaymentReceipt } from '../approval.mjs'
import { readDirectUsdcContributions } from './settlement.ts'
import { getUsdcAccount, getVault, vaultIndexes } from './squads.ts'
import { connection, matchParsedTransactions } from './transactions.ts'
import { MEMO_PROGRAM, USDC_DECIMALS, USDC_MINT, YIELD_SHARE_MEMO } from './types.ts'

export type ActivityItem = {
  signature: string
  slot: number
  timestamp: number | null
  amount?: bigint
  asset?: 'SOL'
  title: string
  failed: boolean
  member?: string
  contributor?: string
  recipient?: string
  feePayer?: string
  allowance?: string
  allowances?: string[]
  detailsAvailable: boolean
}

const base58 = getBase58Encoder()
const allowanceUse = Buffer.from(generated.spendingLimitUseInstructionDiscriminator).toString('hex')
const vaultExecute = Buffer.from(generated.vaultTransactionExecuteInstructionDiscriminator).toString('hex')
const configExecute = Buffer.from(generated.configTransactionExecuteInstructionDiscriminator)
const configAccount = Buffer.from(generated.configTransactionDiscriminator)
const requestMemo = /^Kinrill request ([a-f0-9]{64})$/
type ActivityDetails = Pick<ActivityItem, 'title' | 'amount' | 'asset' | 'member' | 'contributor' | 'recipient' | 'allowance' | 'allowances'>
const nativeMint = NATIVE_MINT.toBase58()
const lendingActions = new Map(Object.entries({
  deposit_reserve_liquidity_and_obligation_collateral_v2: { mintIndex: 5, savings: 'Supplied USDC to savings', credit: 'Placed SOL as collateral', creditMint: nativeMint, direction: 'deposit' },
  withdraw_obligation_collateral_and_redeem_reserve_collateral_v2: { mintIndex: 5, savings: 'Redeemed USDC savings', credit: 'Released SOL collateral', creditMint: nativeMint, direction: 'release' },
  borrow_obligation_liquidity_v2: { mintIndex: 5, savings: null, credit: 'Borrowed USDC', creditMint: USDC_MINT, direction: null },
  repay_obligation_liquidity_v2: { mintIndex: 4, savings: null, credit: 'Repaid USDC', creditMint: USDC_MINT, direction: null },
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

type ActivityPosition = string | null
const endOfHistory = 'end'
const activityPageSize = 16

function readActivityCursor(cursor: string | null, scope: string, count: number): ActivityPosition[] {
  if (cursor === null) return Array<ActivityPosition>(count).fill(null)
  try {
    if (!/^[A-Za-z0-9_-]{1,1200}$/.test(cursor)) throw new Error()
    const { scope: savedScope, positions } = JSON.parse(Buffer.from(cursor, 'base64').toString('utf8'))
    if (savedScope === scope && Array.isArray(positions) && positions.length === count && positions.every((entry) =>
      entry === null || entry === endOfHistory || typeof entry === 'string' && /^[1-9A-HJ-NP-Za-km-z]{80,90}$/.test(entry))) return positions
  } catch {
    // Reject invalid or mismatched history cursors before calling the RPC.
  }
  throw new Error('This activity page is no longer valid. Refresh the family history.')
}

export async function loadActivity(multisigPda: PublicKey, wallet?: PublicKey, cursor: string | null = null): Promise<{
  activity: ActivityItem[]; detailsIncomplete: boolean; nextCursor: string | null;
}> {
  const vaults = vaultAccounts(multisigPda)
  const addresses = [multisigPda, ...Object.values(vaults)]
  const historyAddresses = wallet && !wallet.equals(vaults.spendingUsdc) ? [wallet, vaults.spendingUsdc] : wallet ? [wallet] : addresses
  const personalWallet = wallet?.toBase58()
  const scope = `${multisigPda.toBase58()}:${personalWallet ?? ''}`
  const positions = readActivityCursor(cursor, scope, historyAddresses.length)
  const limit = wallet ? 60 : activityPageSize
  const groups = await Promise.all(historyAddresses.map(async (address, index) => {
    const before = positions[index]
    if (before === endOfHistory) return { entries: [], next: 0, before, unavailable: false }
    try {
      const entries = await connection.getSignaturesForAddress(address, { limit, before: before ?? undefined }, 'confirmed')
      return { entries, next: 0, before, unavailable: false }
    } catch (error) {
      if (!wallet || index === 0) throw error
      return { entries: [], next: 0, before, unavailable: true }
    }
  }))
  const checkpoint = () => groups.map(({ entries, next, before, unavailable }) => {
    if (unavailable) return before
    if (next === entries.length && entries.length < limit) return endOfHistory
    return next ? entries[next - 1].signature : before
  })
  const entries: ConfirmedSignatureInfo[] = []
  const checkpoints = [checkpoint()]
  const selected = new Set<string>()
  while (entries.length < limit) {
    const heads = groups.map(({ entries, next }) => entries[next])
    const newest = heads.filter(Boolean).sort((a, b) => b.slot - a.slot)[0]
    if (!newest) break
    for (const [index, head] of heads.entries()) {
      if (head?.signature === newest.signature) groups[index].next++
    }
    if (selected.has(newest.signature)) continue
    selected.add(newest.signature)
    entries.push(newest)
    checkpoints.push(checkpoint())
  }
  const transactions: (ParsedTransactionWithMeta | null)[] = []
  const config = { commitment: 'confirmed', maxSupportedTransactionVersion: 1 } as const
  let batchSize = 4
  for (let offset = 0; offset < entries.length;) {
    const batch = entries.slice(offset, offset + batchSize)
    const signatures = batch.map(({ signature }) => signature)
    try {
      const parsed = batchSize === 1 ? [await connection.getParsedTransaction(signatures[0], config)]
        : await connection.getParsedTransactions(signatures, config)
      transactions.push(...matchParsedTransactions(batch, parsed))
      offset += batch.length
    } catch (error) {
      const httpRateLimit = error instanceof Error && /^429(?:\s|:)/.test(error.message)
      const rpcRateLimit = error instanceof SolanaJSONRPCError && (error.code === 429 || /\btoo many requests\b/i.test(error.message))
      if (batchSize > 1 && (httpRateLimit || rpcRateLimit)) {
        // A rejected batch discards every response. Read this page in order, one at a time.
        batchSize = 1
        continue
      }
      // Keep confirmed signatures already returned by the RPC if its detail quota is exhausted.
      break
    }
  }
  const familyAddresses = new Set(addresses.map((address) => address.toBase58()))
  const configurations = await loadActivityConfigurations(transactions, multisigPda)
  const activity: ActivityItem[] = []
  let consumed = 0
  for (const [index, entry] of entries.entries()) {
    if (personalWallet && index >= transactions.length) break
    consumed++
    const transaction = transactions[index]
    const accounts = transaction?.transaction.message.accountKeys
    const feePayer = accounts?.[0]?.pubkey.toBase58()
    if (personalWallet && !accounts?.some(({ pubkey }) => familyAddresses.has(pubkey.toBase58()))) continue
    const details = describeActivity(transaction ?? null, multisigPda, vaults, configurations)
    if (personalWallet && feePayer !== personalWallet && details.member !== personalWallet && details.contributor !== personalWallet) continue
    activity.push({ signature: entry.signature, slot: entry.slot, timestamp: entry.blockTime ?? null, failed: !!(entry.err ?? transaction?.meta?.err),
      feePayer, detailsAvailable: !!transaction, ...details })
    if (activity.length === activityPageSize) break
  }
  const next = consumed === entries.length ? checkpoint() : checkpoints[consumed]
  const nextCursor = next.some((position) => position !== endOfHistory) ? Buffer.from(JSON.stringify({ scope, positions: next })).toString('base64')
    .replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '') : null
  return { activity, nextCursor, detailsIncomplete: groups.some(({ unavailable }) => unavailable) || entries.some((_entry, index) => !transactions[index]) }
}

export function describeActivity(
  transaction: ParsedTransactionWithMeta | null,
  multisig: PublicKey,
  vaults = vaultAccounts(multisig),
  configurations: ReadonlyMap<string, generated.ConfigTransaction> = new Map(),
): ActivityDetails {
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
  const actions: ActivityDetails[] = []
  for (const [index, instruction] of instructions.entries()) {
    if (!('data' in instruction)) continue
    const program = instruction.programId
    if (!program.equals(SQUADS_PROGRAM) && program.toBase58() !== kamino.PROGRAM_ID) continue
    const data = Buffer.from(base58.encode(instruction.data))
    const discriminator = data.subarray(0, 8).toString('hex')
    const [first, member, allowance, spendingVault, recipient, , mint, source, destination, tokenProgram] = instruction.accounts
    if (program.equals(SQUADS_PROGRAM)) {
      if (discriminator === allowanceUse && first?.equals(multisig) && spendingVault?.equals(vaults.spending) &&
          mint?.toBase58() === USDC_MINT && member) {
        const inner = meta?.innerInstructions?.find((group) => group.index === index)?.instructions ?? []
        const verifiedPayment = allowance && recipient && destination && meta?.err === null && index < message.instructions.length && spending < 0n &&
          data.length >= 17 && data.readBigUInt64LE(8) === -spending && data[16] === USDC_DECIMALS && source?.equals(vaults.spendingUsdc) &&
          destination.equals(getUsdcAccount(recipient)) && tokenProgram?.equals(TOKEN_PROGRAM_ID) &&
          inner.filter((ix) => exactPaymentDestination(ix, vaults, -spending) === destination.toBase58()).length === 1
        actions.push({ title: 'Allowance payment', amount: spending || undefined, member: member.toBase58(),
          ...(verifiedPayment ? { allowance: allowance.toBase58(), recipient: recipient.toBase58() } : {}) })
      }
      continue
    }
    const action = lendingActions.get(discriminator)
    if (!action) continue
    const liquidityMint = instruction.accounts[action.mintIndex]?.toBase58()
    if (liquidityMint === USDC_MINT && first?.equals(vaults.savings) && action.savings) {
      actions.push({ title: action.savings, amount: savings || undefined })
    } else if (liquidityMint === action.creditMint && first?.equals(vaults.credit)) {
      if (action.direction) {
        const amount = confirmedCollateralAmount(transaction, multisig, vaults.credit, instruction, action.direction === 'deposit')
        actions.push({ title: action.credit, ...(amount === undefined ? {} : { amount, asset: 'SOL' }) })
      } else actions.push({ title: action.credit, amount: credit || undefined })
    }
  }
  if (actions.length === 1) return actions[0]
  if (actions.length > 1) return { title: 'Family account operations' }
  if (spending < 0n && meta?.err === null) {
    const groups = executedVaultGroups(transaction, multisig)
    const request = requestedPaymentReceipt(groups, multisig, vaults, -spending)
    if (request) return { title: 'Approved payment request', amount: spending, ...request }
    const recipient = directPaymentRecipient(groups, transaction, vaults, -spending)
    if (recipient) return { title: 'Spending vault payment', amount: spending, recipient }
  }
  const balances = [
    { name: 'spending', account: vaults.spendingUsdc.toBase58(), owner: vaults.spending.toBase58(),
      delta: spending, title: 'Spending vault funded' },
    { name: 'savings', account: vaults.savingsUsdc.toBase58(), owner: vaults.savings.toBase58(),
      delta: savings, title: 'Savings vault funded' },
    { name: 'credit', account: vaults.creditUsdc.toBase58(), owner: vaults.credit.toBase58(),
      delta: credit, title: 'Credit vault funded' },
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
  if (spending < 0n) return { title: 'Spending vault payment', amount: spending }
  const fundedVault = balances.find(({ delta }) => delta > 0n)
  if (fundedVault) {
    const excludedWallets = new Set([multisig.toBase58(), ...balances.map(({ owner }) => owner)])
    const contributions = readDirectUsdcContributions(transaction, fundedVault.account, excludedWallets)
    const contributor = contributions[0]?.wallet
    const exactContribution = contributor && contributions.every(({ wallet }) => wallet === contributor) &&
      contributions.reduce((total, { amount }) => total + amount, 0n) === fundedVault.delta
    return { title: fundedVault.title, amount: fundedVault.delta, ...(exactContribution ? { contributor } : {}) }
  }
  return describeSolTransfer(transaction, multisig, vaults) ?? describeConfiguration(transaction, multisig, configurations) ?? { title: 'Family account transaction' }
}

type ActivityInstruction = ParsedInstruction | PartiallyDecodedInstruction

function instructionDepth(instruction: ActivityInstruction) {
  return 'stackHeight' in instruction && typeof instruction.stackHeight === 'number' ? instruction.stackHeight : undefined
}

function amountInBaseUnits(amount: unknown) {
  if (typeof amount === 'number' && !Number.isSafeInteger(amount)) return undefined
  if ((typeof amount !== 'number' && typeof amount !== 'string') || !/^[1-9]\d{0,19}$/.test(String(amount))) return undefined
  const units = BigInt(amount)
  return units <= (1n << 64n) - 1n ? units : undefined
}

function confirmedCollateralAmount(transaction: ParsedTransactionWithMeta, family: PublicKey, credit: PublicKey,
  operation: PartiallyDecodedInstruction, deposit: boolean) {
  if (transaction.meta?.err !== null || instructionDepth(operation) !== 2) return undefined
  const accounts = operation.accounts
  const wrappedSol = getAssociatedTokenAddressSync(NATIVE_MINT, credit, true)
  const supply = accounts[deposit ? 6 : 8]
  const authority = deposit ? credit : accounts[3]
  if (!accounts[9]?.equals(wrappedSol) || !supply || !authority || !accounts[12]?.equals(TOKEN_PROGRAM_ID)) return undefined
  const source = (deposit ? wrappedSol : supply).toBase58()
  const destination = (deposit ? supply : wrappedSol).toBase58()
  const group = executedVaultGroups(transaction, family).find(({ instructions }) => instructions.includes(operation))
  if (!group) return undefined
  const transfers: bigint[] = []
  const next = group.instructions.indexOf(operation) + 1
  for (const instruction of group.instructions.slice(next)) {
    const depth = instructionDepth(instruction)
    if (depth === undefined || depth <= 2) break
    if (depth !== 3 || !instruction.programId.equals(TOKEN_PROGRAM_ID) || !('parsed' in instruction)) continue
    const { type, info } = instruction.parsed
    if (info?.source !== source || info?.destination !== destination || info?.authority !== authority.toBase58()) continue
    const raw = type === 'transferChecked' && info.mint === nativeMint && info.tokenAmount?.decimals === 9 ? info.tokenAmount.amount
      : type === 'transfer' ? info.amount : undefined
    const amount = amountInBaseUnits(raw)
    if (amount !== undefined) transfers.push(amount)
  }
  if (transfers.length !== 1) return undefined
  return deposit ? -transfers[0] : transfers[0]
}

function systemTransfer(instruction: ActivityInstruction) {
  if (!instruction.programId.equals(SystemProgram.programId) || !('parsed' in instruction)) return undefined
  const { type, info } = instruction.parsed
  if (type !== 'transfer' || typeof info?.source !== 'string' || typeof info?.destination !== 'string') return undefined
  const amount = amountInBaseUnits(info.lamports)
  return amount === undefined ? undefined : { source: info.source, destination: info.destination, amount }
}

function describeSolTransfer(transaction: ParsedTransactionWithMeta, family: PublicKey, vaults: ReturnType<typeof vaultAccounts>): ActivityDetails | undefined {
  if (transaction.meta?.err !== null) return undefined
  const familyVaults = new Map([
    [vaults.spending.toBase58(), 'Spending'], [vaults.savings.toBase58(), 'Savings'], [vaults.credit.toBase58(), 'Credit'],
  ])
  const internal = new Set([family.toBase58(), ...familyVaults.keys(), ...[vaults.spending, vaults.savings, vaults.credit]
    .map((vault) => getAssociatedTokenAddressSync(NATIVE_MINT, vault, true).toBase58())])
  const message = transaction.transaction.message
  const movements: ActivityDetails[] = []
  for (const instruction of message.instructions) {
    const transfer = systemTransfer(instruction)
    const vault = transfer && familyVaults.get(transfer.destination)
    if (transfer && vault && message.accountKeys.some(({ signer, pubkey }) => signer && pubkey.toBase58() === transfer.source)) {
      movements.push({ title: `${vault} vault funded`, asset: 'SOL', amount: transfer.amount })
    }
  }
  for (const { instructions } of executedVaultGroups(transaction, family)) {
    for (const instruction of instructions) {
      const transfer = systemTransfer(instruction)
      const vault = transfer && familyVaults.get(transfer.source)
      if (transfer && vault && !internal.has(transfer.destination)) {
        movements.push({ title: `${vault} vault SOL withdrawal`, asset: 'SOL', amount: -transfer.amount, recipient: transfer.destination })
      }
    }
  }
  return movements.length === 1 ? movements[0] : undefined
}

function executedConfigurations(transaction: ParsedTransactionWithMeta | null, family: PublicKey) {
  if (!transaction || transaction.meta?.err !== null) return []
  return transaction.transaction.message.instructions.flatMap((instruction) => {
    if (!('data' in instruction) || !instruction.programId.equals(SQUADS_PROGRAM) ||
        !instruction.accounts[0]?.equals(family) || !instruction.accounts[2] || !instruction.accounts[3] ||
        !Buffer.from(base58.encode(instruction.data)).equals(configExecute)) return []
    return [{ proposal: instruction.accounts[2], account: instruction.accounts[3], targets: instruction.accounts.slice(6) }]
  })
}

async function loadActivityConfigurations(transactions: (ParsedTransactionWithMeta | null)[], family: PublicKey) {
  const addresses = [...new Map(transactions.flatMap((transaction) => executedConfigurations(transaction, family))
    .map(({ account }) => [account.toBase58(), account])).values()]
  const configurations = new Map<string, generated.ConfigTransaction>()
  for (let offset = 0; offset < addresses.length; offset += 100) {
    const batch = addresses.slice(offset, offset + 100)
    const accounts = await connection.getMultipleAccountsInfo(batch, 'confirmed').catch(() => [])
    for (const [index, record] of accounts.entries()) {
      if (!record?.owner.equals(SQUADS_PROGRAM) || !record.data.subarray(0, 8).equals(configAccount)) continue
      try {
        const [config] = generated.ConfigTransaction.fromAccountInfo(record)
        const expected = getTransactionPda({ multisigPda: family, index: BigInt(config.index.toString()) })[0]
        if (config.multisig.equals(family) && expected.equals(batch[index])) configurations.set(expected.toBase58(), config)
      } catch {
        // A receipt can still link to the confirmed execution when its configuration cannot be decoded.
      }
    }
  }
  return configurations
}

function describeConfiguration(transaction: ParsedTransactionWithMeta, family: PublicKey,
  configurations: ReadonlyMap<string, generated.ConfigTransaction>): ActivityDetails | undefined {
  const executions = executedConfigurations(transaction, family)
  if (!executions.length) return undefined
  const generic = { title: 'Family settings updated' }
  if (executions.length !== 1) return generic
  const { proposal, account, targets } = executions[0]
  const config = configurations.get(account.toBase58())
  if (!config || !getProposalPda({ multisigPda: family, transactionIndex: BigInt(config.index.toString()) })[0].equals(proposal)) return generic

  const [first, second] = config.actions
  const removals = config.actions.filter((action) => action.__kind === 'RemoveSpendingLimit')
  if (first?.__kind === 'RemoveSpendingLimit' && removals.length === config.actions.length &&
    removals.every(({ spendingLimit }) => targets.some((key) => key.equals(spendingLimit)))) {
    if (config.actions.length === 1) return { title: 'Spending allowance revoked', allowance: first.spendingLimit.toBase58() }
    return { title: 'Spending allowances revoked', allowances: removals.map(({ spendingLimit }) => spendingLimit.toBase58()) }
  }
  if (first?.__kind !== 'AddSpendingLimit' || first.mint.toBase58() !== USDC_MINT || first.vaultIndex !== vaultIndexes.spending) return generic
  const allowance = getSpendingLimitPda({ multisigPda: family, createKey: first.createKey })[0]
  if (!targets.some((key) => key.equals(allowance))) return generic
  const member = first.members.length === 1 ? first.members[0].toBase58() : undefined
  if (config.actions.length === 1) return { title: 'Spending allowance granted', allowance: allowance.toBase58(), member }
  if (config.actions.length === 2 && second.__kind === 'RemoveSpendingLimit' && targets.some((key) => key.equals(second.spendingLimit))) {
    return { title: 'Spending allowances updated', allowance: allowance.toBase58(), member }
  }
  return generic
}

function executedVaultGroups(transaction: ParsedTransactionWithMeta, family: PublicKey) {
  return (transaction.meta?.innerInstructions ?? []).flatMap(({ index, instructions }) => {
    const parent = transaction.transaction.message.instructions[index]
    if (!parent || !('data' in parent) || !parent.programId.equals(SQUADS_PROGRAM) ||
        Buffer.from(base58.encode(parent.data)).toString('hex') !== vaultExecute || !parent.accounts[0]?.equals(family)) return []
    return [{ parent, instructions }]
  })
}

function exactPaymentDestination(
  instruction: ParsedInstruction | PartiallyDecodedInstruction, vaults: ReturnType<typeof vaultAccounts>, amount: bigint,
): string | undefined {
  if (!instruction.programId.equals(TOKEN_PROGRAM_ID) || !('parsed' in instruction)) return undefined
  const { type, info } = instruction.parsed
  if (type === 'transferChecked' && info?.source === vaults.spendingUsdc.toBase58() && info?.authority === vaults.spending.toBase58() &&
      info?.mint === USDC_MINT && info?.tokenAmount?.amount === amount.toString() && typeof info?.destination === 'string') {
    return info.destination
  }
  return undefined
}

function requestedPaymentReceipt(
  groups: ReturnType<typeof executedVaultGroups>, family: PublicKey, vaults: ReturnType<typeof vaultAccounts>, amount: bigint,
) {
  const matches: { member: string; recipient: string }[] = []
  for (const { parent, instructions } of groups) {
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
    const destination = getUsdcAccount(new PublicKey(receipt.recipient)).toBase58()
    const transfers = instructions.filter((ix) => exactPaymentDestination(ix, vaults, amount) === destination)
    if (transfers.length === 1) matches.push({ member: receipt.requester, recipient: receipt.recipient })
  }
  return matches.length === 1 ? matches[0] : undefined
}

function directPaymentRecipient(
  groups: ReturnType<typeof executedVaultGroups>, transaction: ParsedTransactionWithMeta, vaults: ReturnType<typeof vaultAccounts>, amount: bigint,
) {
  const destinations = groups.flatMap(({ instructions }) =>
    instructions.map((ix) => exactPaymentDestination(ix, vaults, amount)).filter((account) => account !== undefined))
  if (destinations.length !== 1) return undefined
  const [destination] = destinations
  if ([vaults.spendingUsdc, vaults.savingsUsdc, vaults.creditUsdc].some((ata) => ata.toBase58() === destination)) return undefined
  const index = transaction.transaction.message.accountKeys.findIndex(({ pubkey }) => pubkey.toBase58() === destination)
  if (index < 0) return undefined
  const owner = transaction.meta?.postTokenBalances?.find(({ accountIndex, mint }) => accountIndex === index && mint === USDC_MINT)?.owner
  if (!owner) return undefined
  try {
    return getUsdcAccount(new PublicKey(owner)).toBase58() === destination ? owner : undefined
  } catch {
    return undefined
  }
}
