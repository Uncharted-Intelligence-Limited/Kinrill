import { TOKEN_PROGRAM_ID } from '@solana/spl-token'
import { SYSVAR_CLOCK_PUBKEY } from '@solana/web3.js'
import type { ParsedTransactionWithMeta, PublicKey } from '@solana/web3.js'
import { getUsdcAccount, getVault } from './squads.ts'
import { connection, matchParsedTransactions } from './transactions.ts'
import { USDC_MINT } from './types.ts'

const historyPageSize = 50
const historyPageLimit = 10
const transactionBatchSize = 8

function externalSpending(transaction: ParsedTransactionWithMeta, source: string, familyAccounts: Set<string>) {
  const { meta, transaction: { message } } = transaction
  if (!meta || !meta.innerInstructions) return null
  if (meta.err) return 0n
  let total = 0n
  const instructions = [...message.instructions, ...meta.innerInstructions.flatMap(({ instructions }) => instructions)]
  for (const instruction of instructions) {
    if (!instruction.programId.equals(TOKEN_PROGRAM_ID) || !('parsed' in instruction)) continue
    const { type, info } = instruction.parsed
    if ((type !== 'transfer' && type !== 'transferChecked') || info?.source !== source) continue
    if (type === 'transferChecked' && info.mint !== USDC_MINT) return null
    if (typeof info.destination !== 'string') return null
    const amount = type === 'transferChecked' ? info.tokenAmount?.amount : info.amount
    if (typeof amount !== 'string' || !/^\d{1,20}$/.test(amount)) return null
    if (!familyAccounts.has(info.destination)) total += BigInt(amount)
  }
  return total
}

export async function loadMonthlySpending(multisig: PublicKey) {
  const clock = await connection.getAccountInfo(SYSVAR_CLOCK_PUBKEY, 'confirmed')
  if (!clock || clock.data.length < 40) return { startsAt: null, spend: null }
  const time = new Date(Number(clock.data.readBigInt64LE(32)) * 1000)
  const year = time.getUTCFullYear()
  const month = time.getUTCMonth()
  const startsAt = Date.UTC(year, month, 1) / 1000
  const endsAt = Date.UTC(year, month + 1, 1) / 1000
  if (!Number.isFinite(startsAt) || startsAt <= 0) return { startsAt: null, spend: null }
  const unavailable = { startsAt, spend: null }
  const spending = getUsdcAccount(getVault(multisig, 'spending'))
  const source = spending.toBase58()
  const familyAccounts = new Set([source, ...(['savings', 'credit'] as const).map((name) =>
    getUsdcAccount(getVault(multisig, name)).toBase58(),
  )])

  let spend = 0n
  let before: string | undefined
  const seen = new Set<string>()
  for (let page = 0; page < historyPageLimit; page += 1) {
    const entries = await connection.getSignaturesForAddress(spending, { before, limit: historyPageSize }, 'confirmed')
    const relevant = entries.filter(({ signature, blockTime, err }) => {
      if (seen.has(signature)) return false
      seen.add(signature)
      return !err && (blockTime == null || (blockTime >= startsAt && blockTime < endsAt))
    })
    for (let offset = 0; offset < relevant.length; offset += transactionBatchSize) {
      const batch = relevant.slice(offset, offset + transactionBatchSize)
      const replies = await connection.getParsedTransactions(batch.map(({ signature }) => signature), {
        commitment: 'confirmed', maxSupportedTransactionVersion: 1,
      })
      const parsed = matchParsedTransactions(batch, replies)
      for (let index = 0; index < batch.length; index += 1) {
        const transaction = parsed[index]
        const blockTime = batch[index].blockTime ?? transaction?.blockTime
        if (!transaction || blockTime == null) return unavailable
        if (blockTime < startsAt || blockTime >= endsAt) continue
        const amount = externalSpending(transaction, source, familyAccounts)
        if (amount === null) return unavailable
        spend += amount
      }
    }
    if (entries.length < historyPageSize || entries.some(({ blockTime }) => blockTime != null && blockTime < startsAt)) {
      return { startsAt, spend }
    }
    const cursor = entries.at(-1)?.signature
    if (cursor === before) return unavailable
    before = cursor
  }
  return unavailable
}
