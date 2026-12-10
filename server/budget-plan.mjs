import { PublicKey } from '@solana/web3.js'
import { loadSquad, requireAdministrator } from './chain/squads.ts'
import { storage } from './storage.mjs'
import { verifyWalletSignature } from './wallet-signatures.mjs'

const addressFormat = /^[1-9A-HJ-NP-Za-km-z]{32,44}$/
const maxAmount = (1n << 64n) - 1n

function budgetFamily(address) {
  if (typeof address !== 'string' || !addressFormat.test(address)) throw new Error('Invalid family address.')
  return new PublicKey(address)
}

export function getBudgetPlan(address) {
  const family = budgetFamily(address)
  return storage().prepare('SELECT amount, revision FROM family_budget WHERE family = ?').get(family.toBase58()) ?? null
}

export class BudgetPlanConflict extends Error {
  constructor() {
    super('The family budget changed. Refresh it before saving another update.')
  }
}

export async function saveBudgetPlan(payload) {
  const fields = ['family', 'wallet', 'amount', 'revision', 'expires', 'signature']
  if (!payload || typeof payload !== 'object' || fields.some((field) => typeof payload[field] !== 'string')) {
    throw new Error('The signed budget update is incomplete.')
  }
  const { family, wallet, amount, revision, expires, signature } = payload
  const key = budgetFamily(family)
  if (!addressFormat.test(wallet) || !/^[1-9]\d{0,19}$/.test(amount) || BigInt(amount) > maxAmount ||
      !/^(0|[1-9]\d{0,13})$/.test(revision) || !/^\d{10}$/.test(expires) || !/^[1-9A-HJ-NP-Za-km-z]{80,90}$/.test(signature)) {
    throw new Error('The signed budget update is invalid.')
  }
  const now = Math.floor(Date.now() / 1000)
  if (Number(expires) <= now || Number(expires) > now + 600) throw new Error('The budget update expired. Sign it again.')
  const admin = new PublicKey(wallet)
  const message = ['Kinrill monthly budget v1', 'solana:devnet', family, wallet, amount, revision, expires].join('\n')
  if (!verifyWalletSignature(admin, [message], signature)) throw new Error('The budget wallet signature could not be verified.')
  requireAdministrator(await loadSquad(key), admin)
  if (Number(expires) <= Math.floor(Date.now() / 1000)) throw new Error('The budget update expired. Sign it again.')

  const database = storage()
  const address = key.toBase58()
  const current = database.prepare('SELECT amount, revision, signature FROM family_budget WHERE family = ?').get(address)
  if (current?.signature === signature) return { amount: current.amount, revision: current.revision }
  const expected = Number(revision)
  if ((current?.revision ?? 0) !== expected) throw new BudgetPlanConflict()
  const written = expected === 0
    ? database.prepare('INSERT OR IGNORE INTO family_budget (family, amount, revision, signature) VALUES (?, ?, 1, ?)')
      .run(address, amount, signature)
    : database.prepare('UPDATE family_budget SET amount = ?, revision = revision + 1, signature = ? WHERE family = ? AND revision = ?')
      .run(amount, signature, address, expected)
  if (written.changes !== 1) throw new BudgetPlanConflict()
  return { amount, revision: expected + 1 }
}
