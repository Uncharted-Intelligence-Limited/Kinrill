import { createHash } from 'node:crypto'
import { PublicKey } from '@solana/web3.js'
import { readLimits, readRequestedPayment } from './chain/squads.ts'
import { storage } from './storage.mjs'
import { verifyWalletSignature } from './wallet-signatures.mjs'

export function initializeApprovalStorage() {
  storage()
}

const resultRetention = 30 * 86_400
const terminalStatuses = new Set(['paid', 'rejected', 'cancelled', 'stale'])

function verifySignedApproval(payload) {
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
  if (Number(expires) > now + 86_400) throw new Error('The approval request has an invalid expiry.')
  const paymentFields = ['solana:devnet', family, requester, recipient, amount, expires, nonce].join('\n')
  const legacyMessage = `FamilyVault payment approval v1\n${paymentFields}`
  const kinrillMessage = `Kinrill payment approval v1\n${paymentFields}`
  const receiptMessage = `Kinrill payment approval v2\n${paymentFields}`
  const receiptAttribution = verifyWalletSignature(owners[1], [receiptMessage], signature)
  if (!receiptAttribution && !verifyWalletSignature(owners[1], [kinrillMessage, legacyMessage], signature)) {
    throw new Error('The request wallet signature could not be verified.')
  }
  // Both signature formats use the original request identifier.
  return { family, requester, recipient, amount, expires: Number(expires), id: createHash('sha256').update(legacyMessage).digest('hex'),
    ...(receiptAttribution ? { receiptAttribution } : {}) }
}

export async function verifyApproval(payload) {
  const request = verifySignedApproval(payload)
  requireUnexpired(request)
  const limits = await readLimits(new PublicKey(request.family))
  if (!limits.some((limit) => limit.member === request.requester)) throw new Error('The sender no longer has an active family allowance.')
  return request
}

export async function approvalStatus(payload) {
  const request = verifySignedApproval(payload)
  const now = Math.floor(Date.now() / 1000)
  const db = storage()
  const record = db.prepare('SELECT transaction_json FROM approval WHERE id = ? AND expires > ?').get(request.id, now - resultRetention)
  const waiting = { status: now < request.expires ? 'waiting' : 'expired' }
  if (!record) return request.expires <= now - resultRetention ? { status: 'unavailable' } : waiting
  const prepared = JSON.parse(record.transaction_json)
  if (prepared.trackedRequestId !== request.id || prepared.family !== request.family) return { status: 'unavailable' }
  if (terminalStatuses.has(prepared.outcome?.status)) return prepared.outcome
  const result = await readRequestedPayment(new PublicKey(request.family), BigInt(prepared.proposalIndex), new PublicKey(prepared.feePayer),
    new PublicKey(request.recipient), BigInt(request.amount), request.id)
  if (terminalStatuses.has(result.status)) {
    db.prepare('UPDATE approval SET transaction_json = ? WHERE id = ? AND transaction_json = ?')
      .run(JSON.stringify({ ...prepared, outcome: result }), request.id, record.transaction_json)
  }
  return result.status === 'waiting' ? waiting : result
}

export function findPaymentReceipt(requestId, family) {
  const record = storage().prepare('SELECT transaction_json FROM approval WHERE id = ? AND expires > ?')
    .get(requestId, Math.floor(Date.now() / 1000) - resultRetention)
  if (!record) return null
  const prepared = JSON.parse(record.transaction_json)
  if (prepared.trackedRequestId !== requestId || prepared.family !== family || !prepared.paymentReceipt) return null
  const { requester, recipient, amount } = prepared.paymentReceipt
  return { requester, recipient, amount, proposalIndex: prepared.proposalIndex }
}

export async function reservePayment(approval, { wallet, build, finalizedBlockHeight, refresh }) {
  const db = storage()
  const select = db.prepare('SELECT transaction_json FROM approval WHERE id = ?')
  const insert = db.prepare('INSERT OR IGNORE INTO approval (id, expires, transaction_json) VALUES (?, ?, ?)')
  const replace = db.prepare('UPDATE approval SET transaction_json = ? WHERE id = ? AND transaction_json = ?')
  db.prepare('DELETE FROM approval WHERE expires <= ?').run(Math.floor(Date.now() / 1000) - resultRetention)
  let prior = select.get(approval.id)
  if (!prior) {
    const transaction = await build()
    requireUnexpired(approval)
    const paymentReceipt = approval.receiptAttribution && transaction.trackedRequestId === approval.id
      ? { requester: approval.requester, recipient: approval.recipient, amount: approval.amount } : undefined
    insert.run(approval.id, approval.expires, JSON.stringify({ ...transaction, paymentReceipt }))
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
