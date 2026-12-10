import assert from 'node:assert/strict'
import { test } from 'node:test'
import { AccountLayout, AccountState, TOKEN_PROGRAM_ID } from '@solana/spl-token'
import { PublicKey } from '@solana/web3.js'
import { getUsdcAccount, readWalletFunds } from '../chain/squads.ts'
import { connection } from '../chain/transactions.ts'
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
