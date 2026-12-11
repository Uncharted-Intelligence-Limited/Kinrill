import { planFamily, verifyFamilyPlanUpdate } from './family-plan-signatures.mjs'
import { storage } from './storage.mjs'

const maxAmount = (1n << 64n) - 1n

export function getBudgetPlan(address) {
  const family = planFamily(address)
  return storage().prepare('SELECT amount, revision FROM family_budget WHERE family = ?').get(family.toBase58()) ?? null
}

export class BudgetPlanConflict extends Error {
  constructor() {
    super('The family budget changed. Refresh it before saving another update.')
  }
}

export async function saveBudgetPlan(payload) {
  const { address, value: amount, revision: expected, signature } = await verifyFamilyPlanUpdate(payload, {
    field: 'amount', valid: (value) => /^[1-9]\d{0,19}$/.test(value) && BigInt(value) <= maxAmount,
    label: 'Kinrill monthly budget v1', subject: 'budget',
  })
  const database = storage()
  const current = database.prepare('SELECT amount, revision, signature FROM family_budget WHERE family = ?').get(address)
  if (current?.signature === signature) return { amount: current.amount, revision: current.revision }
  if ((current?.revision ?? 0) !== expected) throw new BudgetPlanConflict()
  const written = expected === 0
    ? database.prepare('INSERT OR IGNORE INTO family_budget (family, amount, revision, signature) VALUES (?, ?, 1, ?)')
      .run(address, amount, signature)
    : database.prepare('UPDATE family_budget SET amount = ?, revision = revision + 1, signature = ? WHERE family = ? AND revision = ?')
      .run(amount, signature, address, expected)
  if (written.changes !== 1) throw new BudgetPlanConflict()
  return { amount, revision: expected + 1 }
}
