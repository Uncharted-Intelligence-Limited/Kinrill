import { planFamily, verifyFamilyPlanUpdate } from './family-plan-signatures.mjs'
import { storage } from './storage.mjs'

export function getEarningsPlan(address) {
  const family = planFamily(address).toBase58()
  return storage().prepare('SELECT percent, revision FROM family_earnings_plan WHERE family = ?').get(family)
    ?? { percent: null, revision: 0 }
}

export class EarningsPlanConflict extends Error {
  constructor() {
    super('The family earnings split changed. Load the current split before saving.')
  }
}

export async function saveEarningsPlan(payload) {
  const { address, value, revision, signature } = await verifyFamilyPlanUpdate(payload, {
    field: 'percent', valid: (percent) => /^(?:none|0|[1-9]\d?|100)$/.test(percent),
    label: 'Kinrill earnings split v1', subject: 'earnings split',
  })
  const percent = value === 'none' ? null : Number(value)
  const db = storage()
  const current = db.prepare('SELECT percent, revision, signature FROM family_earnings_plan WHERE family = ?').get(address)
  if (current?.signature === signature) return { percent: current.percent, revision: current.revision }
  if ((current?.revision ?? 0) !== revision) throw new EarningsPlanConflict()
  const written = revision === 0
    ? db.prepare('INSERT OR IGNORE INTO family_earnings_plan (family, percent, revision, signature) VALUES (?, ?, 1, ?)')
      .run(address, percent, signature)
    : db.prepare('UPDATE family_earnings_plan SET percent = ?, revision = revision + 1, signature = ? WHERE family = ? AND revision = ?')
      .run(percent, signature, address, revision)
  if (written.changes !== 1) throw new EarningsPlanConflict()
  return { percent, revision: revision + 1 }
}
