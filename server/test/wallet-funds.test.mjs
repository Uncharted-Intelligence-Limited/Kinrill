import assert from 'node:assert/strict'
import { test } from 'node:test'
import { AccountLayout, AccountState, TOKEN_PROGRAM_ID } from '@solana/spl-token'
import { PublicKey, SystemProgram } from '@solana/web3.js'
import { getUsdcAccount, readWalletFunds } from '../chain/squads.ts'
import { connection, prepareTransaction, TransactionSimulationError } from '../chain/transactions.ts'
import { USDC_MINT } from '../chain/types.ts'

test('checks confirmed SOL and the wallet’s exact Circle Devnet USDC account', async (t) => {
  const wallet = new PublicKey(new Uint8Array(32).fill(1))
  const anotherWallet = new PublicKey(new Uint8Array(32).fill(2))
  const slot = Buffer.alloc(AccountLayout.span)
  const encodeAccount = (owner, mint) => AccountLayout.encode({
    mint, owner, amount: 9_000_001n, delegateOption: 0, delegate: PublicKey.default, state: AccountState.Frozen,
    isNative: 0n, isNativeOption: 0, delegatedAmount: 0n, closeAuthorityOption: 0, closeAuthority: PublicKey.default,
  }, slot)
  let accounts = [null, null]
  t.mock.method(connection, 'getMultipleAccountsInfo', async (keys, commitment) => {
    assert.deepEqual(keys.map((key) => key.toBase58()), [wallet.toBase58(), getUsdcAccount(wallet).toBase58()])
    assert.equal(commitment, 'confirmed')
    return accounts
  })
  const identity = { address: wallet.toBase58(), cluster: 'solana:devnet' }
  assert.deepEqual(await readWalletFunds(wallet), { ...identity, solLamports: 0n, usdc: 0n, usdcFrozen: false })

  const mint = new PublicKey(USDC_MINT)
  encodeAccount(wallet, mint)
  accounts = [{ lamports: 20_000_000 }, { owner: TOKEN_PROGRAM_ID, data: slot }]
  assert.deepEqual(await readWalletFunds(wallet), {
    ...identity, solLamports: 20_000_000n, usdc: 9_000_001n, usdcFrozen: true,
  })
  encodeAccount(anotherWallet, mint)
  await assert.rejects(readWalletFunds(wallet), /could not be verified/)
  encodeAccount(wallet, anotherWallet)
  await assert.rejects(readWalletFunds(wallet), /could not be verified/)
})

test('explains Devnet fee payer failures before the wallet receives a transaction', async (t) => {
  const payer = new PublicKey(new Uint8Array(32).fill(1))
  const recipient = new PublicKey(new Uint8Array(32).fill(2))
  const plan = { payer, instructions: [SystemProgram.transfer({ fromPubkey: payer, toPubkey: recipient, lamports: 1 })] }
  t.mock.method(connection, 'getGenesisHash', async () => 'EtWTRABZaYq6iMfeYKouRu166VU2xqa1wcaWoxPkrZBG')
  t.mock.method(connection, 'getLatestBlockhashAndContext', async () => ({
    context: { slot: 100 }, value: { blockhash: PublicKey.default.toBase58(), lastValidBlockHeight: 150 },
  }))
  const getFee = t.mock.method(connection, 'getFeeForMessage', async () => ({ value: 5_000 }))
  let failure = 'InvalidAccountForFee'
  t.mock.method(connection, 'simulateTransaction', async () => ({ value: { err: failure, logs: [] } }))

  await assert.rejects(prepareTransaction(plan), { name: TransactionSimulationError.name, message: /check its Devnet SOL balance/ })
  failure = 'InsufficientFundsForFee'
  await assert.rejects(prepareTransaction(plan), { name: TransactionSimulationError.name, message: /Open Wallet for the test SOL faucet/ })

  failure = 'AccountNotFound'
  let feeAccount = null
  const lookup = t.mock.method(connection, 'getMultipleAccountsInfo', async () => {
    return [feeAccount]
  })
  await assert.rejects(prepareTransaction(plan), /check its Devnet SOL balance/)
  assert.deepEqual(lookup.mock.calls[0].arguments, [[payer], 'confirmed'])
  feeAccount = { lamports: 10_000 }
  await assert.rejects(prepareTransaction(plan), /AccountNotFound/)
  assert.equal(getFee.mock.callCount(), 0)
})
