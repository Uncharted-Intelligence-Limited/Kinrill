import assert from 'node:assert/strict'
import test from 'node:test'
import { mkdtemp, rm } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { getBase58Decoder } from '@solana/kit'
import * as squads from '@sqds/multisig'
import { NATIVE_MINT, TOKEN_PROGRAM_ID, getAssociatedTokenAddressSync } from '@solana/spl-token'
import { PublicKey, SolanaJSONRPCError, SystemProgram } from '@solana/web3.js'
import { describeActivity, loadActivity } from '../chain/activity.ts'
import { reservePayment } from '../approval.mjs'
import { getUsdcAccount, getVault, payWithAllowance } from '../chain/squads.ts'
import { connection } from '../chain/transactions.ts'
import { MEMO_PROGRAM, USDC_DECIMALS, USDC_MINT } from '../chain/types.ts'
import { withTransactionIdentity } from './support/parsed-transaction.mjs'

const publicKey = (byte) => new PublicKey(new Uint8Array(32).fill(byte))
const family = publicKey(1)
const spending = getUsdcAccount(getVault(family, 'spending'))
const spendingVault = getVault(family, 'spending')
const savings = getUsdcAccount(getVault(family, 'savings'))
const creditVault = getVault(family, 'credit')
const credit = getUsdcAccount(creditVault)
const encode = getBase58Decoder()

function transaction({ instructions = [], inner = [], accounts, before, after, owners = {}, error = null, signers = [] }) {
  const balances = (amounts) => amounts.map((amount, accountIndex) => ({
    accountIndex, mint: USDC_MINT, uiTokenAmount: { amount: String(amount) }, owner: owners[accountIndex]?.toBase58(),
  }))
  return {
    transaction: { message: { instructions, accountKeys: accounts.map((pubkey) => ({ pubkey, signer: signers.includes(pubkey) })) } },
    meta: { err: error, preTokenBalances: balances(before), postTokenBalances: balances(after), innerInstructions: [{ index: 0, instructions: inner }] },
  }
}

function fromSpending(recipient, amount) {
  return { programId: TOKEN_PROGRAM_ID, parsed: { type: 'transferChecked', info: {
    source: spending.toBase58(), authority: spendingVault.toBase58(), mint: USDC_MINT,
    destination: getUsdcAccount(recipient).toBase58(), tokenAmount: { amount: String(amount) },
  } } }
}

function deposit(wallet, target, amount) {
  return { programId: TOKEN_PROGRAM_ID, parsed: { type: 'transferChecked', info: {
    source: getUsdcAccount(wallet).toBase58(), authority: wallet.toBase58(), mint: USDC_MINT,
    destination: target.toBase58(), tokenAmount: { amount: String(amount), decimals: USDC_DECIMALS },
  } } }
}

test('attributes a verified family payment to its exact allowance account', () => {
  const member = publicKey(2)
  const limit = publicKey(3)
  const recipient = publicKey(4)
  const [, allowance] = payWithAllowance(member, family, limit, recipient, 250_000n).instructions
  const instruction = {
    programId: allowance.programId, data: encode.decode(allowance.data),
    accounts: allowance.keys.map(({ pubkey }) => pubkey),
  }
  const input = {
    instructions: [instruction], accounts: [spending], before: [1_000_000], after: [750_000],
  }
  const attributes = { title: 'Allowance payment', amount: -250_000n, member: member.toBase58() }
  assert.deepEqual(describeActivity(transaction(input), family), attributes)
  const transfer = fromSpending(recipient, 250_000)
  const parsed = transaction({ ...input, inner: [transfer] })
  assert.deepEqual(describeActivity(parsed, family), { ...attributes, allowance: limit.toBase58(), recipient: recipient.toBase58() })
  assert.deepEqual(describeActivity(parsed, publicKey(9)), { title: 'Family account transaction' })
  assert.deepEqual(describeActivity(transaction({ ...input, inner: [fromSpending(publicKey(5), 250_000)] }), family), attributes)
  assert.deepEqual(describeActivity(transaction({ ...input, inner: [fromSpending(recipient, 249_999)] }), family), attributes)
  assert.deepEqual(describeActivity(transaction({ ...input, inner: [transfer], error: {} }), family), attributes)
})

test('labels executed allowance changes and verifies their accounts before showing them in Activity', async (t) => {
  const member = publicKey(2)
  const admin = publicKey(8)
  const createKey = publicKey(3)
  const [allowance] = squads.getSpendingLimitPda({ multisigPda: family, createKey })
  const previous = publicKey(10)
  const add = {
    __kind: 'AddSpendingLimit', createKey, vaultIndex: 0, mint: new PublicKey(USDC_MINT), amount: 10_000,
    period: squads.generated.Period.Month, members: [member], destinations: [publicKey(4)],
  }
  function configuration(index, actions, targets) {
    const [account, bump] = squads.getTransactionPda({ multisigPda: family, index })
    const { programId, data, keys } = squads.instructions.configTransactionExecute({
      multisigPda: family, transactionIndex: index, member: admin, rentPayer: admin, spendingLimits: targets,
    })
    const [bytes] = squads.accounts.ConfigTransaction.fromArgs({ multisig: family, creator: admin, index: Number(index), bump, actions }).serialize()
    return { account, bytes, instruction: { programId, data: encode.decode(data), accounts: keys.map(({ pubkey }) => pubkey) } }
  }
  const grant = configuration(1n, [add], [allowance])
  const revoke = configuration(2n, [{ __kind: 'RemoveSpendingLimit', spendingLimit: allowance }], [allowance])
  const replace = configuration(3n, [add, { __kind: 'RemoveSpendingLimit', spendingLimit: previous }], [allowance, previous])
  const batch = configuration(4n, [allowance, previous].map((spendingLimit) => ({ __kind: 'RemoveSpendingLimit', spendingLimit })),
    [allowance, previous])
  const makeTransaction = (instructions, error = null) => transaction({ instructions, error, accounts: [admin, family], before: [], after: [] })
  const wrongProposal = { ...grant.instruction, accounts: grant.instruction.accounts.map((key, index) => index === 2 ? publicKey(9) : key) }
  const noTarget = { ...revoke.instruction, accounts: revoke.instruction.accounts.slice(0, 6) }
  const createOnly = { ...grant.instruction, data: encode.decode(Uint8Array.from(squads.generated.configTransactionCreateInstructionDiscriminator)) }
  const wrongFamily = { ...grant.instruction, accounts: [publicKey(7), ...grant.instruction.accounts.slice(1)] }
  const cases = {
    grant: makeTransaction([grant.instruction]),
    revoke: makeTransaction([revoke.instruction]),
    replace: makeTransaction([replace.instruction]),
    batch: makeTransaction([batch.instruction]),
    'wrong-proposal': makeTransaction([wrongProposal]),
    'wrong-target': makeTransaction([noTarget]),
    'wrong-family': makeTransaction([wrongFamily]),
    'not-executed': makeTransaction([createOnly]),
    failed: makeTransaction([grant.instruction], { InstructionError: [0, 'InvalidArgument'] }),
  }
  const history = Object.keys(cases).map((signature, index) => ({ signature, slot: 120 - index, blockTime: 300 - index }))
  t.mock.method(connection, 'getSignaturesForAddress', async (address) => address.equals(family) ? history : [])
  t.mock.method(connection, 'getParsedTransactions', async (signatures) => signatures.map((signature) =>
    withTransactionIdentity(cases[signature], signature, history.find((entry) => entry.signature === signature).slot)))
  const configurations = [grant, revoke, replace, batch]
  const loadConfigurations = t.mock.method(connection, 'getMultipleAccountsInfo', async (addresses) => {
    assert.deepEqual(addresses.map((key) => key.toBase58()), configurations.map(({ account }) => account.toBase58()))
    return configurations.map(({ bytes }) => ({ data: bytes, owner: squads.PROGRAM_ID }))
  })

  const { activity } = await loadActivity(family)
  assert.equal(loadConfigurations.mock.callCount(), 1)
  assert.deepEqual(activity.map(({ title, allowance: account, member: wallet, failed, amount }) => [title, account, wallet, failed, amount]), [
    ['Spending allowance granted', allowance.toBase58(), member.toBase58(), false, undefined],
    ['Spending allowance revoked', allowance.toBase58(), undefined, false, undefined],
    ['Spending allowances updated', allowance.toBase58(), member.toBase58(), false, undefined],
    ['Spending allowances revoked', undefined, undefined, false, undefined],
    ['Family settings updated', undefined, undefined, false, undefined],
    ['Family settings updated', undefined, undefined, false, undefined],
    ['Family account transaction', undefined, undefined, false, undefined],
    ['Family account transaction', undefined, undefined, false, undefined],
    ['Family account transaction', undefined, undefined, true, undefined],
  ])
  assert.deepEqual(activity.find(({ signature }) => signature === 'batch').allowances, [allowance.toBase58(), previous.toBase58()])
  loadConfigurations.mock.mockImplementation(async () => { throw new Error('Configuration unavailable') })
  const fallback = (await loadActivity(family)).activity[1]
  assert.equal(fallback.title, 'Family settings updated')
  assert.equal(fallback.signature, 'revoke')
  assert.equal(fallback.allowance, undefined)
})

test('direct payments require a successful Squads execution and a canonical USDC account owner', () => {
  const recipient = publicKey(4)
  const ata = getUsdcAccount(recipient)
  const parent = {
    programId: squads.PROGRAM_ID, data: encode.decode(Uint8Array.from(squads.generated.vaultTransactionExecuteInstructionDiscriminator)),
    accounts: [family, publicKey(7), publicKey(8), publicKey(9)],
  }
  const input = { instructions: [parent], inner: [fromSpending(recipient, 250_000)], accounts: [spending, ata],
    before: [500_000, 0], after: [250_000, 250_000], owners: { 1: recipient } }
  const attributes = { title: 'Spending vault payment', amount: -250_000n }
  assert.deepEqual(describeActivity(transaction(input), family), { ...attributes, recipient: recipient.toBase58() })
  for (const change of [{ owners: {} }, { owners: { 1: publicKey(6) } }, { error: {} }, { instructions: [] }]) {
    assert.deepEqual(describeActivity(transaction({ ...input, ...change }), family), attributes)
  }
})

test('classifies a Kamino borrow executed inside the Squads proposal for the credit vault', () => {
  const instruction = {
    programId: new PublicKey('KLend2g3cP87fffoy8q1mQqGKjrxjC8boSyAYavgmjD'),
    data: encode.decode(Uint8Array.of(161, 128, 143, 245, 171, 199, 194, 6, 0, 0, 0, 0, 0, 0, 0, 0)),
    accounts: [creditVault, publicKey(2), publicKey(3), publicKey(4), publicKey(5), new PublicKey(USDC_MINT)],
  }
  const parsed = transaction({ inner: [instruction], accounts: [credit], before: [0], after: [250_000] })
  assert.deepEqual(describeActivity(parsed, family), { title: 'Borrowed USDC', amount: 250_000n })

  instruction.accounts[5] = publicKey(7)
  assert.deepEqual(describeActivity(parsed, family), { title: 'Credit vault funded', amount: 250_000n })
})

test('reads credited SOL from the matching Kamino CPI and keeps incomplete collateral receipts without an amount', () => {
  const programId = new PublicKey('KLend2g3cP87fffoy8q1mQqGKjrxjC8boSyAYavgmjD')
  const wrapped = getAssociatedTokenAddressSync(NATIVE_MINT, creditVault, true)
  const supply = publicKey(8)
  const authority = publicKey(9)
  const accounts = [creditVault, publicKey(2), publicKey(3), authority, publicKey(4), NATIVE_MINT,
    publicKey(5), publicKey(6), supply, wrapped, programId, TOKEN_PROGRAM_ID, TOKEN_PROGRAM_ID]
  const operation = { programId, accounts, stackHeight: 2,
    data: encode.decode(Buffer.from('eb34779895c51407ffffffffffffffff', 'hex')) }
  const execution = { programId: squads.PROGRAM_ID, accounts: [family],
    data: encode.decode(Uint8Array.from(squads.generated.vaultTransactionExecuteInstructionDiscriminator)) }
  const transfer = { programId: TOKEN_PROGRAM_ID, stackHeight: 3, parsed: { type: 'transferChecked', info: {
    source: supply.toBase58(), destination: wrapped.toBase58(), authority: authority.toBase58(), mint: NATIVE_MINT.toBase58(),
    tokenAmount: { amount: '15001234', decimals: 9 },
  } } }
  const input = { instructions: [execution], accounts: [], before: [], after: [] }
  const parsed = transaction({ ...input, inner: [operation, transfer] })
  assert.deepEqual(describeActivity(parsed, family), { title: 'Released SOL collateral', amount: 15_001_234n, asset: 'SOL' })
  for (const inner of [[operation], [operation, { ...transfer, stackHeight: 2 }], [operation, transfer, transfer]]) {
    assert.deepEqual(describeActivity(transaction({ ...input, inner }), family), { title: 'Released SOL collateral' })
  }
  assert.deepEqual(describeActivity(transaction({ ...input, inner: [operation, transfer], error: {} }), family), { title: 'Released SOL collateral' })
})

test('records confirmed native SOL funding and withdrawals without including wrapped SOL account setup', () => {
  const sender = publicKey(7)
  const recipient = publicKey(8)
  const transfer = (source, destination) => ({ programId: SystemProgram.programId, parsed: { type: 'transfer', info: {
    source: source.toBase58(), destination: destination.toBase58(), lamports: 20_000_001,
  } } })
  const balances = { accounts: [sender, creditVault], before: [], after: [] }
  const funding = transaction({ ...balances, instructions: [transfer(sender, creditVault)] })
  funding.transaction.message.accountKeys[0].signer = true
  assert.deepEqual(describeActivity(funding, family), { title: 'Credit vault funded', amount: 20_000_001n, asset: 'SOL' })

  const execution = { programId: squads.PROGRAM_ID, accounts: [family],
    data: encode.decode(Uint8Array.from(squads.generated.vaultTransactionExecuteInstructionDiscriminator)) }
  const withdrawal = transaction({ ...balances, instructions: [execution], inner: [transfer(creditVault, recipient)] })
  assert.deepEqual(describeActivity(withdrawal, family), { title: 'Credit vault SOL withdrawal', asset: 'SOL',
    amount: -20_000_001n, recipient: recipient.toBase58() })
  const wrapped = getAssociatedTokenAddressSync(NATIVE_MINT, creditVault, true)
  const wrap = transaction({ ...balances, instructions: [execution], inner: [transfer(creditVault, wrapped)] })
  assert.deepEqual(describeActivity(wrap, family), { title: 'Family account transaction' })
})

test('labels moves between any family vaults using the exact SPL transfer and balance changes', () => {
  for (const { source, target, authority, title, fallback } of [
    { source: credit, target: spending, authority: creditVault, title: 'Moved credit to spending', fallback: 'Spending vault funded' },
    { source: spending, target: savings, authority: spendingVault, title: 'Moved spending to savings', fallback: 'Spending vault payment' },
    { source: savings, target: credit, authority: getVault(family, 'savings'), title: 'Moved savings to credit', fallback: 'Credit vault funded' },
  ]) {
    const entry = { accounts: [source, target], before: [250_000, 0], after: [0, 250_000] }
    const instruction = {
      programId: TOKEN_PROGRAM_ID,
      parsed: { type: 'transferChecked', info: {
        source: source.toBase58(), destination: target.toBase58(), authority: authority.toBase58(),
        mint: USDC_MINT, tokenAmount: { amount: '250000' },
      } },
    }
    assert.equal(describeActivity(transaction(entry), family).title, fallback)
    assert.deepEqual(describeActivity(transaction({ ...entry, inner: [instruction] }), family), { title, amount: 250_000n })
    instruction.parsed.info.authority = publicKey(9).toBase58()
    assert.equal(describeActivity(transaction({ ...entry, inner: [instruction] }), family).title, fallback)
  }
})

test('only attributes a vault credit to a single signer with matching direct USDC contributions', () => {
  const payer = publicKey(8)
  const member = publicKey(2)
  for (const [target, title] of [[spending, 'Spending'], [savings, 'Savings'], [credit, 'Credit']]) {
    const input = {
      accounts: [payer, member, target], signers: [payer, member], before: [0, 0, 2_000_000], after: [0, 0, 2_500_000],
      instructions: [deposit(member, target, 200_000), deposit(member, target, 300_000)],
    }
    const details = { title: `${title} vault funded`, amount: 500_000n }
    assert.deepEqual(describeActivity(transaction(input), family), { ...details, contributor: member.toBase58() })

    for (const overrides of [
      { signers: [payer] },
      { error: {} },
      { instructions: [deposit(member, target, 499_999)] },
      { instructions: [deposit(member, target, 200_000), deposit(payer, target, 300_000)] },
      { instructions: [], inner: [deposit(member, target, 500_000)] },
    ]) {
      assert.deepEqual(describeActivity(transaction({ ...input, ...overrides }), family), details)
    }
  }
})

test('keeps confirmed signatures when the RPC cannot return every parsed transaction', async (t) => {
  const signatures = Array.from({ length: 5 }, (_, slot) => ({ signature: String(slot), slot, blockTime: 100 + slot })).reverse()
  t.mock.method(connection, 'getSignaturesForAddress', async () => signatures)
  t.mock.method(connection, 'getParsedTransactions', async (batch) => {
    if (batch.length === 1) throw new Error('RPC rate limit')
    return batch.map((signature) => withTransactionIdentity(
      transaction({ accounts: [], before: [], after: [] }), signature, Number(signature)))
  })
  const { activity, detailsIncomplete } = await loadActivity(family)
  assert.deepEqual(activity.map(({ signature }) => signature), ['4', '3', '2', '1', '0'])
  assert.equal(activity[0].detailsAvailable, true)
  assert.equal(activity[4].detailsAvailable, false)
  assert.equal(activity[4].timestamp, 100)
  assert.equal(detailsIncomplete, true)
})

test('matches reversed transaction details to their exact receipt and rejects a mismatched slot', async (t) => {
  const wallet = publicKey(8)
  const funding = transaction({ accounts: [wallet, spending], signers: [wallet],
    instructions: [deposit(wallet, spending, 10_000_000)], before: [0, 0], after: [0, 10_000_000] })
  const creation = transaction({ accounts: [wallet, family], before: [], after: [] })
  t.mock.method(connection, 'getSignaturesForAddress', async (address) => address.equals(family) ? [
    { signature: 'funding', slot: 23 }, { signature: 'creation', slot: 22 }, { signature: 'different-slot', slot: 21 },
  ] : [])
  t.mock.method(connection, 'getParsedTransactions', async () => [
    withTransactionIdentity(creation, 'different-slot', 20),
    withTransactionIdentity(creation, 'creation', 22),
    withTransactionIdentity(funding, 'funding', 23),
  ])

  const { activity, detailsIncomplete } = await loadActivity(family)
  assert.deepEqual(activity.map(({ signature, title, amount, detailsAvailable }) => [signature, title, amount, detailsAvailable]), [
    ['funding', 'Spending vault funded', 10_000_000n, true],
    ['creation', 'Family account transaction', undefined, true],
    ['different-slot', 'Family account transaction', undefined, false],
  ])
  assert.equal(detailsIncomplete, true)
})

test('recovers a throttled transaction batch with sequential reads in receipt order', async (t) => {
  const history = Array.from({ length: 7 }, (_, offset) => ({
    signature: String(7 - offset), slot: 7 - offset, blockTime: 107 - offset,
  }))
  const parsed = transaction({ accounts: [], before: [], after: [] })
  const errors = [
    ['HTTP 429', new Error('429 Too Many Requests: slow down')],
    ['JSON-RPC rate limit', new SolanaJSONRPCError({ code: 429, message: 'Too many requests for a specific RPC call' })],
  ]
  for (const [name, error] of errors) {
    await t.test(name, async (subtest) => {
      subtest.mock.method(connection, 'getSignaturesForAddress', async () => history)
      const batched = subtest.mock.method(connection, 'getParsedTransactions', async (signatures) => {
        if (signatures.includes('3')) throw error
        return signatures.map((signature) => withTransactionIdentity(parsed, signature, Number(signature)))
      })
      const individual = subtest.mock.method(connection, 'getParsedTransaction', async (signature) =>
        withTransactionIdentity(parsed, signature, Number(signature)))

      const { activity, detailsIncomplete } = await loadActivity(family)
      assert.deepEqual(activity.map(({ signature }) => signature), history.map(({ signature }) => signature))
      assert.ok(activity.every(({ detailsAvailable }) => detailsAvailable))
      assert.equal(detailsIncomplete, false)
      assert.equal(batched.mock.callCount(), 2)
      assert.deepEqual(individual.mock.calls.map(({ arguments: args }) => args[0]), ['3', '2', '1'])
    })
  }
})

test('pages across overlapping vault histories without skipping older signatures', async (t) => {
  const newest = Array.from({ length: 35 }, (_, index) => ({
    signature: encode.decode(new Uint8Array(64).fill(100 + index)), slot: 100 - index, blockTime: 100 - index,
  }))
  const byAddress = new Map([
    [family.toBase58(), newest.filter((_, index) => index % 2 === 0)],
    [spending.toBase58(), newest.filter((_, index) => index % 2 === 1 || index % 6 === 0)],
  ])
  t.mock.method(connection, 'getSignaturesForAddress', async (address, { limit, before }) => {
    const entries = byAddress.get(address.toBase58()) ?? []
    const start = before ? entries.findIndex(({ signature }) => signature === before) + 1 : 0
    if (before) assert.ok(start > 0)
    return entries.slice(start, start + limit)
  })
  t.mock.method(connection, 'getParsedTransactions', async (signatures) =>
    signatures.map((signature) => withTransactionIdentity(transaction({ accounts: [family], before: [], after: [] }),
      signature, newest.find((entry) => entry.signature === signature).slot)))
  const first = await loadActivity(family)
  assert.equal(first.activity.length, 16)
  assert.ok(first.nextCursor)
  await assert.rejects(loadActivity(publicKey(15), undefined, first.nextCursor), /no longer valid/)
  const second = await loadActivity(family, undefined, first.nextCursor)
  const last = await loadActivity(family, undefined, second.nextCursor)
  assert.equal(second.activity.length, 16)
  assert.equal(last.nextCursor, null)
  assert.deepEqual([...first.activity, ...second.activity, ...last.activity].map(({ signature }) => signature), newest.map(({ signature }) => signature))
})

test('resumes a member page at the last classified receipt and preserves the wallet filter', async (t) => {
  const member = publicKey(2)
  const recent = Array.from({ length: 39 }, (_, index) => ({
    signature: encode.decode(new Uint8Array(64).fill(100 + index)), slot: 300 - index, blockTime: 300 - index,
  }))
  const accepted = new Set(recent.filter((_, index) => index % 2 === 0).map(({ signature }) => signature))
  t.mock.method(connection, 'getSignaturesForAddress', async (address, { before }) => {
    if (!address.equals(member)) return []
    return recent.slice(before ? recent.findIndex(({ signature }) => signature === before) + 1 : 0)
  })
  t.mock.method(connection, 'getParsedTransactions', async (signatures) => signatures.map((signature) =>
    withTransactionIdentity(transaction({ accounts: accepted.has(signature) ? [member, family] : [member, publicKey(3)],
      before: [], after: [] }), signature, recent.find((entry) => entry.signature === signature).slot)))
  const first = await loadActivity(family, member)
  assert.equal(first.activity.length, 16)
  const last = await loadActivity(family, member, first.nextCursor)
  assert.equal(last.nextCursor, null)
  assert.deepEqual([...first.activity, ...last.activity].map(({ signature }) => signature), [...accepted])
})

test('finds a member receipt in their wallet history and excludes unrelated wallet transactions', async (t) => {
  const member = publicKey(2)
  const merchant = publicKey(4)
  const other = publicKey(5)
  const [, allowance] = payWithAllowance(member, family, publicKey(3), merchant, 250_000n).instructions
  const payment = transaction({
    instructions: [{ programId: allowance.programId, data: encode.decode(allowance.data), accounts: allowance.keys.map(({ pubkey }) => pubkey) }],
    accounts: [member, family, spending], before: [0, 0, 1_000_000], after: [0, 0, 750_000],
  })
  const unrelated = transaction({ accounts: [member, merchant], before: [], after: [] })
  const paidByAnotherWallet = transaction({ accounts: [other, spending, member], before: [], after: [] })
  const contribution = transaction({ accounts: [other, member, credit], signers: [other, member],
    instructions: [deposit(member, credit, 100_000)], before: [0, 0, 0], after: [0, 0, 100_000] })
  const signatures = [entry('unrelated', 500), entry('someone-else', 499), entry('member-receipt', 250), entry('member-funding', 249)]
  function entry(signature, slot) { return { signature, slot, blockTime: slot } }
  const search = t.mock.method(connection, 'getSignaturesForAddress', async (address) => {
    if (address.equals(spending)) throw new Error('Family history unavailable')
    assert.ok(address.equals(member))
    return signatures
  })
  t.mock.method(connection, 'getParsedTransactions', async () => [unrelated, paidByAnotherWallet, payment, contribution]
    .map((parsed, index) => withTransactionIdentity(parsed, signatures[index].signature, signatures[index].slot)))
  const { activity, detailsIncomplete } = await loadActivity(family, member)
  assert.equal(search.mock.callCount(), 2)
  assert.equal(detailsIncomplete, true)
  assert.deepEqual(activity.map(({ signature, member: spender, contributor, amount }) => [signature, spender, contributor, amount]),
    [['member-receipt', member.toBase58(), undefined, -250_000n], ['member-funding', undefined, member.toBase58(), 100_000n]])
})

test('attributes an executed request only when the stored consent and exact CPI transfer match', async (t) => {
  const directory = await mkdtemp(join(tmpdir(), 'kinrill-activity-receipts-'))
  const previousDatabase = process.env.KINRILL_APPROVAL_DB
  process.env.KINRILL_APPROVAL_DB = join(directory, 'receipts.sqlite')
  t.after(async () => {
    if (previousDatabase === undefined) delete process.env.KINRILL_APPROVAL_DB
    else process.env.KINRILL_APPROVAL_DB = previousDatabase
    await rm(directory, { recursive: true, force: true })
  })
  const admin = publicKey(8)
  const member = publicKey(2)
  const merchant = publicKey(4)
  const index = 5n
  const [proposal] = squads.getProposalPda({ multisigPda: family, transactionIndex: index })
  const [payment] = squads.getTransactionPda({ multisigPda: family, index })
  const request = {
    id: 'a'.repeat(64), family: family.toBase58(), requester: member.toBase58(), recipient: merchant.toBase58(),
    amount: '250000', expires: Math.floor(Date.now() / 1000) + 7200, receiptAttribution: true,
  }
  async function reserve(approval) {
    await reservePayment(approval, {
      wallet: admin.toBase58(),
      build: async () => ({
        family: request.family, trackedRequestId: approval.id, proposalIndex: index.toString(),
        feePayer: admin.toBase58(), lastValidBlockHeight: 10,
      }),
      finalizedLifetime: async () => ({ blockHeight: 1, absoluteSlot: 2 }),
    })
  }
  await reserve(request)
  const legacy = { ...request, id: 'b'.repeat(64), receiptAttribution: false }
  await reserve(legacy)
  const parent = {
    programId: squads.PROGRAM_ID, data: encode.decode(Uint8Array.from(squads.generated.vaultTransactionExecuteInstructionDiscriminator)),
    accounts: [family, proposal, payment, admin],
  }
  const transfer = fromSpending(merchant, request.amount)
  const marker = (id = request.id) => ({ programId: MEMO_PROGRAM, parsed: `Kinrill request ${id}` })
  const input = {
    instructions: [parent], inner: [transfer, marker()], accounts: [admin, spending, family], before: [0, 500_000], after: [0, 250_000],
  }
  const confirmed = transaction(input)
  const attributed = { title: 'Approved payment request', amount: -250_000n, member: member.toBase58(), recipient: merchant.toBase58() }
  assert.deepEqual(describeActivity(confirmed, family), attributed)
  for (const change of [
    { instructions: [parent, marker()], inner: [transfer] },
    { instructions: [{ ...parent, accounts: [family, publicKey(7), payment, admin] }] },
    { inner: [transfer, marker(legacy.id)] },
    { inner: [{ ...transfer, parsed: { ...transfer.parsed, info: { ...transfer.parsed.info, destination: spending.toBase58() } } }, marker()] },
    { error: { InstructionError: [0, 'InvalidArgument'] } },
  ]) {
    assert.deepEqual(describeActivity(transaction({ ...input, ...change }), family), { title: 'Spending vault payment', amount: -250_000n })
  }

  t.mock.method(connection, 'getSignaturesForAddress', async (address) =>
    address.equals(spending) ? [{ signature: 'approved-request', slot: 104, blockTime: 104 }] : [])
  t.mock.method(connection, 'getParsedTransactions', async () => [withTransactionIdentity(confirmed, 'approved-request', 104)])
  const memberActivity = await loadActivity(family, member)
  assert.deepEqual(memberActivity.activity, [{
    ...attributed, signature: 'approved-request', slot: 104, timestamp: 104, failed: false, feePayer: admin.toBase58(), detailsAvailable: true,
  }])
  assert.deepEqual((await loadActivity(family, publicKey(6))).activity, [])
})
