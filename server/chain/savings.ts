import { createHash } from 'node:crypto'
import kamino from '@kamino-finance/klend-sdk'
import { createSolanaRpc, getBase58Encoder } from '@solana/kit'
import { TOKEN_PROGRAM_ID, unpackAccount } from '@solana/spl-token'
import { PublicKey } from '@solana/web3.js'
import type { ConfirmedSignatureInfo, ParsedInstruction, ParsedTransactionWithMeta } from '@solana/web3.js'
import { getUsdcAccount, getVault } from './squads.ts'
import { connection, matchParsedTransactions } from './transactions.ts'
import { MEMO_PROGRAM, USDC_MINT, YIELD_SHARE_MEMO } from './types.ts'

const base58 = getBase58Encoder()
const rpc = createSolanaRpc(connection.rpcEndpoint)
const kaminoProgram = new PublicKey(kamino.PROGRAM_ID)
const obligationType = new kamino.VanillaObligation(kamino.PROGRAM_ID)

const discriminator = (name: string) => createHash('sha256').update(`global:${name}`).digest('hex').slice(0, 16)
const supplyInstructions = new Set(['deposit_reserve_liquidity_and_obligation_collateral', 'deposit_reserve_liquidity_and_obligation_collateral_v2'].map(discriminator))
const redeemInstructions = new Set(['withdraw_obligation_collateral_and_redeem_reserve_collateral', 'withdraw_obligation_collateral_and_redeem_reserve_collateral_v2'].map(discriminator))
const informationalInstructions = new Set([
  'init_obligation', 'refresh_obligation', 'init_obligation_farms_for_reserve', 'refresh_obligation_farms_for_reserve',
].map(discriminator))

type SavingsEvent = {
  kind: 'transfer' | 'supply' | 'redeem' | 'share'
  signature: string
  timestamp: number | null
  before: bigint
  after: bigint
  shares: bigint
}

type SavingsReceipt = {
  kind: 'supply' | 'redeem' | 'share'
  signature: string
  timestamp: number | null
  amount: bigint
  earnings?: bigint
}

export type SavingsEarnings = {
  complete: boolean
  available: bigint | null
  realized: bigint | null
  shared: bigint | null
  principal: bigint | null
  receipts: SavingsReceipt[]
}

const unavailable: SavingsEarnings = { complete: false, available: null, realized: null, shared: null, principal: null, receipts: [] }

export function calculateSavingsEarnings(events: SavingsEvent[], snapshot: { cash: bigint; shares: bigint }): SavingsEarnings {
  let cash = 0n
  let shares = 0n
  let principal = 0n
  let realized = 0n
  let unshared = 0n
  let shared = 0n
  const receipts: SavingsReceipt[] = []
  for (const { kind, signature, timestamp, before, after, shares: quantity } of events) {
    if (before !== cash || after < 0n) return unavailable
    const change = after - before
    if (kind === 'supply') {
      if (change >= 0n || quantity <= 0n) return unavailable
      shares += quantity
      principal -= change
      receipts.push({ kind, signature, timestamp, amount: -change })
    } else if (kind === 'redeem') {
      if (change <= 0n || quantity <= 0n || quantity > shares) return unavailable
      // Round principal up so an indivisible token unit cannot be reported as profit.
      const basis = (principal * quantity + shares - 1n) / shares
      principal -= basis
      shares -= quantity
      const earnings = change - basis
      realized += earnings
      unshared += earnings
      receipts.push({ kind, signature, timestamp, amount: change, earnings })
    } else if (kind === 'share') {
      if (change >= 0n) return unavailable
      shared -= change
      receipts.push({ kind, signature, timestamp, amount: -change })
    }
    if (change < 0n) unshared += change
    unshared = unshared < 0n ? 0n : unshared > after ? after : unshared
    cash = after
  }
  if (cash !== snapshot.cash || shares !== snapshot.shares) return unavailable
  const netAfterSharing = realized - shared
  const available = unshared < netAfterSharing ? unshared : netAfterSharing
  return { complete: true, available: available < 0n ? 0n : available, realized, shared, principal, receipts: receipts.slice(-20).reverse() }
}

type TokenTransferInfo = {
  mint?: string
  account?: string
  source?: string
  destination?: string
  authority?: string
  amount?: string
  tokenAmount?: { amount?: string }
}

function parsedAmount(instructions: ParsedInstruction[], type: string, predicate: (info: TokenTransferInfo) => boolean): bigint | null {
  const matches = instructions.filter(({ programId, parsed }) =>
    programId.equals(TOKEN_PROGRAM_ID) && parsed?.type === type && parsed.info && predicate(parsed.info),
  )
  if (matches.length !== 1) return null
  const amount = matches[0].parsed.info.tokenAmount?.amount ?? matches[0].parsed.info.amount
  return typeof amount === 'string' && /^\d{1,20}$/.test(amount) ? BigInt(amount) : null
}

type SavingsAccounts = { owner: PublicKey; obligation: PublicKey; liquidity: PublicKey; spending: PublicKey; market: string; reserve: string }

export function savingsEvent(
  entry: Pick<ConfirmedSignatureInfo, 'signature' | 'blockTime'>,
  transaction: ParsedTransactionWithMeta,
  accounts: SavingsAccounts,
): SavingsEvent | null {
  const { meta, transaction: { message } } = transaction
  if (!meta) throw new Error('Savings transaction details are incomplete.')
  if (meta.err) return null
  const tokenIndex = message.accountKeys.findIndex(({ pubkey }) => pubkey.equals(accounts.liquidity))
  const balance = (entries: typeof meta.preTokenBalances) => BigInt(
    entries?.find(({ accountIndex, mint }) => accountIndex === tokenIndex && mint === USDC_MINT)?.uiTokenAmount.amount ?? '0',
  )
  const before = balance(meta.preTokenBalances)
  const after = balance(meta.postTokenBalances)
  const base = { signature: entry.signature, timestamp: entry.blockTime ?? null, before, after }
  const instructions = [...message.instructions, ...(meta.innerInstructions?.flatMap(({ instructions }) => instructions) ?? [])]
  const tokenInstructions = instructions.filter((instruction): instruction is ParsedInstruction => 'parsed' in instruction)
  const changes = instructions.flatMap((instruction) => {
    if (!('data' in instruction) || !instruction.programId.equals(kaminoProgram) ||
        !instruction.accounts.some((account) => account.equals(accounts.obligation))) return []
    const kind = Buffer.from(base58.encode(instruction.data).slice(0, 8)).toString('hex')
    if (informationalInstructions.has(kind)) return []
    if (supplyInstructions.has(kind)) return [{ kind: 'supply' as const, keys: instruction.accounts }]
    if (redeemInstructions.has(kind)) return [{ kind: 'redeem' as const, keys: instruction.accounts }]
    throw new Error('Savings history contains an unsupported Kamino position change.')
  })
  const liquidity = accounts.liquidity.toBase58()
  if (changes.length === 0) {
    if (before === after) return null
    const tagged = tokenInstructions.some((instruction) =>
      instruction.programId.equals(MEMO_PROGRAM) && instruction.parsed === YIELD_SHARE_MEMO,
    )
    const moved = tagged && before > after ? parsedAmount(tokenInstructions, 'transferChecked', (info) =>
      info.source === liquidity && info.destination === accounts.spending.toBase58() &&
      info.mint === USDC_MINT && info.authority === accounts.owner.toBase58(),
    ) : null
    return { ...base, kind: moved === before - after && moved !== 0n ? 'share' : 'transfer', shares: 0n }
  }

  const [{ kind, keys }] = changes
  if (changes.length !== 1 || !keys[0]?.equals(accounts.owner) || !keys[1]?.equals(accounts.obligation) ||
      keys[2]?.toBase58() !== accounts.market || keys[4]?.toBase58() !== accounts.reserve ||
      keys[5]?.toBase58() !== USDC_MINT) throw new Error('Savings history contains a mixed Kamino position change.')
  const supply = kind === 'supply'
  const reserveLiquidity = keys[supply ? 6 : 8]?.toBase58()
  const collateralMint = keys[7]?.toBase58()
  const collateralVault = keys[supply ? 8 : 6]?.toBase58()
  const shares = parsedAmount(tokenInstructions, supply ? 'mintTo' : 'burn', (info) =>
    info.mint === collateralMint && info.account === collateralVault,
  )
  const moved = parsedAmount(tokenInstructions, 'transferChecked', (info) =>
    info.mint === USDC_MINT && info.source === (supply ? liquidity : reserveLiquidity) &&
    info.destination === (supply ? reserveLiquidity : liquidity),
  )
  if (!shares || !moved || moved !== (supply ? before - after : after - before)) {
    throw new Error('Savings history could not verify the reserve transfers.')
  }
  return { ...base, kind, shares }
}

export async function loadSavingsEarnings(multisig: PublicKey, market: string, reserve: string): Promise<SavingsEarnings> {
  const owner = getVault(multisig, 'savings')
  const obligation = new PublicKey(await obligationType.toPda(market, owner.toBase58()))
  const liquidity = getUsdcAccount(owner)
  const spending = getUsdcAccount(getVault(multisig, 'spending'))
  const { context, value: [position, tokens] } = await connection.getMultipleAccountsInfoAndContext([obligation, liquidity], 'confirmed')
  if (position && !position.owner.equals(kaminoProgram)) return unavailable
  const state = position ? kamino.Obligation.decode(position.data) : null
  if (state && (state.lendingMarket !== market || state.owner !== owner.toBase58())) return unavailable
  const shares = BigInt(state?.deposits.find(({ depositReserve }) => depositReserve === reserve)?.depositedAmount.toString() ?? '0')
  const cash = tokens ? unpackAccount(liquidity, tokens, TOKEN_PROGRAM_ID).amount : 0n
  const limit = 101
  const options = { limit, minContextSlot: context.slot }
  const [balanceEntries, positionEntries] = await Promise.all([
    connection.getSignaturesForAddress(liquidity, options, 'confirmed'),
    connection.getSignaturesForAddress(obligation, options, 'confirmed'),
  ])
  const seen = new Map([...balanceEntries, ...positionEntries].map((entry) => [entry.signature, entry]))
  if (balanceEntries.length >= limit || positionEntries.length >= limit ||
      [...seen.values()].some(({ slot }) => slot > context.slot)) return unavailable
  const entries = [...seen.values()].filter(({ err }) => !err).sort((left, right) => right.slot - left.slot)
  try {
    const eventsBySlot = new Map<number, SavingsEvent[]>()
    for (let offset = 0; offset < entries.length; offset += 4) {
      const batch = entries.slice(offset, offset + 4)
      const replies = await connection.getParsedTransactions(batch.map(({ signature }) => signature), {
        commitment: 'confirmed', maxSupportedTransactionVersion: 1,
      })
      const details = matchParsedTransactions(batch, replies)
      for (const [index, entry] of batch.entries()) {
        const transaction = details[index]
        if (!transaction) return unavailable
        const event = savingsEvent(entry, transaction, { owner, obligation, liquidity, spending, market, reserve })
        if (!event) continue
        const group = eventsBySlot.get(entry.slot)
        if (group) group.push(event)
        else eventsBySlot.set(entry.slot, [event])
      }
    }
    const ordered: SavingsEvent[] = []
    for (const [slot, events] of [...eventsBySlot].reverse()) {
      if (events.length === 1) {
        ordered.push(events[0])
        continue
      }
      // The address indexes can return different orders for transactions in the same block.
      const block = await rpc.getBlock(BigInt(slot), { commitment: 'confirmed', transactionDetails: 'signatures', rewards: false }).send()
      if (!block) return unavailable
      const unmatched = new Map(events.map((event) => [event.signature, event]))
      for (const signature of block.signatures) {
        const event = unmatched.get(signature)
        if (!event) continue
        ordered.push(event)
        unmatched.delete(signature)
      }
      if (unmatched.size) return unavailable
    }
    return calculateSavingsEarnings(ordered, { cash, shares })
  } catch {
    return unavailable
  }
}
