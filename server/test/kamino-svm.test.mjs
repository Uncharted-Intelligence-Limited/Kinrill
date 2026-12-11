import assert from 'node:assert/strict'
import { createHash, generateKeyPairSync, randomUUID, sign } from 'node:crypto'
import { mkdtemp, readFile, rm, writeFile } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import test from 'node:test'
import { address, getBase58Decoder, getTransactionDecoder } from '@solana/kit'
import { AccountLayout, AccountState, NATIVE_MINT, TOKEN_PROGRAM_ID, getAssociatedTokenAddressSync } from '@solana/spl-token'
import { PublicKey, SystemProgram, VersionedTransaction } from '@solana/web3.js'
import * as squads from '@sqds/multisig'
import { USDC_MINT } from '../chain/types.ts'
import { startDevnetSimulation } from './support/devnet-svm.mjs'

const klendProgram = 'KLend2g3cP87fffoy8q1mQqGKjrxjC8boSyAYavgmjD'
const programs = [
  { programId: squads.PROGRAM_ID.toBase58(), path: process.env.KINRILL_SQUADS_PROGRAM },
  { programId: klendProgram, path: process.env.KINRILL_KAMINO_PROGRAM },
  { programId: 'FarmsPZpWu9i7Kky8tPN37rs2TpmMrAZrC7S7vJa91Hr', path: process.env.KINRILL_FARMS_PROGRAM },
]
const owner = new PublicKey(new Uint8Array(32).fill(1))
const member = new PublicKey(new Uint8Array(32).fill(6))
const merchant = new PublicKey(new Uint8Array(32).fill(3))
const familyKey = new PublicKey(new Uint8Array(32).fill(145))
const [family, familyBump] = squads.getMultisigPda({ createKey: familyKey })
const usdc = new PublicKey(USDC_MINT)
const all = (1n << 64n) - 1n
const walletFixturePath = process.env.KINRILL_WALLET_REVIEW_FIXTURE
const walletFixtureColumns = [
  'action', 'wallet', 'family', 'transaction', 'feeLamports', 'minContextSlot', 'lastValidBlockHeight', 'proposalIndex',
  'amount', 'vault', 'index', 'market', 'member', 'recipient', 'recipients', 'period', 'activeAllowance', 'withdrawalRate', 'toVault',
]

function putAccount(runtime, key, ownerProgram, data = Buffer.alloc(0), lamports) {
  runtime.setAccount({
    address: key.toBase58(), programAddress: ownerProgram.toBase58(), data, executable: false, space: BigInt(data.length),
    lamports: lamports ?? runtime.minimumBalanceForRentExemption(BigInt(data.length)),
  })
}

function collateralReceipt(runtime, prepared, describeActivity) {
  const wire = Buffer.from(prepared.transaction, 'base64')
  const message = VersionedTransaction.deserialize(wire).message
  const result = runtime.simulateTransaction(getTransactionDecoder().decode(wire))
  assert.equal(typeof result.err, 'undefined', result.meta().logs().join('\n'))
  const keys = message.staticAccountKeys
  const base58 = getBase58Decoder()
  function instruction(programIdIndex, indexes, bytes, stackHeight) {
    const programId = keys[programIdIndex]
    const accounts = Array.from(indexes, (index) => keys[index])
    const data = Buffer.from(bytes)
    if (programId.equals(TOKEN_PROGRAM_ID) && data[0] === 12 && data.length === 10) {
      const [source, mint, destination, authority] = accounts.map((key) => key.toBase58())
      return { programId, stackHeight, parsed: { type: 'transferChecked', info: { source, mint, destination, authority,
        tokenAmount: { amount: String(data.readBigUInt64LE(1)), decimals: data[9] } } } }
    }
    if (programId.equals(TOKEN_PROGRAM_ID) && data[0] === 3 && data.length === 9) {
      const [source, destination, authority] = accounts.map((key) => key.toBase58())
      return { programId, stackHeight, parsed: { type: 'transfer', info: { source, destination, authority, amount: String(data.readBigUInt64LE(1)) } } }
    }
    return { programId, stackHeight, accounts, data: base58.decode(data) }
  }
  return describeActivity({
    transaction: { message: { accountKeys: keys.map((pubkey) => ({ pubkey })), instructions: message.compiledInstructions.map((ix) =>
      instruction(ix.programIdIndex, ix.accountKeyIndexes, ix.data, 1)) } },
    meta: { err: null, innerInstructions: result.meta().innerInstructions().map((group, index) => ({ index,
      instructions: group.map((inner) => {
        const ix = inner.instruction()
        return instruction(ix.programIdIndex(), ix.accounts(), ix.data(), inner.stackHeight())
      }) })) },
  }, family)
}

function putUsdcAccount(runtime, key, ownerVault, balance) {
  const data = Buffer.alloc(AccountLayout.span)
  AccountLayout.encode({
    mint: usdc, owner: ownerVault, amount: balance, delegateOption: 0, delegate: PublicKey.default,
    state: AccountState.Initialized, isNativeOption: 0, isNative: 0n, delegatedAmount: 0n,
    closeAuthorityOption: 0, closeAuthority: PublicKey.default,
  }, data)
  putAccount(runtime, key, TOKEN_PROGRAM_ID, data)
}

test('deployed Kamino programs accept savings and credit operations through a Kinrill Squads vault', {
  skip: programs.every(({ path }) => path) ? false : 'Set the Squads, Kamino and Farms program dump paths.',
  timeout: 120_000,
}, async (t) => {
  const digests = await Promise.all(programs.map(async ({ programId, path }) =>
    `${programId} SHA-256 ${createHash('sha256').update(await readFile(path)).digest('hex')}`,
  ))
  for (const digest of digests) t.diagnostic(digest)
  const sim = await startDevnetSimulation(t, {
    programs, sourceUrl: process.env.KINRILL_DEVNET_RPC || 'https://api.devnet.solana.com', blockedProgramScans: [klendProgram],
  })
  const previousRpc = process.env.SOLANA_RPC_URL
  process.env.SOLANA_RPC_URL = sim.url
  t.after(() => {
    if (previousRpc === undefined) delete process.env.SOLANA_RPC_URL
    else process.env.SOLANA_RPC_URL = previousRpc
  })
  const [{ getFamily, prepareFamilyAction }, { getKaminoPositions }, { getUsdcAccount, getVault }, { describeActivity }] = await Promise.all([
    import('../family.mjs'), import('../kamino.mjs'), import('../chain/squads.ts'), import('../chain/activity.ts'),
  ])

  const spending = getVault(family, 'spending')
  const savings = getVault(family, 'savings')
  const credit = getVault(family, 'credit')
  const spendingUsdc = getUsdcAccount(spending)
  const savingsUsdc = getUsdcAccount(savings)
  const creditUsdc = getUsdcAccount(credit)
  const creditWsol = getAssociatedTokenAddressSync(NATIVE_MINT, credit, true)
  const [familyData] = squads.accounts.Multisig.fromArgs({
    createKey: familyKey, configAuthority: PublicKey.default, threshold: 1, timeLock: 0, transactionIndex: 0,
    staleTransactionIndex: 0, rentCollector: owner, bump: familyBump, members: [{ key: owner, permissions: squads.types.Permissions.all() }],
  }).serialize()
  assert.ok([owner, member, merchant].every((wallet) => PublicKey.isOnCurve(wallet.toBytes())))
  putAccount(sim.runtime, family, squads.PROGRAM_ID, familyData)
  for (const wallet of [owner, member, merchant, spending, savings, credit]) {
    putAccount(sim.runtime, wallet, SystemProgram.programId, undefined, 700_000_000n)
  }
  putUsdcAccount(sim.runtime, spendingUsdc, spending, 1_000_000n)
  putUsdcAccount(sim.runtime, getUsdcAccount(member), member, 500_000n)

  const account = (key) => sim.runtime.getAccount(address(key.toBase58()))
  const tokens = (key) => AccountLayout.decode(Buffer.from(account(key).data)).amount
  const positions = () => getKaminoPositions(family.toBase58())
  const action = { family: family.toBase58(), wallet: owner.toBase58() }
  const walletReviews = []
  t.diagnostic(`Devnet clock slot ${sim.slot}`)
  const initial = await positions()
  assert.deepEqual([initial.supplied, initial.collateral, initial.debt], ['0', '0', '0'])

  async function prepareReview(fields, activeAllowance) {
    const input = { ...action, ...fields }
    const prepared = await prepareFamilyAction(input)
    if (['redeem', 'release'].includes(input.operation) && input.amount !== String(all)) {
      assert.ok(Number(prepared.withdrawalRate) > 0, 'A partial withdrawal needs a collateral exchange rate for review.')
    } else {
      assert.equal(prepared.withdrawalRate, undefined)
    }
    if (walletFixturePath) {
      const reviewAction = input.operation ?? input.kind
      walletReviews.push({ ...prepared, ...input, action: reviewAction, market: input.operation ? initial.market : undefined, activeAllowance })
    }
    return prepared
  }

  let index = 0
  async function submitProposal(fields, description) {
    const proposal = await prepareReview(fields)
    assert.equal(proposal.cluster, 'solana:devnet')
    assert.equal(proposal.proposalIndex, String(++index))
    sim.adoptSimulation()
    const pending = (await getFamily(action.family)).proposals.find(({ index }) => index === proposal.proposalIndex)
    if (description) assert.ok(pending?.description.includes(description), pending?.description)
    assert.match(pending?.reviewHash ?? '', /^[a-f0-9]{64}$/, pending?.description)
    const execution = await prepareReview({ kind: 'execute', index: proposal.proposalIndex, reviewHash: pending.reviewHash })
    assert.equal(execution.reviewHash, pending.reviewHash)
    const receipt = ['collateralize', 'release'].includes(fields.operation) ? collateralReceipt(sim.runtime, execution, describeActivity) : undefined
    sim.adoptSimulation()
    return receipt
  }
  const execute = (operation, amount, description) => submitProposal({ kind: 'kamino', operation, amount: String(amount) }, description)

  await t.test('moves Spending funds into a new Savings token account without SOL in Spending', async () => {
    putAccount(sim.runtime, spending, SystemProgram.programId, undefined, 0n)
    assert.equal(account(savingsUsdc).exists, false)
    const fields = { kind: 'move', vault: 'spending', toVault: 'savings', amount: '1000000' }
    await assert.rejects(prepareFamilyAction({ ...action, ...fields, toVault: 'spending' }), /two different family vaults/)
    await assert.rejects(prepareFamilyAction({ ...action, ...fields, amount: '1000001' }), /source vault’s USDC balance/)
    await assert.rejects(prepareFamilyAction({ ...action, ...fields, wallet: member.toBase58() }), /administrator/)
    const proposed = await prepareReview(fields)
    assert.equal(proposed.proposalIndex, String(++index))
    sim.adoptSimulation()
    assert.equal(tokens(savingsUsdc), 0n)
    assert.equal(tokens(spendingUsdc), 1_000_000n)
    const pending = (await getFamily(action.family)).proposals.find(({ index }) => index === proposed.proposalIndex)
    assert.ok(pending?.description.includes('Transfer 1 USDC to Savings vault'), pending?.description)
    await prepareReview({ kind: 'execute', index: proposed.proposalIndex })
    sim.adoptSimulation()
    assert.equal(tokens(spendingUsdc), 0n)
    assert.equal(tokens(savingsUsdc), 1_000_000n)
    assert.equal(account(spending).lamports ?? 0n, 0n)
    putAccount(sim.runtime, spending, SystemProgram.programId, undefined, 700_000_000n)
  })

  await t.test('deposit and partial and full redemptions reconcile the Savings vault', async () => {
    const deposit = 250_000n
    await execute('supply', deposit, 'Supply 0.25 USDC to Kamino')
    // KLend floors minted shares before converting them back to the liquidity it debits.
    const deposited = 1_000_000n - tokens(savingsUsdc)
    assert.ok(deposited >= deposit - 2n && deposited <= deposit, `Unexpected vault debit ${deposited}`)
    const supplied = await positions()
    assert.ok(BigInt(supplied.supplied) >= deposited - 1n && BigInt(supplied.supplied) <= deposited,
      `Unexpected supplied amount ${supplied.supplied} after debiting ${deposited}`)
    assert.equal(supplied.debt, '0')

    await execute('redeem', 100_000n)
    const partial = await positions()
    const remaining = BigInt(partial.supplied)
    assert.ok(remaining >= 149_998n && remaining <= 150_002n)
    assert.ok(tokens(savingsUsdc) >= 849_998n && tokens(savingsUsdc) <= 850_002n)

    await execute('redeem', all, 'Redeem all USDC savings from Kamino')
    const redeemed = await positions()
    assert.equal(redeemed.supplied, '0')
    assert.ok(tokens(savingsUsdc) >= 999_998n)
  })

  await t.test('borrowed USDC funds a member payment before full repayment and collateral release', async () => {
    const collateral = 20_000_000n
    const borrow = 50_000n
    const startingSol = account(credit).lamports
    const posted = await execute('collateralize', collateral, 'Post 0.02 SOL as Kamino collateral')
    assert.equal(posted.title, 'Placed SOL as collateral')
    assert.equal(posted.asset, 'SOL')
    assert.ok(posted.amount >= -collateral && posted.amount <= -collateral + 2n)
    const secured = await positions()
    assert.ok(BigInt(secured.collateral) >= collateral - 2n, `Unexpected SOL collateral ${secured.collateral}`)
    assert.ok(secured.oraclePrices && BigInt(secured.maxBorrow ?? 0) >= borrow, 'Devnet market needs fresh prices and available borrowing capacity.')
    assert.ok(account(credit).lamports <= startingSol - collateral)

    await assert.rejects(prepareFamilyAction({ ...action, wallet: member.toBase58(), kind: 'kamino', operation: 'borrow',
      amount: String(borrow) }), /administrator/)
    await execute('borrow', borrow, 'Borrow 0.05 USDC from Kamino into Credit')
    const borrowed = await positions()
    const proceeds = tokens(creditUsdc)
    assert.ok(BigInt(borrowed.debt) >= borrow)
    assert.ok(proceeds > 0n && proceeds <= borrow)
    assert.equal(borrowed.supplied, '0')

    await submitProposal({ kind: 'move', vault: 'credit', amount: String(proceeds) })
    assert.equal(tokens(creditUsdc), 0n)
    assert.equal(tokens(getUsdcAccount(spending)), proceeds)
    const allowance = proceeds / 2n
    await prepareReview({ kind: 'limit', member: member.toBase58(), recipients: [merchant.toBase58()],
      period: 'Month', amount: String(allowance) })
    sim.adoptSimulation()
    index += 1

    const payment = { wallet: member.toBase58(), kind: 'pay', recipient: merchant.toBase58() }
    const beforePayment = await getFamily(action.family)
    const paid = await prepareReview({ ...payment, amount: String(allowance) }, beforePayment.limits[0].address)
    assert.equal(paid.feePayer, member.toBase58())
    assert.equal(paid.remainingAfter, '0')
    sim.adoptSimulation()
    assert.equal(tokens(getUsdcAccount(merchant)), allowance)
    const afterPayment = await getFamily(action.family)
    assert.equal(afterPayment.spending, proceeds - allowance)
    assert.equal(afterPayment.limits[0].remaining, 0n)
    await assert.rejects(prepareFamilyAction({ ...action, ...payment, amount: '1' }), /Devnet rejected.*spending limit/i)
    assert.equal(tokens(getUsdcAccount(merchant)), allowance)

    await submitProposal({ kind: 'move', vault: 'savings', toVault: 'credit', amount: '50000' }, 'Transfer 0.05 USDC to Credit vault')
    await prepareReview({ kind: 'fund', wallet: member.toBase58(), vault: 'credit', amount: '50000' })
    sim.adoptSimulation()
    assert.equal(tokens(creditUsdc), 100_000n)
    await execute('repay', all, 'Repay the full Kamino USDC debt from Credit')
    assert.equal((await positions()).debt, '0')
    assert.ok(tokens(creditUsdc) <= 100_000n - borrow)

    const solBeforeRelease = account(credit).lamports
    const ataRent = account(creditWsol).lamports
    const partialReceipt = await execute('release', 5_000_000n)
    const partial = await positions()
    const remaining = BigInt(partial.collateral)
    assert.ok(remaining >= 14_999_998n && remaining <= 15_000_002n)
    assert.ok(account(credit).lamports >= solBeforeRelease + ataRent + 4_999_998n)
    assert.deepEqual(partialReceipt, { title: 'Released SOL collateral', asset: 'SOL', amount: account(credit).lamports - solBeforeRelease - ataRent })
    assert.ok(!account(creditWsol).exists || account(creditWsol).lamports === 0n)

    const solBeforeFullRelease = account(credit).lamports
    const fullReceipt = await execute('release', all, 'Withdraw all SOL collateral from Kamino')
    const released = await positions()
    assert.equal(released.collateral, '0')
    assert.equal(released.debt, '0')
    assert.ok(account(credit).lamports >= solBeforeFullRelease + remaining - 2n)
    assert.equal(fullReceipt.title, 'Released SOL collateral')
    assert.equal(fullReceipt.asset, 'SOL')
    assert.ok(fullReceipt.amount >= remaining - 2n && fullReceipt.amount <= remaining + 2n)
    // Closing the full position can also return account rent to Credit.
    assert.ok(fullReceipt.amount <= account(credit).lamports - solBeforeFullRelease)
    assert.ok(!account(creditWsol).exists || account(creditWsol).lamports === 0n)
  })

  await t.test('liquid Savings and previously borrowed USDC fund the same signed family request', async (caseTest) => {
    const folder = await mkdtemp(join(tmpdir(), 'kinrill-credit-approval-'))
    const previousDatabase = process.env.KINRILL_APPROVAL_DB
    process.env.KINRILL_APPROVAL_DB = join(folder, 'requests.sqlite')
    caseTest.after(async () => {
      if (previousDatabase === undefined) delete process.env.KINRILL_APPROVAL_DB
      else process.env.KINRILL_APPROVAL_DB = previousDatabase
      await rm(folder, { recursive: true, force: true })
    })

    const { privateKey, publicKey } = generateKeyPairSync('ed25519')
    const requester = new PublicKey(publicKey.export({ format: 'der', type: 'spki' }).subarray(-32)).toBase58()
    const recipient = merchant.toBase58()
    const limitAmount = '1000'
    const spendingBeforeFunding = tokens(spendingUsdc)
    const paymentAmount = spendingBeforeFunding + 5_000n
    await prepareFamilyAction({ ...action, kind: 'limit', member: requester, recipients: [recipient], period: 'Month', amount: limitAmount })
    sim.adoptSimulation()
    index += 1

    const terms = { family: action.family, requester, recipient, amount: String(paymentAmount),
      expires: String(Math.floor(Date.now() / 1000) + 3600), nonce: randomUUID() }
    const message = ['Kinrill payment approval v1', 'solana:devnet', ...Object.values(terms)].join('\n')
    const signature = getBase58Decoder().decode(sign(null, Buffer.from(message), privateKey))
    const payment = { ...action, kind: 'directPay', recipient, amount: String(paymentAmount), approval: { ...terms, signature } }
    const savingsBeforeFunding = tokens(savingsUsdc)
    const transferAmount = 15_000n
    const receivedBefore = tokens(getUsdcAccount(merchant))
    await assert.rejects(prepareFamilyAction({ ...payment, amount: String(paymentAmount + 1n) }), /differs from the signed approval request/)

    const transfer = await prepareFamilyAction({ ...action, kind: 'move', vault: 'savings', toVault: 'spending', amount: String(transferAmount) })
    assert.equal(transfer.proposalIndex, String(++index))
    sim.adoptSimulation()
    assert.equal(tokens(spendingUsdc), spendingBeforeFunding)
    await prepareFamilyAction({ ...action, kind: 'execute', index: transfer.proposalIndex })
    sim.adoptSimulation()
    const spendingBeforePayment = spendingBeforeFunding + transferAmount
    assert.equal(tokens(savingsUsdc), savingsBeforeFunding - transferAmount)
    assert.equal(tokens(spendingUsdc), spendingBeforePayment)

    const proposed = await prepareFamilyAction(payment)
    assert.deepEqual(await prepareFamilyAction(payment), proposed)
    assert.equal(proposed.proposalIndex, String(++index))
    sim.adoptSimulation()
    assert.equal(tokens(getUsdcAccount(merchant)), receivedBefore)
    await prepareFamilyAction({ ...action, kind: 'execute', index: proposed.proposalIndex })
    sim.adoptSimulation()
    assert.equal(tokens(spendingUsdc), spendingBeforePayment - paymentAmount)
    assert.equal(tokens(getUsdcAccount(merchant)), receivedBefore + paymentAmount)
    const updated = await getFamily(action.family)
    assert.equal(updated.limits.find((limit) => limit.member === requester).remaining, BigInt(limitAmount))
  })

  await t.test('the administrator can settle four USDC balances atomically and return the vault’s remaining SOL', async () => {
    const fourth = new PublicKey(new Uint8Array(32).fill(4))
    putAccount(sim.runtime, fourth, SystemProgram.programId, undefined, 700_000_000n)
    const recipients = [owner, member, merchant, fourth]
    const balanceBefore = tokens(getUsdcAccount(spending))
    const amounts = [1234n, 2345n, 3456n, balanceBefore - 7035n]
    const payments = amounts.map((amount, position) => ({ amount: String(amount), recipient: recipients[position].toBase58() }))
    const settlement = { ...action, kind: 'settle', payments }
    await assert.rejects(prepareFamilyAction({ ...settlement, payments: [payments[0], payments[0]] }), /distinct recipient/)
    await assert.rejects(prepareFamilyAction({ ...settlement, payments: [...payments, payments[0]] }), /four settlement recipients/)
    const proposed = await prepareFamilyAction(settlement)
    assert.equal(proposed.proposalIndex, String(++index))
    sim.adoptSimulation()
    assert.equal(tokens(getUsdcAccount(spending)), balanceBefore)
    const pendingSettlement = (await getFamily(action.family)).proposals.find(({ index }) => index === proposed.proposalIndex)
    assert.deepEqual(pendingSettlement.description.split('\n').slice(1, 4), [
      `Transfer 0.001234 USDC to ${owner.toBase58()}`,
      `Transfer 0.002345 USDC to ${member.toBase58()}`,
      `Transfer 0.003456 USDC to ${merchant.toBase58()}`,
    ])
    assert.equal(pendingSettlement.description.split('\n').filter((line) => line.startsWith('Transfer ')).length, 4)
    const ataBalances = recipients.map((wallet) => tokens(getUsdcAccount(wallet)))
    await prepareFamilyAction({ ...action, kind: 'execute', index: proposed.proposalIndex })
    sim.adoptSimulation()
    recipients.forEach((wallet, position) => assert.equal(tokens(getUsdcAccount(wallet)), ataBalances[position] + amounts[position]))
    assert.equal(tokens(getUsdcAccount(spending)), 0n)

    const rentSol = account(spending).lamports
    const recipientSol = account(fourth).lamports
    const withdrawal = await prepareFamilyAction({ ...action, kind: 'withdrawSol', vault: 'spending',
      recipient: fourth.toBase58(), amount: String(rentSol) })
    assert.equal(withdrawal.proposalIndex, String(++index))
    sim.adoptSimulation()
    const pendingWithdrawal = (await getFamily(action.family)).proposals.find(({ index }) => index === withdrawal.proposalIndex)
    const expectedSol = `${rentSol / 1_000_000_000n}.${(rentSol % 1_000_000_000n).toString().padStart(9, '0')}`.replace(/\.?0+$/, '')
    assert.ok(pendingWithdrawal.description.includes(`Transfer ${expectedSol} SOL to ${fourth.toBase58()}`))
    await prepareFamilyAction({ ...action, kind: 'execute', index: withdrawal.proposalIndex })
    sim.adoptSimulation()
    assert.ok(!account(spending).exists || account(spending).lamports === 0n)
    assert.equal(account(fourth).lamports, recipientSol + rentSol)
  })

  if (walletFixturePath) {
    assert.equal(walletReviews.length, 25, 'The Android fixture requires every accepted transaction in the scenario.')
    const records = walletReviews.map((review) => walletFixtureColumns.map((key) => review[key] ?? '-').join('\t'))
    await writeFile(walletFixturePath, [`# Unsigned transactions accepted by the Devnet program simulations at slot ${sim.slot}.`,
      walletFixtureColumns.join('\t'), ...records, ''].join('\n'))
  }
})
