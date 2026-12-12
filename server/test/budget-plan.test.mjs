import assert from 'node:assert/strict'
import { generateKeyPairSync, sign } from 'node:crypto'
import { mkdtemp, rm } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { test } from 'node:test'
import { getBase58Decoder } from '@solana/kit'
import * as squads from '@sqds/multisig'
import { Keypair, PublicKey } from '@solana/web3.js'
import { BudgetPlanConflict, getBudgetPlan, saveBudgetPlan } from '../budget-plan.mjs'
import { EarningsPlanConflict, getEarningsPlan, saveEarningsPlan } from '../earnings-plan.mjs'
import { createApiServer } from '../api.mjs'
import { connection } from '../chain/transactions.ts'

test('shared budget and earnings updates require a current administrator and the signed base revision', async (t) => {
  const folder = await mkdtemp(join(tmpdir(), 'kinrill-budget-test-'))
  const previousDatabase = process.env.KINRILL_APPROVAL_DB
  process.env.KINRILL_APPROVAL_DB = join(folder, 'family.sqlite')
  t.after(async () => {
    if (previousDatabase === undefined) delete process.env.KINRILL_APPROVAL_DB
    else process.env.KINRILL_APPROVAL_DB = previousDatabase
    await rm(folder, { recursive: true, force: true })
  })

  function createSigner() {
    const { privateKey, publicKey } = generateKeyPairSync('ed25519')
    return { privateKey, key: new PublicKey(publicKey.export({ format: 'der', type: 'spki' }).subarray(-32)) }
  }
  const owner = createSigner()
  const coAdmin = createSigner()
  const outsider = createSigner()
  const createKey = Keypair.generate().publicKey
  const [family, bump] = squads.getMultisigPda({ createKey })
  let administrators = [owner, coAdmin]
  t.mock.method(connection, 'getAccountInfo', async (address, commitment) => {
    assert.ok(address.equals(family))
    assert.equal(commitment, 'confirmed')
    const [data] = squads.accounts.Multisig.fromArgs({
      createKey, configAuthority: PublicKey.default, threshold: administrators.length, timeLock: 0, transactionIndex: 0,
      staleTransactionIndex: 0, rentCollector: owner.key, bump,
      members: administrators.map(({ key }) => ({ key, permissions: squads.types.Permissions.all() })),
    }).serialize()
    return { owner: squads.PROGRAM_ID, data }
  })

  const now = Math.floor(Date.now() / 1000)
  function update(signer, amount, revision, expires = now + 300) {
    const request = { family: family.toBase58(), wallet: signer.key.toBase58(), amount, revision: String(revision), expires: String(expires) }
    const message = ['Kinrill monthly budget v1', 'solana:devnet', ...Object.values(request)].join('\n')
    const signature = getBase58Decoder().decode(sign(null, Buffer.from(message), signer.privateKey))
    return { ...request, signature }
  }
  function earningsUpdate(signer, percent, revision, expires = now + 300) {
    const request = { family: family.toBase58(), wallet: signer.key.toBase58(), percent, revision: String(revision), expires: String(expires) }
    const message = ['Kinrill earnings split v1', 'solana:devnet', ...Object.values(request)].join('\n')
    return { ...request, signature: getBase58Decoder().decode(sign(null, Buffer.from(message), signer.privateKey)) }
  }

  const first = update(owner, '425500000', 0)
  assert.equal(getBudgetPlan(first.family), null)
  await assert.rejects(saveBudgetPlan({ ...first, amount: '425500001' }), /signature could not be verified/)
  await assert.rejects(saveBudgetPlan(update(outsider, '425500000', 0)), /requires a Kinrill administrator/)
  await assert.rejects(saveBudgetPlan(update(owner, '425500000', 0, now - 1)), /expired/)
  assert.deepEqual(await saveBudgetPlan(first), { amount: '425500000', revision: 1 })
  assert.deepEqual(await saveBudgetPlan(first), { amount: '425500000', revision: 1 })

  // The public budget plan is stored off-chain. Reading it must not require an RPC.
  const [route] = createApiServer(null, {}).listeners('request')
  const planResponse = {}
  await route({ method: 'GET', url: '/api/budget/plan?address=' + first.family }, {
    writeHead(status) { planResponse.status = status },
    end(data) { planResponse.data = JSON.parse(data) },
  })
  assert.deepEqual(planResponse, { status: 200, data: { plan: { amount: '425500000', revision: 1 } } })

  const concurrent = await Promise.allSettled([
    saveBudgetPlan(update(coAdmin, '500000000', 1)),
    saveBudgetPlan(update(owner, '600000000', 1)),
  ])
  const [committed] = concurrent.filter((result) => result.status === 'fulfilled')
  const [conflict] = concurrent.filter((result) => result.status === 'rejected')
  assert.equal(committed?.value.revision, 2)
  assert.ok(conflict?.reason instanceof BudgetPlanConflict)
  assert.deepEqual({ ...getBudgetPlan(first.family) }, committed.value)
  await assert.rejects(saveBudgetPlan(first), BudgetPlanConflict)

  const sharedSplit = earningsUpdate(owner, '60', 0)
  assert.deepEqual(getEarningsPlan(sharedSplit.family), { percent: null, revision: 0 })
  await assert.rejects(saveEarningsPlan({ ...sharedSplit, percent: '100' }), /signature could not be verified/)
  await assert.rejects(saveEarningsPlan(earningsUpdate(owner, '101', 0)), /invalid/)
  await assert.rejects(saveEarningsPlan(earningsUpdate(outsider, '60', 0)), /requires a Kinrill administrator/)
  assert.deepEqual(await saveEarningsPlan(sharedSplit), { percent: 60, revision: 1 })
  assert.deepEqual(await saveEarningsPlan(sharedSplit), { percent: 60, revision: 1 })
  assert.deepEqual({ ...getEarningsPlan(sharedSplit.family) }, { percent: 60, revision: 1 })
  const changed = await Promise.allSettled([
    saveEarningsPlan(earningsUpdate(coAdmin, '0', 1)), saveEarningsPlan(earningsUpdate(owner, '100', 1)),
  ])
  assert.equal(changed.filter((result) => result.status === 'fulfilled').length, 1)
  assert.ok(changed.find((result) => result.status === 'rejected')?.reason instanceof EarningsPlanConflict)
  assert.deepEqual(await saveEarningsPlan(earningsUpdate(coAdmin, 'none', 2)), { percent: null, revision: 3 })
  assert.deepEqual({ ...getEarningsPlan(sharedSplit.family) }, { percent: null, revision: 3 })

  administrators = [owner]
  await assert.rejects(saveBudgetPlan(update(coAdmin, '700000000', 2)), /requires a Kinrill administrator/)
  await assert.rejects(saveEarningsPlan(earningsUpdate(coAdmin, '50', 3)), /requires a Kinrill administrator/)
  assert.deepEqual({ ...getBudgetPlan(first.family) }, committed.value)
})
