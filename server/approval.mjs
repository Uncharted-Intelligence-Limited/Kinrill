import { createHash } from 'node:crypto'
import { PublicKey } from '@solana/web3.js'
import { loadSquad, readLimits, readRequestedPayment, requireAdministrator, requireUnsubmittedPaymentReservation } from './chain/squads.ts'
import { connection } from './chain/transactions.ts'
import { storage } from './storage.mjs'
import { verifyWalletSignature } from './wallet-signatures.mjs'

export function initializeApprovalStorage() {
  storage()
}

const resultRetention = 30 * 86_400
const terminalStatuses = new Set(['paid', 'rejected', 'cancelled', 'stale', 'withdrawn', 'declined'])
const closedStatuses = {
  withdrawn: 'The member withdrew this payment request.',
  declined: 'A family administrator declined this payment request.',
}
const closed = "json_extract(transaction_json, '$.outcome.status') IN ('withdrawn', 'declined')"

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
  const sharedMessage = `Kinrill payment approval v3\n${paymentFields}\nShare this request with current family administrators.`
  const creditRequested = payload.creditRequested === true
  const delivery = creditRequested
    ? `Kinrill payment approval v4\n${paymentFields}\nShare this request with current family administrators.\nAsk the family to consider borrowing USDC to fund this payment.`
    : sharedMessage
  const sharedWithAdmins = verifyWalletSignature(owners[1], [delivery], signature)
  if (creditRequested && !sharedWithAdmins) throw new Error('The request wallet signature could not be verified.')
  const receiptAttribution = sharedWithAdmins || verifyWalletSignature(owners[1], [receiptMessage], signature)
  if (!receiptAttribution && !verifyWalletSignature(owners[1], [kinrillMessage, legacyMessage], signature)) {
    throw new Error('The request wallet signature could not be verified.')
  }
  // Funding preferences do not change the payment used by duplicate protection.
  return { family, requester, recipient, amount, expires: Number(expires), id: createHash('sha256').update(legacyMessage).digest('hex'),
    ...(receiptAttribution ? { receiptAttribution } : {}), ...(sharedWithAdmins ? { sharedWithAdmins } : {}),
    ...(creditRequested ? { creditRequested } : {}) }
}

export async function verifyApproval(payload) {
  const request = verifySignedApproval(payload)
  requireUnexpired(request)
  await requireActiveRequester(request)
  requireOpenApproval(storage(), request.id)
  return request
}

async function requireActiveRequester(request) {
  const limits = await readLimits(new PublicKey(request.family))
  if (!limits.some((limit) => limit.member === request.requester)) throw new Error('The sender no longer has an active family allowance.')
}

function requireOpenApproval(db, id) {
  const record = db.prepare(`SELECT json_extract(transaction_json, '$.outcome.status') AS status
    FROM approval WHERE id = ? AND ${closed}`).get(id)
  if (record) throw new Error(closedStatuses[record.status])
}

export async function publishApproval(payload) {
  const request = await verifyApproval(payload)
  if (!request.sharedWithAdmins) throw new Error('The requester did not authorize delivery to the family inbox.')
  requireUnexpired(request)
  const { family, requester, recipient, amount, expires } = request
  const signed = { family, requester, recipient, amount, expires: String(expires), nonce: payload.nonce, signature: payload.signature,
    receiptAttribution: true, sharedWithAdmins: true, ...(request.creditRequested ? { creditRequested: true } : {}) }
  const db = storage()
  db.prepare('DELETE FROM approval_inbox WHERE expires <= ?').run(Math.floor(Date.now() / 1000))
  db.prepare(`INSERT OR IGNORE INTO approval_inbox (id, family, requester, expires, signed_json)
    SELECT ?, ?, ?, ?, ? WHERE NOT EXISTS (SELECT 1 FROM approval WHERE id = ? AND ${closed})`)
    .run(request.id, family, requester, expires, JSON.stringify(signed), request.id)
  requireOpenApproval(db, request.id)
  return { id: request.id }
}

export async function withdrawApproval(payload) {
  const request = verifySignedApproval(payload?.approval)
  const { family, requester, recipient, amount, id } = request
  const { signature } = payload
  const message = ['Kinrill withdraw payment request v1', 'solana:devnet', family, requester, recipient, amount, id].join('\n')
  if (typeof signature !== 'string' || !/^[1-9A-HJ-NP-Za-km-z]{80,90}$/.test(signature) ||
      !verifyWalletSignature(new PublicKey(requester), [message], signature)) {
    throw new Error('Sign the withdrawal with the wallet that sent this request.')
  }
  return closeApproval(request, 'withdrawn')
}

export async function declineApproval(payload) {
  const request = verifySignedApproval(payload?.approval)
  const { family, requester, recipient, amount, id } = request
  const { wallet, signature } = payload
  const message = ['Kinrill decline payment request v1', 'solana:devnet', family, wallet, requester, recipient, amount, id].join('\n')
  if (typeof wallet !== 'string' || !/^[1-9A-HJ-NP-Za-km-z]{32,44}$/.test(wallet) ||
      typeof signature !== 'string' || !/^[1-9A-HJ-NP-Za-km-z]{80,90}$/.test(signature) ||
      !verifyWalletSignature(new PublicKey(wallet), [message], signature)) {
    throw new ApprovalAccessDenied('Sign the decline with a current family administrator wallet.')
  }
  requireAdministrator(await loadSquad(new PublicKey(family), 'finalized'), new PublicKey(wallet))
  return closeApproval(request, 'declined')
}

async function closeApproval(request, status) {
  const { family, id } = request
  const db = storage()
  removeOldApprovalRecords(db)
  const select = db.prepare('SELECT transaction_json FROM approval WHERE id = ?')
  const insert = db.prepare('INSERT OR IGNORE INTO approval (id, expires, transaction_json) VALUES (?, ?, ?)')
  const replace = db.prepare('UPDATE approval SET transaction_json = ? WHERE id = ? AND transaction_json = ?')
  const outcome = { status }
  const record = JSON.stringify({ family, trackedRequestId: id, outcome })
  const result = { id, ...outcome }

  if (!select.get(id) && !db.prepare('SELECT 1 FROM approval_inbox WHERE id = ?').get(id)) {
    requireUnexpired(request)
    await requireActiveRequester(request)
  }
  // Closing a request and preparing its payment compete for the same reservation row.
  for (;;) {
    const prior = select.get(id)
    const previous = prior && JSON.parse(prior.transaction_json)
    if (previous?.outcome?.status === status) return result
    requireUnexpired(request)
    if (!previous) {
      if (insert.run(id, request.expires, record).changes) return result
      continue
    }
    if (Object.hasOwn(closedStatuses, previous.outcome?.status)) throw new Error(closedStatuses[previous.outcome.status])
    if (terminalStatuses.has(previous.outcome?.status)) throw new Error('This request already has a recorded proposal outcome.')
    const finalized = await connection.getEpochInfo('finalized')
    if (finalized.blockHeight <= previous.lastValidBlockHeight) {
      throw new Error('An administrator prepared a payment. Try again after that transaction expires.')
    }
    const marker = previous.trackedRequestId === id ? id : undefined
    await requireUnsubmittedPaymentReservation(new PublicKey(family), BigInt(previous.proposalIndex), marker, finalized.absoluteSlot)
    requireUnexpired(request)
    if (replace.run(record, id, prior.transaction_json).changes) return result
  }
}

export class ApprovalAccessDenied extends Error {}

export function readApprovalInbox(payload) {
  return readWaitingApprovals(payload, false)
}

export async function readApprovalNotifications(payload) {
  const { family, wallet, requests } = await readWaitingApprovals(payload, true)
  return { family, wallet, requestIds: requests.map(({ id }) => id) }
}

async function readWaitingApprovals(payload, notificationsOnly) {
  const { family, wallet, expires, signature } = payload ?? {}
  if (![family, wallet].every((address) => typeof address === 'string' && /^[1-9A-HJ-NP-Za-km-z]{32,44}$/.test(address)) ||
      typeof expires !== 'string' || !/^\d{10}$/.test(expires) ||
      typeof signature !== 'string' || !/^[1-9A-HJ-NP-Za-km-z]{80,90}$/.test(signature)) {
    throw new ApprovalAccessDenied('Sign the family inbox permission with an administrator wallet.')
  }
  const now = Math.floor(Date.now() / 1000)
  const lifetime = notificationsOnly ? 7 * 86_400 : 3_600
  if (Number(expires) <= now || Number(expires) > now + lifetime + 120) {
    throw new ApprovalAccessDenied('The family inbox permission has expired or is invalid.')
  }
  const admin = new PublicKey(wallet)
  const multisig = new PublicKey(family)
  const label = notificationsOnly ? 'Kinrill payment request alerts v1' : 'Kinrill family inbox access v1'
  const scope = notificationsOnly ? 'Read pending payment request identifiers only.' : 'Read family payment requests only.'
  const message = [label, 'solana:devnet', family, wallet, expires, scope].join('\n')
  if (!verifyWalletSignature(admin, [message], signature)) throw new ApprovalAccessDenied('The inbox permission signature could not be verified.')
  const account = await loadSquad(multisig)
  try {
    requireAdministrator(account, admin)
  } catch (error) {
    throw new ApprovalAccessDenied(error.message)
  }
  const activeMembers = new Set((await readLimits(multisig)).map(({ member }) => member))
  const rows = storage().prepare(`
    SELECT inbox.id, inbox.requester, inbox.signed_json, approval.transaction_json
    FROM approval_inbox AS inbox LEFT JOIN approval USING (id)
    WHERE inbox.family = ? AND inbox.expires > ? ORDER BY inbox.expires, inbox.id
  `).all(family, now)
  const requests = []
  for (const row of rows) {
    if (!activeMembers.has(row.requester)) continue
    const approval = JSON.parse(row.signed_json)
    if (row.transaction_json) {
      const status = await approvalStatus(approval)
      if (status.status !== 'waiting' && status.status !== 'unavailable') continue
    }
    requests.push({ id: row.id, approval })
  }
  return { family, wallet, requests }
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

export async function reservePayment(approval, { wallet, build, finalizedLifetime, renew }) {
  const db = storage()
  const select = db.prepare('SELECT transaction_json FROM approval WHERE id = ?')
  const insert = db.prepare('INSERT OR IGNORE INTO approval (id, expires, transaction_json) VALUES (?, ?, ?)')
  const replace = db.prepare('UPDATE approval SET transaction_json = ? WHERE id = ? AND transaction_json = ?')
  removeOldApprovalRecords(db)
  const withReceipt = (transaction, previous) => {
    if (transaction.trackedRequestId !== approval.id) return transaction
    const paymentReceipt = approval.receiptAttribution
      ? { requester: approval.requester, recipient: approval.recipient, amount: approval.amount } : previous?.paymentReceipt
    return paymentReceipt ? { ...transaction, paymentReceipt } : transaction
  }
  let prior = select.get(approval.id)
  if (!prior) {
    const transaction = await build()
    requireUnexpired(approval)
    insert.run(approval.id, approval.expires, JSON.stringify(withReceipt(transaction)))
    prior = select.get(approval.id)
  }
  while (prior) {
    requireUnexpired(approval)
    const previous = JSON.parse(prior.transaction_json)
    if (Object.hasOwn(closedStatuses, previous.outcome?.status)) throw new Error(closedStatuses[previous.outcome.status])
    if (terminalStatuses.has(previous.outcome?.status)) throw new Error('This request already has a recorded proposal outcome.')
    const finalized = await finalizedLifetime()
    if (finalized.blockHeight <= previous.lastValidBlockHeight) {
      const latest = select.get(approval.id)
      if (latest?.transaction_json !== prior.transaction_json) {
        prior = latest
        continue
      }
      if (previous.feePayer !== wallet) throw new Error('Another family administrator already prepared this request. Try again after that transaction expires.')
      requireUnexpired(approval)
      return previous
    }
    const transaction = withReceipt(await renew(previous, finalized.absoluteSlot), previous)
    requireUnexpired(approval)
    if (replace.run(JSON.stringify(transaction), approval.id, prior.transaction_json).changes) return transaction
    prior = select.get(approval.id)
  }
  throw new Error('The payment request expired. Ask the sender to create a new request.')
}

function removeOldApprovalRecords(db) {
  db.prepare('DELETE FROM approval WHERE expires <= ?').run(Math.floor(Date.now() / 1000) - resultRetention)
}

function requireUnexpired(approval) {
  if (approval.expires <= Math.floor(Date.now() / 1000)) {
    throw new Error('The payment request expired. Ask the sender to create a new request.')
  }
}
