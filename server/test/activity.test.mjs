import assert from 'node:assert/strict'
import test from 'node:test'
import { getBase58Decoder } from '@solana/kit'
import { TOKEN_PROGRAM_ID } from '@solana/spl-token'
import { PublicKey } from '@solana/web3.js'
import { describeActivity, loadActivity } from '../chain/activity.ts'
import { getUsdcAccount, getVault, payWithAllowance } from '../chain/squads.ts'
import { connection } from '../chain/transactions.ts'
import { USDC_MINT } from '../chain/types.ts'

const publicKey = (byte) => new PublicKey(new Uint8Array(32).fill(byte))
const family = publicKey(1)
const spending = getUsdcAccount(getVault(family, 'spending'))
const creditVault = getVault(family, 'credit')
const credit = getUsdcAccount(creditVault)
const encode = getBase58Decoder()

function transaction({ instructions = [], inner = [], accounts, before, after }) {
  const balances = (amounts) => amounts.map((amount, accountIndex) => ({
    accountIndex, mint: USDC_MINT, uiTokenAmount: { amount: String(amount) },
  }))
  return {
    transaction: { message: { instructions, accountKeys: accounts.map((pubkey) => ({ pubkey })) } },
    meta: { preTokenBalances: balances(before), postTokenBalances: balances(after), innerInstructions: [{ instructions: inner }] },
  }
}

test('reads the member and USDC debit from a family allowance payment', () => {
  const member = publicKey(2)
  const [, allowance] = payWithAllowance(member, family, publicKey(3), publicKey(4), 250_000n).instructions
  const instruction = {
    programId: allowance.programId, data: encode.decode(allowance.data),
    accounts: allowance.keys.map(({ pubkey }) => pubkey),
  }
  const parsed = transaction({
    instructions: [instruction], accounts: [spending], before: [1_000_000], after: [750_000],
  })
  assert.deepEqual(describeActivity(parsed, family), {
    title: 'Allowance payment', amount: -250_000n, member: member.toBase58(),
  })
  assert.deepEqual(describeActivity(parsed, publicKey(9)), { title: 'Family account transaction' })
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

test('requires an SPL transfer in addition to matching vault balance changes to label a move', () => {
  const entry = { accounts: [credit, spending], before: [250_000, 0], after: [0, 250_000] }
  const instruction = {
    programId: TOKEN_PROGRAM_ID,
    parsed: { type: 'transferChecked', info: {
      source: credit.toBase58(), destination: spending.toBase58(), mint: USDC_MINT, tokenAmount: { amount: '250000' },
    } },
  }
  assert.deepEqual(describeActivity(transaction(entry), family), { title: 'Spending vault funded', amount: 250_000n })
  assert.deepEqual(describeActivity(transaction({ ...entry, inner: [instruction] }), family), {
    title: 'Moved credit to spending', amount: 250_000n,
  })
})

test('keeps confirmed signatures when the RPC cannot return every parsed transaction', async (t) => {
  const signatures = Array.from({ length: 5 }, (_, slot) => ({ signature: String(slot), slot, blockTime: 100 + slot }))
  t.mock.method(connection, 'getSignaturesForAddress', async () => signatures)
  t.mock.method(connection, 'getParsedTransactions', async (batch) => {
    if (batch.length === 1) throw new Error('RPC rate limit')
    return batch.map(() => transaction({ accounts: [], before: [], after: [] }))
  })
  const activity = await loadActivity(family)
  assert.deepEqual(activity.map(({ signature }) => signature), ['4', '3', '2', '1', '0'])
  assert.equal(activity[0].detailsAvailable, true)
  assert.equal(activity[4].detailsAvailable, false)
  assert.equal(activity[4].timestamp, 100)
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
  const signatures = [entry('unrelated', 500), entry('someone-else', 499), entry('member-receipt', 250)]
  function entry(signature, slot) { return { signature, slot, blockTime: slot } }
  const search = t.mock.method(connection, 'getSignaturesForAddress', async (address) => {
    assert.ok(address.equals(member))
    return signatures
  })
  t.mock.method(connection, 'getParsedTransactions', async () => [unrelated, paidByAnotherWallet, payment])
  const activity = await loadActivity(family, member)
  assert.equal(search.mock.callCount(), 1)
  assert.deepEqual(activity.map(({ signature, member: payer, amount }) => [signature, payer, amount]),
    [['member-receipt', member.toBase58(), -250_000n]])
})
