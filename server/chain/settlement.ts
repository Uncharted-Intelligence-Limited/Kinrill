import { TOKEN_PROGRAM_ID } from '@solana/spl-token'
import { PublicKey } from '@solana/web3.js'
import type { ParsedTransactionWithMeta } from '@solana/web3.js'
import { getUsdcAccount, getVault } from './squads.ts'
import { connection } from './transactions.ts'
import { USDC_DECIMALS, USDC_MINT } from './types.ts'

const pageSize = 50
const maxHistoryPages = 10
const detailBatchSize = 8
const unavailable = { complete: false, contributions: [] }

export function readDirectUsdcContributions(transaction: ParsedTransactionWithMeta, destination: string, familyVaults: ReadonlySet<string>) {
  if (transaction.meta?.err !== null) return []
  const message = transaction.transaction.message
  const signers = new Set(message.accountKeys.filter(({ signer }) => signer).map(({ pubkey }) => pubkey.toBase58()))
  return message.instructions.flatMap((instruction) => {
    if (!instruction.programId.equals(TOKEN_PROGRAM_ID) || !('parsed' in instruction)) return []
    const { type, info } = instruction.parsed
    if (type !== 'transferChecked' || info?.destination !== destination || info.mint !== USDC_MINT ||
        !signers.has(info.authority) || familyVaults.has(info.authority) || info.tokenAmount?.decimals !== USDC_DECIMALS ||
        typeof info.tokenAmount?.amount !== 'string' || !/^[1-9]\d{0,19}$/.test(info.tokenAmount.amount) ||
        getUsdcAccount(new PublicKey(info.authority)).toBase58() !== info.source) return []
    return [{ wallet: info.authority as string, amount: BigInt(info.tokenAmount.amount) }]
  })
}

export async function loadSettlementContributions(family: PublicKey) {
  const spending = getUsdcAccount(getVault(family, 'spending'))
  const vaults = new Set([family.toBase58(), ...(['spending', 'savings', 'credit'] as const).map((name) => getVault(family, name).toBase58())])
  const totals = new Map<string, bigint>()
  const seen = new Set<string>()
  let before: string | undefined
  for (let page = 0; page < maxHistoryPages; page++) {
    const entries = await connection.getSignaturesForAddress(spending, { before, limit: pageSize }, 'confirmed')
    const successful = entries.filter(({ signature, err }) => {
      if (seen.has(signature)) return false
      seen.add(signature)
      return !err
    })
    for (let offset = 0; offset < successful.length; offset += detailBatchSize) {
      const signatures = successful.slice(offset, offset + detailBatchSize).map(({ signature }) => signature)
      const transactions = await connection.getParsedTransactions(signatures, { commitment: 'confirmed', maxSupportedTransactionVersion: 1 })
      if (transactions.length !== signatures.length) return unavailable
      for (const transaction of transactions) {
        if (!transaction?.meta) return unavailable
        for (const { wallet, amount } of readDirectUsdcContributions(transaction, spending.toBase58(), vaults)) {
          totals.set(wallet, (totals.get(wallet) ?? 0n) + amount)
        }
      }
    }
    if (entries.length < pageSize) {
      const contributions = [...totals].sort(([left], [right]) => (left < right ? -1 : left === right ? 0 : 1))
        .map(([wallet, amount]) => ({ wallet, amount }))
      return { complete: true, contributions }
    }
    const next = entries.at(-1)?.signature
    if (!next || next === before) return unavailable
    before = next
  }
  return unavailable
}
