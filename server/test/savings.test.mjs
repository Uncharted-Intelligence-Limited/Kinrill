import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import test from 'node:test'
import kamino from '@kamino-finance/klend-sdk'
import { getBase58Decoder } from '@solana/kit'
import { AccountLayout, AccountState, TOKEN_PROGRAM_ID } from '@solana/spl-token'
import { PublicKey } from '@solana/web3.js'
import { calculateSavingsEarnings, loadSavingsEarnings, savingsEvent } from '../chain/savings.ts'
import { getUsdcAccount, getVault } from '../chain/squads.ts'
import { connection } from '../chain/transactions.ts'
import { USDC_MINT } from '../chain/types.ts'
import { withTransactionIdentity } from './support/parsed-transaction.mjs'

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

test('realized losses and earlier sharing cap future distributions from liquid savings', () => {
  const lossThenProfit = [
    event('transfer', 0, 1000, 0), event('supply', 1000, 0, 100),
    event('redeem', 0, 400, 50), event('redeem', 400, 950, 50),
  ]
  const belowBasis = calculateSavingsEarnings(lossThenProfit, { cash: 950n, shares: 0n })
  assert.equal(belowBasis.realized, -50n)
  assert.equal(belowBasis.available, 0n)

  const backInProfit = calculateSavingsEarnings([
    ...lossThenProfit, event('supply', 950, 750, 20), event('redeem', 750, 1030, 20), event('share', 1030, 1010, 0),
  ], { cash: 1010n, shares: 0n })
  assert.equal(backInProfit.realized, 30n)
  assert.equal(backInProfit.shared, 20n)
  assert.equal(backInProfit.available, 10n)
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

test('reconciles a deposit and redemption in the same Devnet block using the block transaction order', async (t) => {
  const pk = (value) => new PublicKey(new Uint8Array(32).fill(value))
  const family = pk(11)
  const market = pk(12)
  const reserve = pk(13)
  const owner = getVault(family, 'savings')
  const liquidity = getUsdcAccount(owner)
  const programId = new PublicKey(kamino.PROGRAM_ID)
  const obligation = new PublicKey(await new kamino.VanillaObligation(kamino.PROGRAM_ID).toPda(market.toBase58(), owner.toBase58()))
  const mint = new PublicKey(USDC_MINT)
  const reserveLiquidity = pk(14)
  const collateralMint = pk(15)
  const collateralVault = pk(16)
  const tokenBalance = (amount) => [{ accountIndex: 0, mint: USDC_MINT, uiTokenAmount: { amount: String(amount) } }]
  function transaction(slot, before, after, instructions = []) {
    return {
      slot, transaction: { message: { accountKeys: [{ pubkey: liquidity }], instructions: [] } },
      meta: { err: null, preTokenBalances: tokenBalance(before), postTokenBalances: tokenBalance(after),
        innerInstructions: [{ instructions }] },
    }
  }
  function lendingInstructions(operation) {
    const supply = operation === 'supply'
    const name = supply ? 'deposit_reserve_liquidity_and_obligation_collateral_v2' : 'withdraw_obligation_collateral_and_redeem_reserve_collateral_v2'
    const discriminator = createHash('sha256').update(`global:${name}`).digest().subarray(0, 8)
    return [
      { programId, data: getBase58Decoder().decode(discriminator), accounts: [owner, obligation, market, pk(17), reserve,
        mint, supply ? reserveLiquidity : collateralVault, collateralMint, supply ? collateralVault : reserveLiquidity] },
      { programId: TOKEN_PROGRAM_ID, parsed: { type: supply ? 'mintTo' : 'burn', info: {
        mint: collateralMint.toBase58(), account: collateralVault.toBase58(), amount: '20',
      } } },
      { programId: TOKEN_PROGRAM_ID, parsed: { type: 'transferChecked', info: {
        mint: USDC_MINT, source: (supply ? liquidity : reserveLiquidity).toBase58(),
        destination: (supply ? reserveLiquidity : liquidity).toBase58(), tokenAmount: { amount: supply ? '100' : '110' },
      } } },
    ]
  }
  const transactions = {
    funding: transaction(1, 0, 100),
    supply: transaction(2, 100, 0, lendingInstructions('supply')),
    redeem: transaction(2, 0, 110, lendingInstructions('redeem')),
  }
  const data = Buffer.alloc(AccountLayout.span)
  AccountLayout.encode({ mint, owner, amount: 110n, delegateOption: 0, delegate: PublicKey.default,
    state: AccountState.Initialized, isNativeOption: 0, isNative: 0n, delegatedAmount: 0n, closeAuthorityOption: 0,
    closeAuthority: PublicKey.default }, data)
  const entry = (signature) => ({ signature, slot: transactions[signature].slot, err: null, blockTime: 1 })
  t.mock.method(connection, 'getMultipleAccountsInfoAndContext', async () => ({ context: { slot: 3 }, value: [null,
    { data, owner: TOKEN_PROGRAM_ID, executable: false, lamports: 1, rentEpoch: 0 }] }))
  t.mock.method(connection, 'getSignaturesForAddress', async (address) => address.equals(liquidity) ?
    [entry('supply'), entry('funding')] : [entry('redeem')])
  t.mock.method(connection, 'getParsedTransactions', async (signatures) => signatures.map((signature) =>
    withTransactionIdentity(transactions[signature], signature, transactions[signature].slot)).reverse())
  let blockSignatures = ['supply', 'unrelated', 'redeem']
  const block = t.mock.method(globalThis, 'fetch', async (_url, { body }) => {
    const { id, method, params: [slot, options] } = JSON.parse(body)
    assert.equal(method, 'getBlock')
    assert.equal(slot, 2)
    assert.equal(options.transactionDetails, 'signatures')
    return Response.json({ jsonrpc: '2.0', id, result: { signatures: blockSignatures } })
  })
  const read = () => loadSavingsEarnings(family, market.toBase58(), reserve.toBase58())
  const earnings = await read()
  assert.equal(earnings.available, 10n)
  assert.deepEqual(earnings.receipts.map(({ kind }) => kind), ['redeem', 'supply'])
  assert.equal(block.mock.callCount(), 1)
  blockSignatures = ['supply']
  assert.equal((await read()).complete, false)
})
