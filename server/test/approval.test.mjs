import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { generateKeyPairSync, randomUUID, sign } from 'node:crypto'
import { once } from 'node:events'
import { mkdtemp, rm } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { after, test } from 'node:test'
import { getBase58Decoder } from '@solana/kit'
import * as squads from '@sqds/multisig'
import { PublicKey } from '@solana/web3.js'
import { approvalStatus, declineApproval, publishApproval, reservePayment, verifyApproval, withdrawApproval } from '../approval.mjs'
import { createApiServer } from '../api.mjs'
import { connection } from '../chain/transactions.ts'
import { USDC_MINT } from '../chain/types.ts'

const approvalDirectory = await mkdtemp(join(tmpdir(), 'kinrill-approval-test-'))
process.env.KINRILL_APPROVAL_DB = join(approvalDirectory, 'approvals.sqlite')
after(() => rm(approvalDirectory, { recursive: true, force: true }))

test('old and new approval signatures reserve the same payment and bind its amount', async (t) => {
  const { privateKey, publicKey } = generateKeyPairSync('ed25519')
  const signer = getBase58Decoder().decode(publicKey.export({ format: 'der', type: 'spki' }).subarray(-32))
  const request = {
    family: '7u3HeHxYDLhnCoErrtycNokbQYbWGzLs6JSDqGAv5PfF', requester: signer,
    recipient: '11111111111111111111111111111111', amount: '100000',
    expires: String(Math.floor(Date.now() / 1000) + 3600), nonce: 'f2f6dc41-f8e6-4167-9a1d-bf405a5b6ec8',
  }
  const family = new PublicKey(request.family)
  const createKey = PublicKey.default
  const [pubkey, bump] = squads.getSpendingLimitPda({ multisigPda: family, createKey })
  const [data] = squads.accounts.SpendingLimit.fromArgs({
    multisig: family, createKey, vaultIndex: 0, mint: new PublicKey(USDC_MINT), amount: 100000, remainingAmount: 100000,
    lastReset: 0, period: squads.generated.Period.OneTime, bump, members: [new PublicKey(signer)],
    destinations: [new PublicKey(request.recipient)],
  }).serialize()
  t.mock.method(connection, 'getProgramAccounts', async () => [{ pubkey, account: { data } }])

  const verified = []
  for (const label of ['FamilyVault payment approval v1', 'Kinrill payment approval v1', 'Kinrill payment approval v2']) {
    const message = [label, 'solana:devnet', ...Object.values(request)].join('\n')
    const signature = getBase58Decoder().decode(sign(null, Buffer.from(message), privateKey))
    verified.push(await verifyApproval({ ...request, signature }))
    await assert.rejects(verifyApproval({ ...request, signature, amount: '1000000' }), /signature could not be verified/)
  }
  assert.deepEqual(verified[0], verified[1])
  assert.deepEqual(verified[2], { ...verified[0], receiptAttribution: true })
  const v1Message = ['Kinrill payment approval v1', 'solana:devnet', ...Object.values(request)].join('\n')
  assert.deepEqual(await verifyApproval({
    ...request, signature: getBase58Decoder().decode(sign(null, Buffer.from(v1Message), privateKey)), receiptAttribution: true,
  }), verified[0])
  const consent = 'Share this request with current family administrators.'
  const shared = ['Kinrill payment approval v3', 'solana:devnet', ...Object.values(request), consent].join('\n')
  const credit = ['Kinrill payment approval v4', 'solana:devnet', ...Object.values(request), consent,
    'Ask the family to consider borrowing USDC to fund this payment.'].join('\n')
  const sharedSignature = getBase58Decoder().decode(sign(null, Buffer.from(shared), privateKey))
  const creditSignature = getBase58Decoder().decode(sign(null, Buffer.from(credit), privateKey))
  assert.deepEqual(await verifyApproval({ ...request, signature: creditSignature, creditRequested: true }),
    { ...verified[2], sharedWithAdmins: true, creditRequested: true })
  await assert.rejects(verifyApproval({ ...request, signature: sharedSignature, creditRequested: true }), /signature could not be verified/)
  await assert.rejects(verifyApproval({ ...request, signature: creditSignature }), /signature could not be verified/)
})

test('a member withdrawal wins against an in-flight proposal preparation', async (t) => {
  const { privateKey, publicKey } = generateKeyPairSync('ed25519')
  const requester = new PublicKey(publicKey.export({ format: 'der', type: 'spki' }).subarray(-32))
  const family = new PublicKey('7u3HeHxYDLhnCoErrtycNokbQYbWGzLs6JSDqGAv5PfF')
  const recipient = PublicKey.default.toBase58()
  const terms = { family: family.toBase58(), requester: requester.toBase58(), recipient, amount: '100000',
    expires: String(Math.floor(Date.now() / 1000) + 3600), nonce: randomUUID() }
  const signatureFor = (message) => getBase58Decoder().decode(sign(null, Buffer.from(message.join('\n')), privateKey))
  const approval = { ...terms, signature: signatureFor(['Kinrill payment approval v2', 'solana:devnet', ...Object.values(terms)]) }
  const createKey = PublicKey.default
  const [pubkey, bump] = squads.getSpendingLimitPda({ multisigPda: family, createKey })
  const [data] = squads.accounts.SpendingLimit.fromArgs({ multisig: family, createKey, vaultIndex: 0, mint: new PublicKey(USDC_MINT),
    amount: 100000, remainingAmount: 100000, lastReset: 0, period: squads.generated.Period.OneTime, bump, members: [requester],
    destinations: [PublicKey.default] }).serialize()
  t.mock.method(connection, 'getProgramAccounts', async () => [{ pubkey, account: { data } }])
  const request = await verifyApproval(approval)
  const signature = signatureFor(['Kinrill withdraw payment request v1', 'solana:devnet', request.family, request.requester,
    request.recipient, request.amount, request.id])
  const wait = Promise.withResolvers()
  const preparation = reservePayment(request, {
    wallet: 'administrator', build: () => wait.promise,
    finalizedLifetime: async () => { throw new Error('No transaction should be released after withdrawal.') },
  })
  try {
    await assert.rejects(withdrawApproval({ approval, signature: approval.signature }), /wallet that sent this request/)
    const outcome = { id: request.id, status: 'withdrawn' }
    assert.deepEqual(await withdrawApproval({ approval, signature }), outcome)
    assert.deepEqual(await withdrawApproval({ approval, signature }), outcome)
  } finally {
    wait.resolve({ transaction: 'unsigned', proposalIndex: '1', feePayer: 'administrator', lastValidBlockHeight: 100 })
    await assert.rejects(preparation, /member withdrew/)
  }
  assert.deepEqual(await approvalStatus(approval), { status: 'withdrawn' })
  await assert.rejects(verifyApproval(approval), /member withdrew/)
})

test('a signed administrator decline closes the shared request and blocks payment preparation', async (t) => {
  const makeWallet = () => {
    const { privateKey, publicKey } = generateKeyPairSync('ed25519')
    const key = new PublicKey(publicKey.export({ format: 'der', type: 'spki' }).subarray(-32))
    return { key, signFields: (fields) => getBase58Decoder().decode(sign(null, Buffer.from(fields.join('\n')), privateKey)) }
  }
  const administrator = makeWallet()
  const requester = makeWallet()
  const createKey = administrator.key
  const [family, bump] = squads.getMultisigPda({ createKey })
  const recipient = PublicKey.default.toBase58()
  const terms = { family: family.toBase58(), requester: requester.key.toBase58(), recipient, amount: '2500000',
    expires: String(Math.floor(Date.now() / 1000) + 3600), nonce: randomUUID() }
  const approval = { ...terms, signature: requester.signFields(['Kinrill payment approval v3', 'solana:devnet', ...Object.values(terms),
    'Share this request with current family administrators.']) }
  const [familyData] = squads.accounts.Multisig.fromArgs({ createKey, configAuthority: PublicKey.default, threshold: 1,
    timeLock: 0, transactionIndex: 0, staleTransactionIndex: 0, rentCollector: administrator.key, bump,
    members: [{ key: administrator.key, permissions: squads.types.Permissions.all() }] }).serialize()
  t.mock.method(connection, 'getAccountInfo', async (address, commitment) => {
    assert.ok(address.equals(family))
    assert.equal(commitment, 'finalized')
    return { owner: squads.PROGRAM_ID, data: familyData }
  })
  const [pubkey, limitBump] = squads.getSpendingLimitPda({ multisigPda: family, createKey })
  const [data] = squads.accounts.SpendingLimit.fromArgs({ multisig: family, createKey, vaultIndex: 0, mint: new PublicKey(USDC_MINT),
    amount: 100000, remainingAmount: 100000, lastReset: 0, period: squads.generated.Period.OneTime, bump: limitBump,
    members: [requester.key], destinations: [PublicKey.default] }).serialize()
  t.mock.method(connection, 'getProgramAccounts', async () => [{ pubkey, account: { data } }])

  const request = await verifyApproval(approval)
  assert.deepEqual(await publishApproval(approval), { id: request.id })
  function decline(wallet) {
    const address = wallet.key.toBase58()
    const fields = ['Kinrill decline payment request v1', 'solana:devnet', terms.family, address, terms.requester, recipient, terms.amount, request.id]
    return { approval, wallet: address, signature: wallet.signFields(fields) }
  }
  await assert.rejects(declineApproval(decline(requester)), /requires a Kinrill administrator/)
  await assert.rejects(declineApproval({ ...decline(administrator), wallet: requester.key.toBase58() }), /Sign the decline/)

  t.mock.method(connection, 'getGenesisHash', async () => 'EtWTRABZaYq6iMfeYKouRu166VU2xqa1wcaWoxPkrZBG')
  const api = createApiServer(Buffer.alloc(0))
  t.after(() => {
    api.closeAllConnections()
    return new Promise(resolve => api.close(resolve))
  })
  api.listen(0, '127.0.0.1')
  await once(api, 'listening')

  const wait = Promise.withResolvers()
  const preparation = reservePayment(request, { wallet: administrator.key.toBase58(), build: () => wait.promise,
    finalizedLifetime: async () => { throw new Error('No transaction should be released after decline.') } })
  try {
    const result = { id: request.id, status: 'declined' }
    const response = await fetch(`http://127.0.0.1:${api.address().port}/api/approval/decline`, {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(decline(administrator)),
    })
    assert.equal(response.status, 200)
    assert.deepEqual(await response.json(), result)
    assert.deepEqual(await declineApproval(decline(administrator)), result)
  } finally {
    wait.resolve({ transaction: 'unsigned', proposalIndex: '1', feePayer: administrator.key.toBase58(), lastValidBlockHeight: 100 })
    await assert.rejects(preparation, /administrator declined/)
  }
  assert.deepEqual(await approvalStatus(approval), { status: 'declined' })
  await assert.rejects(verifyApproval(approval), /administrator declined/)
  await assert.rejects(publishApproval(approval), /administrator declined/)
})

test('concurrent reviews of a signed request retain a single transaction', async () => {
  const request = { id: 'same-approval', expires: Math.floor(Date.now() / 1000) + 3600 }
  const options = {
    wallet: 'administrator',
    finalizedLifetime: async () => ({ blockHeight: 100, absoluteSlot: 120 }),
    renew: async () => { throw new Error('should reuse the live transaction') },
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
    finalizedLifetime: async () => ({ blockHeight: 101, absoluteSlot: 121 }),
    renew: async (previous, slot) => {
      assert.equal(slot, 121)
      return { ...previous, transaction: `refreshed-${++attempts}`, lastValidBlockHeight: 251 }
    },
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

  const administrators = ['other administrator', 'third administrator']
  const handoffs = await Promise.allSettled(administrators.map((wallet) => reservePayment(request, {
    wallet, build,
    finalizedLifetime: async () => ({ blockHeight: 252, absoluteSlot: 275 }),
    renew: async (previous, slot) => {
      assert.equal(slot, 275)
      return { ...previous, transaction: `handoff-${wallet}`, feePayer: wallet, lastValidBlockHeight: 401 }
    },
  })))
  const accepted = handoffs.filter(({ status }) => status === 'fulfilled')
  assert.equal(accepted.length, 1)
  assert.ok(administrators.includes(accepted[0].value.feePayer))
  assert.match(handoffs.find(({ status }) => status === 'rejected').reason.message, /already prepared/)
})

test('a filesystem-backed approval stays tied to its original proposal across process restarts', async (t) => {
  const folder = await mkdtemp(join(tmpdir(), 'kinrill-approval-restart-'))
  t.after(() => rm(folder, { recursive: true, force: true }))
  const moduleUrl = new URL('../approval.mjs', import.meta.url).href
  const source = `
    import { initializeApprovalStorage, reservePayment } from ${JSON.stringify(moduleUrl)}
    initializeApprovalStorage()
    const reserved = await reservePayment({ id: 'persistent-request', expires: Math.floor(Date.now() / 1000) + 3600 }, {
      wallet: 'administrator', finalizedLifetime: async () => ({ blockHeight: 10, absoluteSlot: 12 }),
      build: async () => {
        if (process.argv[1] === 'reopen') throw new Error('The original reservation was lost.')
        return { transaction: 'original', proposalIndex: '4', feePayer: 'administrator', lastValidBlockHeight: 100 }
      },
      renew: async () => { throw new Error('The live reservation should be reused.') },
    })
    console.log(JSON.stringify(reserved))
  `
  const env = { ...process.env, KINRILL_APPROVAL_DB: join(folder, 'approvals.sqlite') }
  const attempt = (phase) => {
    const result = spawnSync(process.execPath, ['--input-type=module', '--eval', source, phase], { env, encoding: 'utf8', timeout: 10_000 })
    assert.equal(result.status, 0, result.error?.message ?? result.stderr)
    return JSON.parse(result.stdout)
  }
  assert.deepEqual(attempt('create'), attempt('reopen'))
})
