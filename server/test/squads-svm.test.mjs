import assert from 'node:assert/strict'
import { createHash, generateKeyPairSync, randomUUID, sign } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { mkdtemp, rm } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import test from 'node:test'
import { address, getBase58Decoder, getTransactionDecoder } from '@solana/kit'
import { AccountLayout, AccountState, createTransferCheckedInstruction, MintLayout, TOKEN_PROGRAM_ID } from '@solana/spl-token'
import { PublicKey, SystemProgram, TransactionMessage, VersionedTransaction } from '@solana/web3.js'
import * as squads from '@sqds/multisig'
import {
  addAdministrator, approveProposal, buildLimitChange, changeApprovalThreshold, declineProposal, executeVaultAction, getUsdcAccount, getVault,
  payWithAllowance, proposeVaultAction, readFamily, removeAdministrator, revokeLimits, usdcTransfer,
} from '../chain/squads.ts'
import { connection } from '../chain/transactions.ts'
import { USDC_DECIMALS, USDC_MINT } from '../chain/types.ts'
import { prepareFamilyAction } from '../family.mjs'
import { approvalStatus, declineApproval, findPaymentReceipt, publishApproval, readApprovalInbox, readApprovalNotifications, withdrawApproval } from '../approval.mjs'
import { describeActivity } from '../chain/activity.ts'

const programPath = process.env.KINRILL_SQUADS_PROGRAM
const program = squads.PROGRAM_ID
const usdc = new PublicKey(USDC_MINT)
const initialBalance = 1_500_000n
const periodAmount = 500_000n
const day = 86_400
const now = 1_800_000_000
const transactionDecoder = getTransactionDecoder()

// Public, on-curve test addresses. There are no wallet keys or generated signatures.
const fixtureKey = (...seeds) => {
  for (const seed of seeds) {
    const bytes = new Uint8Array(32).fill(seed)
    if (PublicKey.isOnCurve(bytes)) return new PublicKey(bytes)
  }
  throw new Error('No on-curve fixture address for these seeds.')
}

const owner = fixtureKey(1, 2, 3, 4, 5, 6, 7, 8, 9)
const member = fixtureKey(10, 11, 12, 13, 14, 15, 16, 17, 18)
const merchant = fixtureKey(20, 21, 22, 23, 24, 25, 26, 27, 28)
const other = fixtureKey(30, 31, 32, 33, 34, 35, 36, 37, 38)
const familyKey = new PublicKey(new Uint8Array(32).fill(55))
const limitKey = new PublicKey(new Uint8Array(32).fill(66))
const [family, familyBump] = squads.getMultisigPda({ createKey: familyKey })
const [limit] = squads.getSpendingLimitPda({ multisigPda: family, createKey: limitKey })
const vault = getVault(family, 'spending')
const vaultToken = getUsdcAccount(vault)
const merchantToken = getUsdcAccount(merchant)

function putAccount(runtime, key, ownerProgram, data = Buffer.alloc(0), funding) {
  runtime.setAccount({
    address: address(key.toBase58()), programAddress: address(ownerProgram.toBase58()), data,
    executable: false, space: BigInt(data.length),
    lamports: funding ?? runtime.minimumBalanceForRentExemption(BigInt(data.length)),
  })
}

function seedAllowance(runtime, {
  createKey = limitKey, remainingAmount = periodAmount, lastReset = now, period = squads.generated.Period.Day, holder = member,
  holders = [holder],
} = {}) {
  const [account, bump] = squads.getSpendingLimitPda({ multisigPda: family, createKey })
  const [data] = squads.accounts.SpendingLimit.fromArgs({
    multisig: family, createKey, vaultIndex: 0, mint: usdc, amount: periodAmount,
    remainingAmount, lastReset, period, bump, members: holders, destinations: [merchant],
  }).serialize()
  putAccount(runtime, account, program, data)
  return account
}

function seedFamily(runtime) {
  const [familyData] = squads.accounts.Multisig.fromArgs({
    createKey: familyKey, configAuthority: PublicKey.default, threshold: 1, timeLock: 0, transactionIndex: 0,
    staleTransactionIndex: 0, rentCollector: owner, bump: familyBump, members: [{ key: owner, permissions: squads.types.Permissions.all() }],
  }).serialize()
  putAccount(runtime, family, program, familyData)
  for (const wallet of [owner, member, merchant, other, vault]) putAccount(runtime, wallet, SystemProgram.programId, undefined, 250_000_000n)

  const mintData = Buffer.alloc(MintLayout.span)
  MintLayout.encode({
    mintAuthorityOption: 0, mintAuthority: PublicKey.default, supply: initialBalance,
    decimals: USDC_DECIMALS, isInitialized: true, freezeAuthorityOption: 0, freezeAuthority: PublicKey.default,
  }, mintData)
  putAccount(runtime, usdc, TOKEN_PROGRAM_ID, mintData)

  const source = Buffer.alloc(AccountLayout.span)
  AccountLayout.encode({
    mint: usdc, owner: vault, amount: initialBalance, delegateOption: 0, delegate: PublicKey.default,
    state: AccountState.Initialized, isNativeOption: 0, isNative: 0n, delegatedAmount: 0n,
    closeAuthorityOption: 0, closeAuthority: PublicKey.default,
  }, source)
  putAccount(runtime, vaultToken, TOKEN_PROGRAM_ID, source)
  seedAllowance(runtime)
}

function simulate(runtime, payer, instructions) {
  const compiled = new TransactionMessage({ payerKey: payer, recentBlockhash: runtime.latestBlockhash(), instructions }).compileToV0Message()
  const unsigned = new VersionedTransaction(compiled)
  assert.ok(unsigned.signatures.every((signature) => signature.every((byte) => byte === 0)))
  return runtime.simulateTransaction(transactionDecoder.decode(unsigned.serialize()))
}

function tokenAmount(account) {
  return AccountLayout.decode(Buffer.from(account.data)).amount
}

function remaining(account) {
  return BigInt(squads.accounts.SpendingLimit.deserialize(Buffer.from(account.data))[0].remainingAmount.toString())
}

function post(result, key) {
  return result.postAccounts().find(({ address: account }) => account === key.toBase58())
}

function persistFixtureState(runtime, result, ...accounts) {
  for (const key of accounts) {
    const next = post(result, key)
    assert.ok(next, `Simulation did not return fixture account ${key.toBase58()}`)
    runtime.setAccount(next)
  }
}

function accountInfo(runtime, key) {
  const current = runtime.getAccount(address(key.toBase58()))
  if (!current.exists) return null
  return { owner: new PublicKey(current.programAddress), data: Buffer.from(current.data),
    lamports: Number(current.lamports), executable: current.executable, rentEpoch: 0 }
}

function stubChainView(t, runtime) {
  t.mock.method(connection, 'getAccountInfo', async (key) => accountInfo(runtime, key))
  t.mock.method(connection, 'getLatestBlockhash', async () => ({ blockhash: runtime.latestBlockhash(), lastValidBlockHeight: 100 }))
}

test('deployed Squads V4 enforces family allowance rules in unsigned local simulations', {
  skip: programPath ? false : 'Set KINRILL_SQUADS_PROGRAM to a Devnet Squads V4 program dump.',
}, async (t) => {
  const { Clock, LiteSVM, FailedTransactionMetadata } = await import('litesvm')
  const binary = readFileSync(programPath)
  t.diagnostic(`Squads V4 SHA-256 ${createHash('sha256').update(binary).digest('hex')}`)
  const runtime = new LiteSVM().withSigverify(false)
  runtime.addProgram(address(program.toBase58()), binary)
  runtime.setClock(new Clock(0n, 0n, 0n, 0n, BigInt(now)))
  seedFamily(runtime)

  const payment = (amount, recipient = merchant, payer = member) =>
    payWithAllowance(payer, family, limit, recipient, amount).instructions
  const succeeds = (result) => {
    assert.ok(!(result instanceof FailedTransactionMetadata), result.meta().logs().join('\n'))
    return result
  }
  const fails = (result, error) => {
    assert.ok(result instanceof FailedTransactionMetadata, 'Expected Squads to reject the transaction')
    assert.match(result.meta().logs().join('\n'), error)
  }

  await t.test('an allowance holder pays without the administrator and the exact token and allowance debits reconcile', () => {
    const result = succeeds(simulate(runtime, member, payment(200_000n)))
    assert.equal(tokenAmount(post(result, vaultToken)), initialBalance - 200_000n)
    assert.equal(tokenAmount(post(result, merchantToken)), 200_000n)
    assert.equal(remaining(post(result, limit)), periodAmount - 200_000n)
    assert.equal(tokenAmount(runtime.getAccount(address(vaultToken.toBase58()))), initialBalance)
    assert.equal(runtime.getAccount(address(merchantToken.toBase58())).exists, false)
  })

  await t.test('one USDC base unit above the allowance is rejected by the deployed program', () => {
    fails(simulate(runtime, member, payment(periodAmount + 1n)), /SpendingLimitExceeded/)
  })

  await t.test('a wrong recipient and a wallet outside the allowance are rejected', () => {
    fails(simulate(runtime, member, payment(1n, other)), /InvalidDestination/)
    fails(simulate(runtime, other, payment(1n, merchant, other)), /Unauthorized/)
  })

  await t.test('the day limit resets strictly after its boundary, and one-time limits stay exhausted', () => {
    seedAllowance(runtime, { lastReset: now - day, remainingAmount: 0n })
    fails(simulate(runtime, member, payment(1n)), /SpendingLimitExceeded/)
    seedAllowance(runtime, { lastReset: now - day - 1, remainingAmount: 0n })
    const result = succeeds(simulate(runtime, member, payment(200_000n)))
    const [updated] = squads.accounts.SpendingLimit.deserialize(Buffer.from(post(result, limit).data))
    assert.equal(BigInt(updated.remainingAmount.toString()), 300_000n)
    assert.equal(Number(updated.lastReset.toString()), now - 1)
    seedAllowance(runtime, { lastReset: now - 2 * day, remainingAmount: 0n, period: squads.generated.Period.OneTime })
    fails(simulate(runtime, member, payment(1n)), /SpendingLimitExceeded/)
  })

  await t.test('the administrator revokes the allowance and the next payment instruction is rejected', async (caseTest) => {
    seedAllowance(runtime)
    stubChainView(caseTest, runtime)
    const revoke = await revokeLimits(owner, family, [limit])
    const result = succeeds(simulate(runtime, owner, revoke.instructions))
    const revoked = post(result, limit)
    assert.ok(!revoked || revoked.lamports === 0n, 'A successful revocation closes the allowance account')
    fails(simulate(runtime, owner, [...revoke.instructions, ...payment(1n)]), /AccountNotInitialized/)
    assert.equal(runtime.getAccount(address(limit.toBase58())).exists, true, 'Simulation leaves its original input unchanged')
  })

  await t.test('Kinrill can create a new allowance the member can immediately use', async (caseTest) => {
    stubChainView(caseTest, runtime)
    const plan = await buildLimitChange({
      payer: owner, multisigPda: family, member, destinations: [merchant], amount: 300_000n, period: 'Week',
    })
    const [config] = squads.generated.configTransactionCreateStruct.deserialize(plan.instructions[0].data)
    const [newLimit] = squads.getSpendingLimitPda({ multisigPda: family, createKey: config.args.actions[0].createKey })
    const result = succeeds(simulate(runtime, owner, plan.instructions))
    persistFixtureState(runtime, result, newLimit)
    const next = succeeds(simulate(runtime, member, payWithAllowance(member, family, newLimit, merchant, 100_000n).instructions))
    assert.equal(tokenAmount(post(next, merchantToken)), 100_000n)
    assert.equal(remaining(post(next, newLimit)), 200_000n)
  })

  await t.test('a newly added co-administrator must approve before Squads will execute the payment', async (caseTest) => {
    stubChainView(caseTest, runtime)
    const add = await addAdministrator(owner, family, other)
    const added = succeeds(simulate(runtime, owner, add.instructions))
    persistFixtureState(runtime, added, family)
    const [updated] = squads.accounts.Multisig.deserialize(Buffer.from(post(added, family).data))
    assert.equal(updated.threshold, 2)

    const proposed = await proposeVaultAction(owner, family, 'spending', usdcTransfer(vault, vault, merchant, 200_000n), 'Co-admin payment')
    const transactionIndex = proposed.transactionIndex
    const [proposal] = squads.getProposalPda({ multisigPda: family, transactionIndex })
    const [transaction] = squads.getTransactionPda({ multisigPda: family, index: transactionIndex })
    const created = succeeds(simulate(runtime, owner, proposed.plan.instructions))
    persistFixtureState(runtime, created, proposal, transaction, family)
    const args = { connection, multisigPda: family, transactionIndex, member: owner }
    const premature = await squads.instructions.vaultTransactionExecute(args)
    fails(simulate(runtime, owner, [premature.instruction]), /InvalidProposalStatus/)

    const second = await approveProposal(other, family, transactionIndex)
    const approved = succeeds(simulate(runtime, other, second.instructions))
    persistFixtureState(runtime, approved, proposal)
    const execute = await executeVaultAction(owner, family, transactionIndex, async () => {})
    const paid = succeeds(simulate(runtime, owner, execute.instructions))
    assert.equal(tokenAmount(post(paid, merchantToken)), 200_000n)
    assert.equal(tokenAmount(post(paid, vaultToken)), initialBalance - 200_000n)
  })

  await t.test('administrator changes require the old threshold and preserve approved vault transfers', async (caseTest) => {
    const joint = new LiteSVM().withSigverify(false)
    joint.addProgram(address(program.toBase58()), binary)
    joint.setClock(new Clock(0n, 0n, 0n, 0n, BigInt(now)))
    seedFamily(joint)
    stubChainView(caseTest, joint)
    let unavailableTransaction
    caseTest.mock.method(connection, 'getMultipleAccountsInfo', async (keys) => keys.map((key) =>
      unavailableTransaction?.equals(key) ? null : accountInfo(joint, key)))
    const displayedProposals = []
    const proposalDiscriminator = getBase58Decoder().decode(Uint8Array.from(squads.generated.proposalDiscriminator))
    caseTest.mock.method(connection, 'getProgramAccounts', async (_program, config) =>
      config.filters[0].memcmp.bytes === proposalDiscriminator ? displayedProposals.map((pubkey) => ({ pubkey, account: accountInfo(joint, pubkey) })) : [])

    const registerProposal = (plan, index) => {
      const [proposal] = squads.getProposalPda({ multisigPda: family, transactionIndex: index })
      const [transaction] = squads.getTransactionPda({ multisigPda: family, index })
      persistFixtureState(joint, succeeds(simulate(joint, owner, plan.instructions)), family, proposal, transaction)
      displayedProposals.push(proposal)
      return proposal
    }
    const approveAsOther = async (proposal, index) => {
      const second = await approveProposal(other, family, index)
      persistFixtureState(joint, succeeds(simulate(joint, other, second.instructions)), proposal)
    }

    await assert.rejects(removeAdministrator(owner, family, owner, 1, 1), /last one/)
    const add = await addAdministrator(owner, family, other)
    persistFixtureState(joint, succeeds(simulate(joint, owner, add.instructions)), family)
    await assert.rejects(changeApprovalThreshold(owner, family, 1, 2), /requirements changed/)
    const thresholdChange = await changeApprovalThreshold(owner, family, 2, 1)
    const thresholdIndex = thresholdChange.deferredIndex
    assert.equal(thresholdChange.instructions.length, 3)
    await approveAsOther(registerProposal(thresholdChange, thresholdIndex), thresholdIndex)

    const openPayment = await proposeVaultAction(owner, family, 'spending', usdcTransfer(vault, vault, merchant, 10_000n), 'Open payment')
    registerProposal(openPayment.plan, openPayment.transactionIndex)
    const verifiedPayment = (await readFamily(family)).proposals.find(({ index }) => index === String(openPayment.transactionIndex))
    assert.ok(verifiedPayment.description.includes(`Transfer 0.01 USDC to ${merchant.toBase58()}`))
    assert.match(verifiedPayment.reviewHash, /^[0-9a-f]{64}$/)
    await assert.rejects(approveProposal(other, family, openPayment.transactionIndex, 'f'.repeat(64)), /reviewed proposal could not be verified/)
    assert.equal(accountInfo(joint, merchantToken), null)

    unavailableTransaction = squads.getTransactionPda({ multisigPda: family, index: openPayment.transactionIndex })[0]
    const unavailable = (await readFamily(family)).proposals.find(({ index }) => index === String(openPayment.transactionIndex))
    assert.equal(unavailable.description, 'Proposal details are unavailable.')
    assert.equal(unavailable.reviewHash, undefined)
    assert.equal(unavailable.address, verifiedPayment.address)
    unavailableTransaction = undefined

    const grant = await buildLimitChange({ payer: owner, multisigPda: family, member, destinations: [merchant], amount: 750_000n, period: 'Week' })
    registerProposal(grant, grant.deferredIndex)
    const coAdminReview = (await readFamily(family)).proposals.find(({ index }) => index === String(grant.deferredIndex))
    assert.match(coAdminReview.reviewHash, /^[0-9a-f]{64}$/)
    for (const detail of ['0.75 USDC · Every 7 days', member.toBase58(), merchant.toBase58()]) assert.ok(coAdminReview.description.includes(detail))
    const reviewedVote = await approveProposal(other, family, openPayment.transactionIndex, verifiedPayment.reviewHash)
    succeeds(simulate(joint, other, reviewedVote.instructions))

    const missingDestination = getUsdcAccount(other)
    const plainTransfer = createTransferCheckedInstruction(vaultToken, usdc, missingDestination, vault, 17n, USDC_DECIMALS)
    const unverified = await proposeVaultAction(owner, family, 'spending', [plainTransfer], 'Transfer without recipient proof')
    registerProposal(unverified.plan, unverified.transactionIndex)
    const unresolvedPayment = (await readFamily(family)).proposals.find(({ index }) => index === String(unverified.transactionIndex))
    assert.ok(unresolvedPayment.description.includes(`Transfer 0.000017 USDC to token account ${missingDestination.toBase58()}`))
    const approvedPayment = await proposeVaultAction(owner, family, 'spending', usdcTransfer(vault, vault, merchant, 20_000n), 'Approved payment')
    await approveAsOther(registerProposal(approvedPayment.plan, approvedPayment.transactionIndex), approvedPayment.transactionIndex)

    await assert.rejects(removeAdministrator(owner, family, other, 2, 2), /requirements changed/)
    const removal = await removeAdministrator(owner, family, other, 2, 1)
    const removalIndex = removal.deferredIndex
    const removalProposal = registerProposal(removal, removalIndex)
    assert.equal((await readFamily(family)).threshold, 2)
    await assert.rejects(executeVaultAction(owner, family, removalIndex, async () => {}), /has not been approved/)
    await approveAsOther(removalProposal, removalIndex)
    const executeRemoval = await executeVaultAction(owner, family, removalIndex, async () => {})
    persistFixtureState(joint, succeeds(simulate(joint, owner, executeRemoval.instructions)), family, removalProposal)

    const updated = await readFamily(family)
    assert.equal(updated.threshold, 1)
    assert.deepEqual(updated.administrators, [owner.toBase58()])
    assert.deepEqual(updated.proposals.map(({ index }) => index), [String(approvedPayment.transactionIndex)])
    assert.ok(updated.proposals[0].description.includes(`Transfer 0.02 USDC to ${merchant.toBase58()}`))
    await assert.rejects(approveProposal(other, family, openPayment.transactionIndex), /requires a Kinrill administrator/)
    const stillExecutable = await executeVaultAction(owner, family, approvedPayment.transactionIndex, async () => {})
    const paid = succeeds(simulate(joint, owner, stillExecutable.instructions))
    assert.equal(tokenAmount(post(paid, merchantToken)), 20_000n)
  })

  await t.test('the payment endpoint returns unsigned valid payments and surfaces actual Squads simulation errors', async (caseTest) => {
    const runtime = new LiteSVM().withSigverify(false)
    runtime.addProgram(address(program.toBase58()), binary)
    runtime.setClock(new Clock(0n, 0n, 0n, 0n, BigInt(now)))
    seedFamily(runtime)
    stubChainView(caseTest, runtime)
    const limitDiscriminator = getBase58Decoder().decode(Uint8Array.from(squads.generated.spendingLimitDiscriminator))
    const proposalDiscriminator = getBase58Decoder().decode(Uint8Array.from(squads.generated.proposalDiscriminator))
    const accounts = [limit]
    const proposalAccounts = []
    caseTest.mock.method(connection, 'getProgramAccounts', async (_program, config) => {
      const discriminator = config.filters[0].memcmp.bytes
      const keys = discriminator === limitDiscriminator ? accounts : discriminator === proposalDiscriminator ? proposalAccounts : []
      return keys.map((pubkey) => ({ pubkey, account: accountInfo(runtime, pubkey) }))
    })
    let finalizedHeight = 1
    const finalizedSlot = () => finalizedHeight + 20
    caseTest.mock.method(connection, 'getMultipleAccountsInfo', async (keys, config) => {
      if (typeof config === 'object' && config.minContextSlot !== undefined) {
        assert.deepEqual(config, { commitment: 'finalized', minContextSlot: finalizedSlot() })
      }
      return keys.map((key) => accountInfo(runtime, key))
    })
    caseTest.mock.method(connection, 'getGenesisHash', async () => 'EtWTRABZaYq6iMfeYKouRu166VU2xqa1wcaWoxPkrZBG')
    let blockhashValidityHeight = 100
    caseTest.mock.method(connection, 'getLatestBlockhashAndContext', async () => ({
      context: { slot: 0 }, value: { blockhash: runtime.latestBlockhash(), lastValidBlockHeight: blockhashValidityHeight },
    }))
    caseTest.mock.method(connection, 'getFeeForMessage', async () => ({ value: 5000 }))
    const rpcSimulate = caseTest.mock.method(connection, 'simulateTransaction', async (unsigned, options) => {
      assert.equal(options.sigVerify, false)
      assert.ok(unsigned.signatures.every((signature) => signature.every((byte) => byte === 0)))
      const result = runtime.simulateTransaction(transactionDecoder.decode(unsigned.serialize()))
      const logs = result.meta().logs()
      if (result instanceof FailedTransactionMetadata) return { value: { err: String(result.err()), logs } }
      const keys = unsigned.message.staticAccountKeys
      const preBalances = keys.map((key) => Number(runtime.getAccount(address(key.toBase58())).lamports ?? 0n))
      const postBalances = keys.map((key, index) => Number(post(result, key)?.lamports ?? preBalances[index]))
      return { value: { err: null, logs, preBalances, postBalances } }
    })
    const request = { kind: 'pay', family: family.toBase58(), wallet: member.toBase58(), recipient: merchant.toBase58() }
    const prepared = await prepareFamilyAction({ ...request, amount: '200000' })
    const transaction = VersionedTransaction.deserialize(Buffer.from(prepared.transaction, 'base64'))
    assert.ok(transaction.signatures.every((signature) => signature.every((byte) => byte === 0)))
    assert.equal(prepared.remainingAfter, '300000')
    const paid = succeeds(runtime.simulateTransaction(transactionDecoder.decode(transaction.serialize())))
    const tokenAccountRent = post(paid, merchantToken).lamports
    assert.equal(prepared.feeLamports, '5000')
    assert.equal(tokenAccountRent, runtime.minimumBalanceForRentExemption(BigInt(AccountLayout.span)))
    assert.equal(prepared.feePayerLamportChange, String(-5_000n - tokenAccountRent))
    const keys = transaction.message.staticAccountKeys
    const parsed = {
      transaction: { message: { accountKeys: keys.map((pubkey) => ({ pubkey })),
        instructions: transaction.message.compiledInstructions.map((ix) => ({
          programId: keys[ix.programIdIndex], accounts: ix.accountKeyIndexes.map((index) => keys[index]), data: getBase58Decoder().decode(ix.data),
        })) } },
      meta: {
        err: null,
        innerInstructions: paid.meta().innerInstructions().map((group, index) => ({ index, instructions: group.flatMap((entry) => {
          const ix = entry.instruction()
          const data = Buffer.from(ix.data())
          if (!keys[ix.programIdIndex()].equals(TOKEN_PROGRAM_ID) || data[0] !== 12 || data.length !== 10) return []
          const [source, mint, destination, authority] = [...ix.accounts()].map((accountIndex) => keys[accountIndex].toBase58())
          return [{ programId: TOKEN_PROGRAM_ID, parsed: { type: 'transferChecked', info: {
            source, mint, destination, authority, tokenAmount: { amount: String(data.readBigUInt64LE(1)) },
          } } }]
        }) })),
        preTokenBalances: [{ accountIndex: keys.findIndex((key) => key.equals(vaultToken)), mint: USDC_MINT,
          uiTokenAmount: { amount: String(initialBalance) } }],
        postTokenBalances: [{ accountIndex: keys.findIndex((key) => key.equals(vaultToken)), mint: USDC_MINT,
          uiTokenAmount: { amount: String(tokenAmount(post(paid, vaultToken))) } }],
      },
    }
    assert.deepEqual(describeActivity(parsed, family), { title: 'Allowance payment', amount: -200_000n,
      member: member.toBase58(), allowance: limit.toBase58(), recipient: merchant.toBase58() })
    await assert.rejects(prepareFamilyAction({ ...request, amount: '500001' }), /Devnet rejected.*spending limit/i)
    await assert.rejects(prepareFamilyAction({ ...request, recipient: other.toBase58(), amount: '1' }),
      /Devnet rejected.*destination/i)
    assert.equal(rpcSimulate.mock.callCount(), 3)

    await caseTest.test('an allowance edit is bound to its original account and member', async () => {
      const change = { kind: 'limit', family: family.toBase58(), wallet: owner.toBase58(), member: member.toBase58(),
        recipients: [merchant.toBase58()], period: 'Week', amount: '400000', limit: limit.toBase58() }
      await assert.rejects(prepareFamilyAction({ ...change, limit: other.toBase58() }), /allowance changed/)
      await assert.rejects(prepareFamilyAction({ ...change, member: other.toBase58() }), /allowance changed/)
      assert.equal(rpcSimulate.mock.callCount(), 3)
      const replacement = await prepareFamilyAction(change)
      const tx = VersionedTransaction.deserialize(Buffer.from(replacement.transaction, 'base64'))
      const plan = TransactionMessage.decompile(tx.message)
      const [config] = squads.generated.configTransactionCreateStruct.deserialize(plan.instructions[0].data)
      assert.equal(config.args.actions[1].spendingLimit.toBase58(), limit.toBase58())
      const [newLimit] = squads.getSpendingLimitPda({ multisigPda: family, createKey: config.args.actions[0].createKey })
      const result = succeeds(simulate(runtime, owner, plan.instructions))
      assert.ok(!post(result, limit) || post(result, limit).lamports === 0n)
      assert.equal(remaining(post(result, newLimit)), 400_000n)
    })

    await caseTest.test('uses one eligible allowance that can cover the complete payment', async (paymentTest) => {
      seedAllowance(runtime, { remainingAmount: 100_000n })
      const alternate = seedAllowance(runtime, { createKey: new PublicKey(new Uint8Array(32).fill(67)), remainingAmount: 300_000n })
      accounts.push(alternate)
      paymentTest.after(() => {
        accounts.pop()
        seedAllowance(runtime)
      })
      const prepared = await prepareFamilyAction({ ...request, amount: '200000' })
      const tx = VersionedTransaction.deserialize(Buffer.from(prepared.transaction, 'base64'))
      const plan = TransactionMessage.decompile(tx.message)
      assert.equal(plan.instructions.at(-1).keys[2].pubkey.toBase58(), alternate.toBase58())
      assert.equal(prepared.remainingAfter, '100000')
      const result = succeeds(simulate(runtime, member, plan.instructions))
      assert.equal(remaining(post(result, alternate)), 100_000n)
      assert.equal(remaining(runtime.getAccount(address(limit.toBase58()))), 100_000n)
      await assert.rejects(prepareFamilyAction({ ...request, amount: '350000' }), /Devnet rejected.*spending limit/i)
    })

    await caseTest.test('revokes the reviewed wallet allowances in a single Squads execution', async (revokeTest) => {
      const alternateKey = new PublicKey(new Uint8Array(32).fill(68))
      const alternate = seedAllowance(runtime, { createKey: alternateKey })
      const unrelated = seedAllowance(runtime, { createKey: new PublicKey(new Uint8Array(32).fill(69)), holder: other })
      accounts.push(alternate, unrelated)
      revokeTest.after(() => { accounts.splice(1) })
      const selected = [limit, alternate].map((key) => key.toBase58())
      const request = { kind: 'revoke', family: family.toBase58(), wallet: owner.toBase58(), member: member.toBase58(), limits: selected }
      await assert.rejects(prepareFamilyAction({ ...request, kind: 'limit', limits: undefined,
        recipients: [merchant.toBase58()], period: 'Week', amount: '400000' }), /specific allowance you want to edit/)
      await assert.rejects(prepareFamilyAction({ ...request, limits: [selected[0], unrelated.toBase58()] }), /allowances changed/)
      seedAllowance(runtime, { createKey: alternateKey, holders: [member, other] })
      await assert.rejects(prepareFamilyAction(request), /Review shared allowances individually/)
      seedAllowance(runtime, { createKey: alternateKey })

      const prepared = await prepareFamilyAction(request)
      const tx = VersionedTransaction.deserialize(Buffer.from(prepared.transaction, 'base64'))
      const plan = TransactionMessage.decompile(tx.message)
      const [config] = squads.generated.configTransactionCreateStruct.deserialize(plan.instructions[0].data)
      assert.deepEqual(config.args.actions.map(({ __kind, spendingLimit }) => [__kind, spendingLimit.toBase58()]),
        selected.map((address) => ['RemoveSpendingLimit', address]))
      const result = succeeds(simulate(runtime, owner, plan.instructions))
      for (const account of [limit, alternate]) assert.equal(post(result, account)?.lamports ?? 0n, 0n)
      assert.ok(!tx.message.staticAccountKeys.some((key) => key.equals(unrelated)))

      const originalFamily = runtime.getAccount(address(family.toBase58()))
      revokeTest.after(() => runtime.setAccount(originalFamily))
      const addCoAdmin = await addAdministrator(owner, family, other)
      persistFixtureState(runtime, succeeds(simulate(runtime, owner, addCoAdmin.instructions)), family)
      const deferred = await prepareFamilyAction(request)
      const index = BigInt(deferred.proposalIndex)
      const [proposal] = squads.getProposalPda({ multisigPda: family, transactionIndex: index })
      const [configuration] = squads.getTransactionPda({ multisigPda: family, index })
      revokeTest.after(() => {
        for (const account of [proposal, configuration]) putAccount(runtime, account, program, Buffer.alloc(0), 0n)
      })
      const proposalMessage = VersionedTransaction.deserialize(Buffer.from(deferred.transaction, 'base64')).message
      const creation = succeeds(simulate(runtime, owner, TransactionMessage.decompile(proposalMessage).instructions))
      persistFixtureState(runtime, creation, family, proposal, configuration)
      for (const account of [limit, alternate]) assert.equal(remaining(runtime.getAccount(address(account.toBase58()))), periodAmount)
      await assert.rejects(executeVaultAction(owner, family, index, async () => {}), /required administrators/)
      const second = await approveProposal(other, family, index)
      persistFixtureState(runtime, succeeds(simulate(runtime, other, second.instructions)), proposal)
      const execution = await executeVaultAction(owner, family, index, async () => {})
      const revoked = succeeds(simulate(runtime, owner, execution.instructions))
      for (const account of [limit, alternate]) assert.equal(post(revoked, account)?.lamports ?? 0n, 0n)
    })

    await caseTest.test('checks finalized status for the exact signed request through proposal execution', async (requestTest) => {
      const folder = await mkdtemp(join(tmpdir(), 'kinrill-tracked-payment-'))
      const previousDatabase = process.env.KINRILL_APPROVAL_DB
      process.env.KINRILL_APPROVAL_DB = join(folder, 'requests.sqlite')
      requestTest.after(async () => {
        if (previousDatabase === undefined) delete process.env.KINRILL_APPROVAL_DB
        else process.env.KINRILL_APPROVAL_DB = previousDatabase
        await rm(folder, { recursive: true, force: true })
      })
      requestTest.mock.method(connection, 'getEpochInfo', async (commitment) => {
        assert.equal(commitment, 'finalized')
        return { blockHeight: finalizedHeight, absoluteSlot: finalizedSlot() }
      })
      const { privateKey, publicKey } = generateKeyPairSync('ed25519')
      const holder = new PublicKey(publicKey.export({ format: 'der', type: 'spki' }).subarray(-32))
      const inboxKeys = generateKeyPairSync('ed25519')
      const inboxAdmin = new PublicKey(inboxKeys.publicKey.export({ format: 'der', type: 'spki' }).subarray(-32))
      putAccount(runtime, inboxAdmin, SystemProgram.programId, undefined, 250_000_000n)
      seedAllowance(runtime, { holder })
      const [joint] = squads.accounts.Multisig.fromArgs({
        createKey: familyKey, configAuthority: PublicKey.default, threshold: 2, timeLock: 0, transactionIndex: 0,
        staleTransactionIndex: 0, rentCollector: owner, bump: familyBump,
        members: [owner, other, inboxAdmin].sort((left, right) => left.toBuffer().compare(right.toBuffer()))
          .map((key) => ({ key, permissions: squads.types.Permissions.all() })),
      }).serialize()
      putAccount(runtime, family, program, joint)
      const request = {
        family: family.toBase58(), requester: holder.toBase58(), recipient: merchant.toBase58(), amount: '600000',
        expires: String(Math.floor(Date.now() / 1000) + 3600),
      }
      function signedRequest(label = 'Kinrill payment approval v2') {
        const terms = { ...request, nonce: randomUUID() }
        const creditRequested = label.endsWith('v4')
        const consent = creditRequested ? ['Share this request with current family administrators.',
          'Ask the family to consider borrowing USDC to fund this payment.'] : []
        const message = [label, 'solana:devnet', ...Object.values(terms), ...consent].join('\n')
        return { ...terms, signature: getBase58Decoder().decode(sign(null, Buffer.from(message), privateKey)),
          ...(creditRequested ? { creditRequested: true } : {}) }
      }
      function signedInbox(wallet, key, expiry = Math.floor(Date.now() / 1000) + 3_600, notificationsOnly = false) {
        const access = { family: request.family, wallet: wallet.toBase58(), expires: String(expiry) }
        const label = notificationsOnly ? 'Kinrill payment request alerts v1' : 'Kinrill family inbox access v1'
        const scope = notificationsOnly ? 'Read pending payment request identifiers only.' : 'Read family payment requests only.'
        const message = [label, 'solana:devnet', ...Object.values(access), scope].join('\n')
        return { ...access, signature: getBase58Decoder().decode(sign(null, Buffer.from(message), key)) }
      }
      function withdrawal(approval) {
        const id = createHash('sha256').update(['FamilyVault payment approval v1', 'solana:devnet', approval.family,
          approval.requester, approval.recipient, approval.amount, approval.expires, approval.nonce].join('\n')).digest('hex')
        const message = ['Kinrill withdraw payment request v1', 'solana:devnet', approval.family, approval.requester,
          approval.recipient, approval.amount, id].join('\n')
        return { approval, signature: getBase58Decoder().decode(sign(null, Buffer.from(message), privateKey)) }
      }
      function decline(approval, id) {
        const wallet = inboxAdmin.toBase58()
        const message = ['Kinrill decline payment request v1', 'solana:devnet', approval.family, wallet, approval.requester,
          approval.recipient, approval.amount, id].join('\n')
        return { approval, wallet, signature: getBase58Decoder().decode(sign(null, Buffer.from(message), inboxKeys.privateKey)) }
      }
      const payment = { kind: 'directPay', wallet: owner.toBase58(), family: request.family, recipient: request.recipient, amount: request.amount }
      const first = signedRequest('Kinrill payment approval v4')
      const second = signedRequest()
      const legacy = signedRequest('Kinrill payment approval v1')
      const unproven = signedRequest()
      const inboxAccess = signedInbox(inboxAdmin, inboxKeys.privateKey)
      const alertAccess = signedInbox(inboxAdmin, inboxKeys.privateKey, Math.floor(Date.now() / 1000) + 7 * 86_400, true)
      const published = await publishApproval(first)
      assert.deepEqual(await publishApproval(first), published)
      await assert.rejects(publishApproval({ ...second, sharedWithAdmins: true }), /did not authorize delivery/)
      await assert.rejects(readApprovalInbox(signedInbox(holder, privateKey)), /requires a Kinrill administrator/)
      await assert.rejects(readApprovalInbox({ ...inboxAccess, family: other.toBase58() }), /signature could not be verified/)
      await assert.rejects(readApprovalInbox(signedInbox(inboxAdmin, inboxKeys.privateKey, Math.floor(Date.now() / 1000) - 1)), /expired/)
      assert.deepEqual((await readApprovalInbox(inboxAccess)).requests, [
        { id: published.id, approval: { ...first, receiptAttribution: true, sharedWithAdmins: true } },
      ])
      assert.deepEqual(await readApprovalNotifications(alertAccess), {
        family: request.family, wallet: inboxAdmin.toBase58(), requestIds: [published.id],
      })
      await assert.rejects(readApprovalNotifications(inboxAccess), /signature could not be verified/)
      await assert.rejects(readApprovalInbox(signedInbox(inboxAdmin, inboxKeys.privateKey, Math.floor(Date.now() / 1000) + 300, true)),
        /signature could not be verified/)
      assert.deepEqual(await approvalStatus(first), { status: 'waiting' })
      const withdrawn = signedRequest('Kinrill payment approval v4')
      const withdrawnId = (await publishApproval(withdrawn)).id
      assert.deepEqual((await readApprovalNotifications(alertAccess)).requestIds.sort(), [published.id, withdrawnId].sort())
      assert.deepEqual(await withdrawApproval(withdrawal(withdrawn)), { id: withdrawnId, status: 'withdrawn' })
      assert.deepEqual((await readApprovalNotifications(alertAccess)).requestIds, [published.id])
      await assert.rejects(publishApproval(withdrawn), /member withdrew/)
      await assert.rejects(prepareFamilyAction({ ...payment, approval: withdrawn }), /member withdrew/)
      const declined = signedRequest('Kinrill payment approval v4')
      const declinedId = (await publishApproval(declined)).id
      assert.deepEqual(await declineApproval(decline(declined, declinedId)), { id: declinedId, status: 'declined' })
      assert.deepEqual(await approvalStatus(declined), { status: 'declined' })
      assert.deepEqual((await readApprovalNotifications(alertAccess)).requestIds, [published.id])
      await assert.rejects(prepareFamilyAction({ ...payment, approval: declined }), /administrator declined/)
      const proposed = await prepareFamilyAction({ ...payment, approval: first, trackApproval: true })
      await assert.rejects(declineApproval(decline(first, published.id)), /after that transaction expires/)
      const competing = await prepareFamilyAction({ ...payment, approval: second, trackApproval: true })
      const older = await prepareFamilyAction({ ...payment, approval: legacy })
      await prepareFamilyAction({ ...payment, approval: unproven, trackApproval: true })
      const withdrawAfterExpiry = signedRequest()
      const withdrawable = await prepareFamilyAction({ ...payment, approval: withdrawAfterExpiry, trackApproval: true })
      assert.deepEqual(findPaymentReceipt(proposed.trackedRequestId, request.family), {
        requester: request.requester, recipient: request.recipient, amount: request.amount, proposalIndex: proposed.proposalIndex,
      })
      assert.equal(older.trackedRequestId, undefined)
      assert.deepEqual(await approvalStatus(legacy), { status: 'unavailable' })
      assert.equal(proposed.proposalIndex, competing.proposalIndex)
      assert.notEqual(proposed.trackedRequestId, competing.trackedRequestId)
      assert.deepEqual(await approvalStatus(first), { status: 'waiting' })
      assert.equal((await readApprovalInbox(inboxAccess)).requests.length, 1)
      const takeover = { ...payment, wallet: other.toBase58(), approval: first }
      finalizedHeight = 100
      await assert.rejects(prepareFamilyAction(takeover), /already prepared/)
      await assert.rejects(withdrawApproval(withdrawal(withdrawAfterExpiry)), /after that transaction expires/)
      finalizedHeight = 101
      blockhashValidityHeight = 200
      runtime.expireBlockhash()
      assert.deepEqual(await withdrawApproval(withdrawal(withdrawAfterExpiry)), { id: withdrawable.trackedRequestId, status: 'withdrawn' })
      assert.equal(findPaymentReceipt(withdrawable.trackedRequestId, request.family), null)
      const handedOff = await prepareFamilyAction(takeover)
      assert.equal(handedOff.feePayer, other.toBase58())
      assert.equal(handedOff.proposalIndex, proposed.proposalIndex)
      assert.equal(handedOff.trackedRequestId, proposed.trackedRequestId)
      assert.notEqual(handedOff.blockhash, proposed.blockhash)
      assert.equal(handedOff.lastValidBlockHeight, 200)
      await assert.rejects(prepareFamilyAction({ ...payment, approval: first }), /already prepared/)
      const index = BigInt(handedOff.proposalIndex)
      const [transactionAddress] = squads.getTransactionPda({ multisigPda: family, index })
      const [proposalAddress] = squads.getProposalPda({ multisigPda: family, transactionIndex: index })
      const unsigned = (prepared) => transactionDecoder.decode(Buffer.from(prepared.transaction, 'base64'))
      assert.ok(runtime.simulateTransaction(unsigned(proposed)) instanceof FailedTransactionMetadata)
      const created = succeeds(runtime.simulateTransaction(unsigned(handedOff)))
      persistFixtureState(runtime, created, family, transactionAddress, proposalAddress)
      proposalAccounts.push(proposalAddress)
      assert.deepEqual(await approvalStatus(first), { status: 'voting', proposal: proposalAddress.toBase58() })
      assert.deepEqual((await readApprovalInbox(inboxAccess)).requests, [])
      assert.deepEqual((await readApprovalNotifications(alertAccess)).requestIds, [])
      assert.deepEqual(await approvalStatus(second), { status: 'unavailable' })
      await assert.rejects(approvalStatus({ ...first, amount: '600001' }), /signature could not be verified/)
      const renewedCompeting = await prepareFamilyAction({ ...payment, approval: second })
      assert.equal(renewedCompeting.proposalIndex, String(index + 1n))
      assert.equal(renewedCompeting.trackedRequestId, competing.trackedRequestId)
      finalizedHeight = 201
      await assert.rejects(withdrawApproval(withdrawal(first)), /Could not rule out an earlier payment proposal/)
      const rejection = await declineProposal(inboxAdmin, family, index, 'reject')
      persistFixtureState(runtime, succeeds(simulate(runtime, inboxAdmin, rejection.instructions)), proposalAddress)
      const awaitingVote = (await readFamily(family)).proposals.find(({ index: current }) => current === String(index))
      assert.equal(awaitingVote.status, 'Active')
      assert.deepEqual(awaitingVote.approved, [other.toBase58()])
      assert.deepEqual(awaitingVote.rejected, [inboxAdmin.toBase58()])
      const vote = await approveProposal(owner, family, index)
      persistFixtureState(runtime, succeeds(simulate(runtime, owner, vote.instructions)), proposalAddress)
      assert.deepEqual(await approvalStatus(first), { status: 'approved', proposal: proposalAddress.toBase58() })
      const execution = await executeVaultAction(owner, family, index, async () => {})
      const result = succeeds(simulate(runtime, owner, execution.instructions))
      assert.equal(tokenAmount(post(result, merchantToken)), 600_000n)
      assert.equal(tokenAmount(post(result, vaultToken)), initialBalance - 600_000n)
      persistFixtureState(runtime, result, proposalAddress)
      const expected = { status: 'paid', proposal: proposalAddress.toBase58() }
      assert.deepEqual(await approvalStatus(first), expected)
      putAccount(runtime, proposalAddress, program, Buffer.alloc(0), 0n)
      putAccount(runtime, transactionAddress, program, Buffer.alloc(0), 0n)
      assert.deepEqual(await approvalStatus(first), expected)
      await assert.rejects(prepareFamilyAction({ ...takeover, approval: unproven }), /Could not rule out an earlier payment/)
      await assert.rejects(prepareFamilyAction(takeover), /recorded proposal outcome/)
      assert.deepEqual(await approvalStatus(second), { status: 'waiting' })
    })
  })
})
