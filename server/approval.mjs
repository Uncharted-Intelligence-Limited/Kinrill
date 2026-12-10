import { createHash, createPublicKey, verify } from 'node:crypto'
import { mkdirSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { DatabaseSync } from 'node:sqlite'
import { getBase58Encoder } from '@solana/kit'
import { PublicKey } from '@solana/web3.js'
import { readLimits } from './chain/squads.ts'

let database

function storage() {
  if (database) return database
  const path = resolve(process.env.KINRILL_APPROVAL_DB || process.env.FAMILYVAULT_APPROVAL_DB || 'server/.data/approvals.sqlite')
  mkdirSync(dirname(path), { recursive: true })
  database = new DatabaseSync(path)
  database.exec('CREATE TABLE IF NOT EXISTS approval (id TEXT PRIMARY KEY, expires INTEGER NOT NULL, transaction_json TEXT NOT NULL)')
  return database
}

export function initializeApprovalStorage() {
  storage()
}

export async function verifyApproval(payload) {
  const fields = ['family', 'requester', 'recipient', 'amount', 'expires', 'nonce', 'signature']
  if (typeof payload !== 'object' || !payload || fields.some((field) => typeof payload[field] !== 'string')) {
    throw new Error('The approval request is incomplete.')
  }
  const { family, requester, recipient, amount, expires, nonce, signature } = payload
  const owners = [family, requester, recipient].map((key) => new PublicKey(key))
  if (!/^\d{1,20}$/.test(amount) || BigInt(amount) <= 0n || BigInt(amount) > (1n << 64n) - 1n ||
    !/^\d{10}$/.test(expires) || !/^[a-f0-9-]{36}$/.test(nonce) || !/^[1-9A-HJ-NP-Za-km-z]{80,90}$/.test(signature)) {
    throw new Error('The approval request is invalid.')
  }
  const now = Math.floor(Date.now() / 1000)
  if (Number(expires) <= now || Number(expires) > now + 86_400) throw new Error('The approval request expired or has an invalid expiry.')
  const paymentFields = ['solana:devnet', family, requester, recipient, amount, expires, nonce].join('\n')
  const legacyMessage = `FamilyVault payment approval v1\n${paymentFields}`
  const kinrillMessage = `Kinrill payment approval v1\n${paymentFields}`
  const key = createPublicKey({ key: Buffer.concat([Buffer.from('302a300506032b6570032100', 'hex'), owners[1].toBuffer()]), format: 'der', type: 'spki' })
  const signatureBytes = getBase58Encoder().encode(signature)
  if (![kinrillMessage, legacyMessage].some((message) => verify(null, Buffer.from(message), key, signatureBytes))) {
    throw new Error('The request wallet signature could not be verified.')
  }
  const limits = await readLimits(owners[0])
  if (!limits.some((limit) => limit.member === requester)) throw new Error('The sender no longer has an active family allowance.')
  // Both signature formats must reserve the same proposal, including in existing approval databases.
  return { family, requester, recipient, amount, expires: Number(expires), id: createHash('sha256').update(legacyMessage).digest('hex') }
}

export async function reservePayment(approval, { wallet, build, finalizedBlockHeight, refresh }) {
  const db = storage()
  const select = db.prepare('SELECT transaction_json FROM approval WHERE id = ?')
  const insert = db.prepare('INSERT OR IGNORE INTO approval (id, expires, transaction_json) VALUES (?, ?, ?)')
  const replace = db.prepare('UPDATE approval SET transaction_json = ? WHERE id = ? AND transaction_json = ?')
  db.prepare('DELETE FROM approval WHERE expires <= ?').run(Math.floor(Date.now() / 1000))
  let prior = select.get(approval.id)
  if (!prior) {
    const transaction = await build()
    requireUnexpired(approval)
    insert.run(approval.id, approval.expires, JSON.stringify(transaction))
    prior = select.get(approval.id)
  }
  while (prior) {
    requireUnexpired(approval)
    const previous = JSON.parse(prior.transaction_json)
    if (previous.feePayer !== wallet) throw new Error('Another family administrator already prepared this request.')
    if (await finalizedBlockHeight() <= previous.lastValidBlockHeight) {
      requireUnexpired(approval)
      return previous
    }
    // A signed request stays tied to the same Squads creation instruction and proposal index.
    const transaction = await refresh(previous)
    requireUnexpired(approval)
    if (replace.run(JSON.stringify(transaction), approval.id, prior.transaction_json).changes) return transaction
    prior = select.get(approval.id)
  }
  throw new Error('The payment request expired. Ask the sender to create a new request.')
}

function requireUnexpired(approval) {
  if (approval.expires <= Math.floor(Date.now() / 1000)) {
    throw new Error('The payment request expired. Ask the sender to create a new request.')
  }
}
