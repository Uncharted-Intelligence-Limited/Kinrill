import assert from 'node:assert/strict'
import { generateKeyPairSync, sign } from 'node:crypto'
import { mkdtemp } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { test } from 'node:test'
import { getBase58Decoder } from '@solana/kit'
import { reservePayment, verifyApproval } from '../approval.mjs'

test('changing a payment amount invalidates a member approval signature', async () => {
  const { privateKey, publicKey } = generateKeyPairSync('ed25519')
  const signer = getBase58Decoder().decode(publicKey.export({ format: 'der', type: 'spki' }).subarray(-32))
  const request = {
    family: '7u3HeHxYDLhnCoErrtycNokbQYbWGzLs6JSDqGAv5PfF', requester: signer,
    recipient: '11111111111111111111111111111111', amount: '100000',
    expires: String(Math.floor(Date.now() / 1000) + 3600), nonce: 'f2f6dc41-f8e6-4167-9a1d-bf405a5b6ec8',
  }
  const message = ['FamilyVault payment approval v1', 'solana:devnet', ...Object.values(request)].join('\n')
  const signature = getBase58Decoder().decode(sign(null, Buffer.from(message), privateKey))
  await assert.rejects(verifyApproval({ ...request, signature, amount: '1000000' }), /signature could not be verified/)
})

test('concurrent reviews of a signed request retain a single transaction', async () => {
  const folder = await mkdtemp(join(tmpdir(), 'familyvault-approval-test-'))
  process.env.FAMILYVAULT_APPROVAL_DB = join(folder, 'approvals.sqlite')
  const request = { id: 'same-approval', expires: Math.floor(Date.now() / 1000) + 3600 }
  const options = {
    wallet: 'administrator',
    finalizedBlockHeight: async () => 100,
    refresh: async () => { throw new Error('should reuse the live transaction') },
  }
  const [first, second] = await Promise.all([
    reservePayment(request, { ...options, build: async () => ({ transaction: 'first', proposalIndex: '1', feePayer: options.wallet, lastValidBlockHeight: 100 }) }),
    reservePayment(request, { ...options, build: async () => ({ transaction: 'second', proposalIndex: '2', feePayer: options.wallet, lastValidBlockHeight: 100 }) }),
  ])
  assert.deepEqual(first, second)
  const build = async () => { throw new Error('should reuse the reservation') }
  assert.deepEqual(await reservePayment(request, { ...options, build }), first)
  await assert.rejects(reservePayment(request, { ...options, wallet: 'different administrator', build }), /already prepared/)

  let attempts = 0
  const expiredOptions = {
    ...options,
    build,
    finalizedBlockHeight: async () => 101,
    refresh: async (previous) => ({
      ...previous, transaction: `refreshed-${++attempts}`, lastValidBlockHeight: 251,
    }),
  }
  const [refreshed, raced] = await Promise.all([
    reservePayment(request, expiredOptions),
    reservePayment(request, expiredOptions),
  ])
  assert.deepEqual(refreshed, raced)
  assert.equal(refreshed.proposalIndex, first.proposalIndex)
  assert.equal(refreshed.feePayer, first.feePayer)
  assert.notEqual(refreshed.transaction, first.transaction)
  assert.equal(refreshed.lastValidBlockHeight, 251)
})
