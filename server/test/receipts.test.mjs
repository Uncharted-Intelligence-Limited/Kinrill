import assert from 'node:assert/strict'
import test from 'node:test'
import { checkBlockhash, connection } from '../chain/transactions.ts'
import { getReceipt } from '../family.mjs'

const signature = '1'.repeat(88)

test('checks the exact reviewed blockhash on a node that has observed the review slot', async (t) => {
  const blockhash = '1'.repeat(32)
  const check = t.mock.method(connection, 'isBlockhashValid', async () => ({ value: false }))

  assert.deepEqual(await checkBlockhash(blockhash, '120'), { valid: false })
  assert.deepEqual(check.mock.calls[0].arguments, [blockhash, { commitment: 'confirmed', minContextSlot: 120 }])
  await assert.rejects(() => checkBlockhash(blockhash, null), /Invalid transaction validity check/)
  await assert.rejects(() => checkBlockhash(blockhash, '9007199254740992'), /Invalid transaction validity check/)
  assert.equal(check.mock.callCount(), 1)
})

test('a missing signature expires only after the finalized validity height and a second lookup', async (t) => {
  const confirmed = { confirmationStatus: 'confirmed', err: null }
  let height = 100
  let replies = [null]
  const lookup = t.mock.method(connection, 'getSignatureStatuses', async () => ({ value: [replies.shift()] }))
  t.mock.method(connection, 'getBlockHeight', async (commitment) => {
    assert.equal(commitment, 'finalized')
    return height
  })

  assert.deepEqual(await getReceipt(signature, '100'), { status: 'pending' })
  assert.equal(lookup.mock.callCount(), 1)

  height = 101
  replies = [null, confirmed]
  assert.deepEqual(await getReceipt(signature, '100'), { status: 'confirmed' })
  assert.equal(lookup.mock.callCount(), 3)

  replies = [null, null]
  assert.deepEqual(await getReceipt(signature, '100'), { status: 'expired' })
  assert.equal(lookup.mock.callCount(), 5)
})

test('a processed transaction is still pending and a confirmed rejection is reported', async (t) => {
  let status = { confirmationStatus: 'processed', err: { InstructionError: [0, 'InsufficientFunds'] } }
  t.mock.method(connection, 'getSignatureStatuses', async () => ({ value: [status] }))
  const height = t.mock.method(connection, 'getBlockHeight', async () => 101)

  assert.deepEqual(await getReceipt(signature, '100'), { status: 'pending' })
  assert.equal(height.mock.callCount(), 0)

  status = { ...status, confirmationStatus: 'confirmed' }
  assert.deepEqual(await getReceipt(signature, '100'), { status: 'failed' })
  await assert.rejects(() => getReceipt(signature, '9007199254740992'), /Invalid transaction validity height/)
})
