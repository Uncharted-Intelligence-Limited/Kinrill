import assert from 'node:assert/strict'
import test from 'node:test'
import { TOKEN_PROGRAM_ID } from '@solana/spl-token'
import { PublicKey } from '@solana/web3.js'
import { loadSettlementContributions } from '../chain/settlement.ts'
import { getUsdcAccount, getVault } from '../chain/squads.ts'
import { connection } from '../chain/transactions.ts'
import { USDC_DECIMALS, USDC_MINT } from '../chain/types.ts'
import { withTransactionIdentity } from './support/parsed-transaction.mjs'

const key = (byte) => new PublicKey(new Uint8Array(32).fill(byte))
const family = key(19)
const first = key(1)
const second = key(2)
const spending = getUsdcAccount(getVault(family, 'spending'))

function deposit(wallet, amount, { signed = true, destination = spending, inner = false, failed = false } = {}) {
  const transfer = { programId: TOKEN_PROGRAM_ID, parsed: { type: 'transferChecked', info: {
    source: getUsdcAccount(wallet).toBase58(), destination: destination.toBase58(), authority: wallet.toBase58(),
    mint: USDC_MINT, tokenAmount: { amount: String(amount), decimals: USDC_DECIMALS },
  } } }
  return {
    transaction: { message: { accountKeys: [{ pubkey: wallet, signer: signed }], instructions: inner ? [] : [transfer] } },
    meta: { err: failed ? {} : null, innerInstructions: inner ? [{ index: 0, instructions: [transfer] }] : [] },
  }
}

test('collects verified direct contributions across pages and ignores other funding paths', async (t) => {
  const indexed = new Map([
    ['first', deposit(first, 2_000_000)],
    ['second', deposit(second, 1_000_000)],
    ['repeated', deposit(first, 1_000_000)],
    ['nested', deposit(second, 9_000_000, { inner: true })],
    ['other-vault', deposit(second, 9_000_000, { destination: getUsdcAccount(getVault(family, 'credit')) })],
    ['internal', deposit(getVault(family, 'savings'), 4_000_000)],
    ['failed', deposit(second, 9_000_000, { failed: true })],
    ['unsigned', deposit(second, 9_000_000, { signed: false })],
  ])
  t.mock.method(connection, 'getSignaturesForAddress', async (address, { before }) => {
    assert.ok(address.equals(spending))
    if (before) return [{ signature: 'repeated', slot: 1 }, { signature: 'second', slot: 1 }]
    return [...indexed.keys()].filter((name) => name !== 'second').map((signature) => ({ signature, slot: 1 }))
      .concat(Array.from({ length: 43 }, (_, index) => ({ signature: `failed-${index}`, err: {} })))
  })
  t.mock.method(connection, 'getParsedTransactions', async (signatures) =>
    signatures.map((signature) => withTransactionIdentity(indexed.get(signature), signature)).reverse())
  assert.deepEqual(await loadSettlementContributions(family), { complete: true, contributions: [
    { wallet: first.toBase58(), amount: 3_000_000n }, { wallet: second.toBase58(), amount: 1_000_000n },
  ] })
})

test('withholds an estimate when a successful contribution history entry cannot be inspected', async (t) => {
  t.mock.method(connection, 'getSignaturesForAddress', async () => [{ signature: 'visible', slot: 1 }, { signature: 'unavailable', slot: 1 }])
  t.mock.method(connection, 'getParsedTransactions', async () => [withTransactionIdentity(deposit(first, 3_000_000), 'visible'), null])
  assert.deepEqual(await loadSettlementContributions(family), { complete: false, contributions: [] })
})
