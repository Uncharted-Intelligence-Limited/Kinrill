import assert from 'node:assert/strict'
import test from 'node:test'
import { TOKEN_PROGRAM_ID } from '@solana/spl-token'
import { PublicKey } from '@solana/web3.js'
import { loadMonthlySpending } from '../chain/budget.ts'
import { getUsdcAccount, getVault } from '../chain/squads.ts'
import { connection } from '../chain/transactions.ts'
import { USDC_MINT } from '../chain/types.ts'
import { withTransactionIdentity } from './support/parsed-transaction.mjs'

const family = new PublicKey(new Uint8Array(32).fill(1))
const spending = getUsdcAccount(getVault(family, 'spending'))
const savings = getUsdcAccount(getVault(family, 'savings'))
const merchant = new PublicKey(new Uint8Array(32).fill(3))
const startsAt = Date.UTC(2026, 11, 1) / 1000

function mockClock(t) {
  const data = Buffer.alloc(40)
  data.writeBigInt64LE(BigInt(startsAt + 86_400), 32)
  t.mock.method(connection, 'getAccountInfo', async () => ({ data }))
}

const entry = (signature, blockTime = startsAt, err = null) => ({ signature, blockTime, err, slot: 1 })
const transfer = (source, destination, amount, checked = true) => ({
  programId: TOKEN_PROGRAM_ID,
  parsed: {
    type: checked ? 'transferChecked' : 'transfer',
    info: { source: source.toBase58(), destination: destination.toBase58(),
      ...(checked ? { mint: USDC_MINT, tokenAmount: { amount: String(amount) } } : { amount: String(amount) }) },
  },
})
const transaction = (payments, { inner = [], blockTime = startsAt } = {}) => ({
  blockTime, transaction: { message: { instructions: payments } }, meta: { err: null, innerInstructions: [{ instructions: inner }] },
})

test('counts external transfers during the UTC month and excludes deposits, family moves and failed payments', async (t) => {
  mockClock(t)
  const transactions = {
    member: transaction([transfer(savings, spending, 1_500_000)], { inner: [transfer(spending, merchant, 1_000_000)] }),
    direct: transaction([transfer(spending, merchant, 2_000_000, false)]),
    move: transaction([transfer(spending, savings, 500_000)]),
    late: transaction([transfer(spending, merchant, 300_000)], { blockTime: startsAt - 1 }),
  }
  t.mock.method(connection, 'getSignaturesForAddress', async (address) => {
    assert.ok(address.equals(spending))
    return [entry('member'), entry('direct'), entry('move'), entry('late', null), entry('failed', startsAt, 'err'), entry('old', startsAt - 1)]
  })
  t.mock.method(connection, 'getParsedTransactions', async (signatures) => {
    assert.deepEqual(signatures, ['member', 'direct', 'move', 'late'])
    return signatures.map((signature) => withTransactionIdentity(transactions[signature], signature)).reverse()
  })
  assert.deepEqual(await loadMonthlySpending(family), { startsAt, spend: 3_000_000n })
})

test('continues through the signature cursor and deduplicates entries across pages', async (t) => {
  mockClock(t)
  const firstPage = Array.from({ length: 50 }, (_, index) => entry(`payment-${index}`))
  const getSignatures = t.mock.method(connection, 'getSignaturesForAddress', async (_address, { before }) => {
    if (!before) return firstPage
    assert.equal(before, 'payment-49')
    return [entry('payment-49'), entry('payment-50'), entry('previous', startsAt - 1)]
  })
  t.mock.method(connection, 'getParsedTransactions', async (signatures) =>
    signatures.map((signature) => withTransactionIdentity(transaction([transfer(spending, merchant, 1)]), signature)))
  assert.deepEqual(await loadMonthlySpending(family), { startsAt, spend: 51n })
  assert.equal(getSignatures.mock.callCount(), 2)
})

test('reports no total when the RPC cannot establish current-month transaction details', async (t) => {
  mockClock(t)
  t.mock.method(connection, 'getSignaturesForAddress', async () => [entry('unavailable')])
  t.mock.method(connection, 'getParsedTransactions', async () => [null])
  assert.deepEqual(await loadMonthlySpending(family), { startsAt, spend: null })
})
