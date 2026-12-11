import assert from 'node:assert/strict'
import { test } from 'node:test'
import { AccountLayout, AccountState, TOKEN_PROGRAM_ID } from '@solana/spl-token'
import { PublicKey, SystemProgram, VersionedTransaction } from '@solana/web3.js'
import * as squads from '@sqds/multisig'
import { getUsdcAccount, getVault, readWalletFunds } from '../chain/squads.ts'
import { connection, prepareTransaction, TransactionSimulationError } from '../chain/transactions.ts'
import { USDC_MINT } from '../chain/types.ts'
import { prepareFamilyAction } from '../family.mjs'

test('verifies the destination Squads family before preparing either kind of deposit', async (t) => {
  const administrator = new PublicKey(new Uint8Array(32).fill(1))
  const contributor = new PublicKey(new Uint8Array(32).fill(2))
  const createKey = new PublicKey(new Uint8Array(32).fill(3))
  const [family, bump] = squads.getMultisigPda({ createKey })
  const [anotherFamily] = squads.getMultisigPda({ createKey: contributor })
  const [data] = squads.accounts.Multisig.fromArgs({
    createKey, configAuthority: PublicKey.default, threshold: 1, timeLock: 0, transactionIndex: 0,
    staleTransactionIndex: 0, rentCollector: administrator, bump,
    members: [{ key: administrator, permissions: squads.types.Permissions.all() }],
  }).serialize()
  let destination = null
  t.mock.method(connection, 'getAccountInfo', async (_address, commitment) => {
    assert.equal(commitment, 'confirmed')
    return destination
  })
  t.mock.method(connection, 'getGenesisHash', async () => 'EtWTRABZaYq6iMfeYKouRu166VU2xqa1wcaWoxPkrZBG')
  t.mock.method(connection, 'getLatestBlockhashAndContext', async () => ({
    context: { slot: 100 }, value: { blockhash: PublicKey.default.toBase58(), lastValidBlockHeight: 150 },
  }))
  const simulate = t.mock.method(connection, 'simulateTransaction', async () => ({ value: { err: null } }))
  t.mock.method(connection, 'getFeeForMessage', async () => ({ value: 5_000 }))
  const deposits = [
    { kind: 'fund', vault: 'spending', recipient: getUsdcAccount(getVault(family, 'spending')) },
    { kind: 'fundSol', vault: 'credit', recipient: getVault(family, 'credit') },
  ]
  for (const { kind, vault, recipient } of deposits) {
    const request = { kind, vault, wallet: contributor.toBase58(), family: family.toBase58(), amount: '1000000' }
    const before = simulate.mock.callCount()
    destination = null
    await assert.rejects(prepareFamilyAction(request), /not a Devnet Squads account/)
    destination = { owner: SystemProgram.programId, data }
    await assert.rejects(prepareFamilyAction(request), /not a Devnet Squads account/)
    destination = { owner: squads.PROGRAM_ID, data }
    await assert.rejects(prepareFamilyAction({ ...request, family: anotherFamily.toBase58() }), /family account address could not be verified/)
    assert.equal(simulate.mock.callCount(), before)
    const response = await prepareFamilyAction(request)
    const transaction = VersionedTransaction.deserialize(Buffer.from(response.transaction, 'base64'))
    assert.equal(response.family, request.family)
    assert.equal(response.feePayer, contributor.toBase58())
    assert.ok(transaction.message.staticAccountKeys.some((pubkey) => pubkey.equals(recipient)))
    assert.ok(transaction.signatures.every((signature) => signature.every((byte) => byte === 0)))
  }
})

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
