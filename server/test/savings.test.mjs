import assert from 'node:assert/strict'
import test from 'node:test'
import { getBase58Decoder } from '@solana/kit'
import { TOKEN_PROGRAM_ID } from '@solana/spl-token'
import { PublicKey } from '@solana/web3.js'
import { calculateSavingsEarnings, savingsEvent } from '../chain/savings.ts'
import { USDC_MINT } from '../chain/types.ts'

function event(kind, before, after, shares, signature = kind) {
  return { kind, before: BigInt(before), after: BigInt(after), shares: BigInt(shares), signature, timestamp: 1 }
}

test('partial redemptions realize only the amount above the proportionate cost of redeemed shares', () => {
  const events = [
    event('transfer', 0, 1000, 0),
    event('supply', 1000, 0, 100),
    event('redeem', 0, 550, 50),
    event('share', 550, 530, 0),
  ]
  const result = calculateSavingsEarnings(events, { cash: 530n, shares: 50n })
  assert.equal(result.complete, true)
  assert.equal(result.realized, 50n)
  assert.equal(result.available, 30n)
  assert.equal(result.shared, 20n)
  assert.equal(result.principal, 500n)
  assert.deepEqual(result.receipts.map(({ kind, amount, earnings }) => ({ kind, amount, earnings })), [
    { kind: 'share', amount: 20n, earnings: undefined },
    { kind: 'redeem', amount: 550n, earnings: 50n },
    { kind: 'supply', amount: 1000n, earnings: undefined },
  ])
  assert.equal(calculateSavingsEarnings(events, { cash: 530n, shares: 51n }).complete, false)
})

test('the cumulative share total includes confirmed transfers outside the display history', () => {
  const events = [event('transfer', 0, 100, 0), event('supply', 100, 0, 100), event('redeem', 0, 200, 100)]
  for (let amount = 200; amount > 175; amount--) {
    events.push(event('share', amount, amount - 1, 0, `share-${amount}`))
  }
  const result = calculateSavingsEarnings(events, { cash: 175n, shares: 0n })
  assert.equal(result.complete, true)
  assert.equal(result.available, 75n)
  assert.equal(result.shared, 25n)
  assert.equal(result.receipts.length, 20)
})

test('rounds the redeemed basis up and keeps funding and liquid principal outside the sharing balance', () => {
  const events = [
    event('transfer', 0, 8, 0),
    event('supply', 8, 3, 3),
    event('redeem', 3, 5, 1),
    event('redeem', 5, 9, 1),
    event('transfer', 9, 8, 0),
    event('transfer', 8, 108, 0),
  ]
  const { realized, available, principal } = calculateSavingsEarnings(events, { cash: 108n, shares: 1n })
  assert.equal(realized, 2n)
  assert.equal(available, 1n)
  assert.equal(principal, 1n)
})

test('reads collateral shares and USDC amounts from Kamino and SPL inner instructions', () => {
  const pk = (value) => new PublicKey(new Uint8Array(32).fill(value))
  const owner = pk(1)
  const obligation = pk(2)
  const market = pk(3)
  const reserve = pk(4)
  const liquidity = pk(5)
  const reserveLiquidity = pk(6)
  const collateralMint = pk(7)
  const collateralVault = pk(8)
  const spending = pk(9)
  const mint = new PublicKey(USDC_MINT)
  const keys = {
    owner, obligation, liquidity, spending, market: market.toBase58(), reserve: reserve.toBase58(),
  }
  const encode = getBase58Decoder()
  const programId = new PublicKey('KLend2g3cP87fffoy8q1mQqGKjrxjC8boSyAYavgmjD')
  const details = {
    transaction: { message: { accountKeys: [{ pubkey: liquidity }], instructions: [] } },
    meta: {
      preTokenBalances: [{ accountIndex: 0, mint: USDC_MINT, uiTokenAmount: { amount: '1000' } }],
      postTokenBalances: [{ accountIndex: 0, mint: USDC_MINT, uiTokenAmount: { amount: '0' } }],
      innerInstructions: [{ instructions: [
        { programId, data: encode.decode(Buffer.from('d8e0bf1bcc9766af', 'hex')),
          accounts: [owner, obligation, market, pk(10), reserve, mint, reserveLiquidity, collateralMint, collateralVault] },
        { programId: TOKEN_PROGRAM_ID, parsed: { type: 'mintTo', info: {
          mint: collateralMint.toBase58(), account: collateralVault.toBase58(), amount: '100',
        } } },
        { programId: TOKEN_PROGRAM_ID, parsed: { type: 'transferChecked', info: {
          mint: USDC_MINT, source: liquidity.toBase58(), destination: reserveLiquidity.toBase58(), tokenAmount: { amount: '1000' },
        } } },
      ] }],
    },
  }
  const entry = { signature: 'supply', blockTime: 1 }
  assert.deepEqual(savingsEvent(entry, details, keys), event('supply', 1000, 0, 100))
  details.meta.innerInstructions[0].instructions.pop()
  assert.throws(() => savingsEvent(entry, details, keys), /could not verify the reserve transfers/)
})
