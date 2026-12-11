import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import test from 'node:test'
import { PublicKey, SystemProgram, TransactionMessage, VersionedTransaction } from '@solana/web3.js'
import { connection } from '../chain/transactions.ts'
import { recoverReceipt } from '../chain/receipt-recovery.mjs'

const payer = new PublicKey('DcZ27rcLV2VfNGkFtKCMRANA3Th36P6yGaZbY7R93syK')
const recipient = new PublicKey('7u3HeHxYDLhnCoErrtycNokbQYbWGzLs6JSDqGAv5PfF')
const earlier = '3'.repeat(88)
const match = '4'.repeat(88)
const other = '5'.repeat(88)
const unavailable = '6'.repeat(88)

function transaction(lamports) {
  const message = new TransactionMessage({
    payerKey: payer, recentBlockhash: PublicKey.default.toBase58(),
    instructions: [SystemProgram.transfer({ fromPubkey: payer, toPubkey: recipient, lamports })],
  }).compileToV0Message()
  return {
    hash: createHash('sha256').update(message.serialize()).digest('hex'),
    raw: [Buffer.from(new VersionedTransaction(message).serialize()).toString('base64'), 'base64'],
  }
}

const reviewed = transaction(40_000)
const query = { wallet: payer.toBase58(), messageHash: reviewed.hash, minimumSlot: '200', lastValidBlockHeight: '100' }

test('wallet recovery requires the exact v0 message even when another transfer uses the same wallets', async (t) => {
  t.mock.method(connection, 'getEpochInfo', async () => ({ blockHeight: 99, absoluteSlot: 210 }))
  t.mock.method(connection, 'getSignaturesForAddress', async (wallet, options, commitment) => {
    assert.equal(wallet.toBase58(), payer.toBase58())
    assert.equal(options.minContextSlot, 200)
    assert.equal(commitment, 'confirmed')
    return [
      { signature: unavailable, slot: 226 }, { signature: other, slot: 225 },
      { signature: match, slot: 220 }, { signature: earlier, slot: 199 },
    ]
  })
  const recorded = []
  const result = await recoverReceipt(query, async (signature, commitment) => {
    recorded.push(signature)
    assert.equal(commitment, 'confirmed')
    if (signature === unavailable) throw new Error('429 Too Many Requests')
    return signature === match
      ? { slot: 220n, meta: { err: null }, transaction: reviewed.raw }
      : { slot: 225n, meta: { err: null }, transaction: transaction(50_000).raw }
  })

  assert.deepEqual(recorded, [unavailable, other, match])
  assert.deepEqual(result, { signature: match, status: 'confirmed' })
})

test('wallet recovery reports expiry only after a complete finalized search', async (t) => {
  let height = 100
  let records = []
  t.mock.method(connection, 'getEpochInfo', async () => ({ blockHeight: height, absoluteSlot: 240 }))
  t.mock.method(connection, 'getSignaturesForAddress', async (_wallet, options, commitment) => {
    assert.equal(options.minContextSlot, height > 100 ? 240 : 200)
    assert.equal(commitment, height > 100 ? 'finalized' : 'confirmed')
    return records
  })

  assert.deepEqual(await recoverReceipt(query, async () => null), { status: 'pending' })
  height = 101
  records = [{ signature: match, slot: 222 }]
  assert.deepEqual(await recoverReceipt(query, async () => null), { status: 'pending' })
  assert.deepEqual(await recoverReceipt(query, async () => { throw new Error('429 Too Many Requests') }), { status: 'pending' })
  const failed = await recoverReceipt(query, async () => ({
    slot: 222n, meta: { err: { InstructionError: [0, 'InsufficientFunds'] } }, transaction: reviewed.raw,
  }))
  assert.deepEqual(failed, { status: 'failed', signature: match })

  records = Array.from({ length: 64 }, () => ({ signature: other, slot: 222 }))
  const unrelated = transaction(50_000).raw
  assert.deepEqual(await recoverReceipt(query, async () => ({
    slot: 222n, meta: { err: null }, transaction: unrelated,
  })), { status: 'pending' })

  records = [{ signature: earlier, slot: 199 }]
  assert.deepEqual(await recoverReceipt(query, async () => { throw new Error('Older signatures should not be fetched') }),
    { status: 'expired' })
  await assert.rejects(() => recoverReceipt({ ...query, minimumSlot: '0' }), /Invalid transaction recovery window/)
})
