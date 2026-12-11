import { PublicKey } from '@solana/web3.js'
import { loadSquad, requireAdministrator } from './chain/squads.ts'
import { verifyWalletSignature } from './wallet-signatures.mjs'

const addressFormat = /^[1-9A-HJ-NP-Za-km-z]{32,44}$/

export function planFamily(address) {
  if (typeof address !== 'string' || !addressFormat.test(address)) throw new Error('Invalid family address.')
  return new PublicKey(address)
}

export async function verifyFamilyPlanUpdate(payload, { field, valid, label, subject }) {
  const fields = ['family', 'wallet', field, 'revision', 'expires', 'signature']
  if (!payload || typeof payload !== 'object' || fields.some((key) => typeof payload[key] !== 'string')) {
    throw new Error(`The signed ${subject} update is incomplete.`)
  }
  const { family, wallet, revision, expires, signature } = payload
  const value = payload[field]
  const address = planFamily(family)
  if (!addressFormat.test(wallet) || !valid(value) || !/^(0|[1-9]\d{0,13})$/.test(revision) ||
      !/^\d{10}$/.test(expires) || !/^[1-9A-HJ-NP-Za-km-z]{80,90}$/.test(signature)) {
    throw new Error(`The signed ${subject} update is invalid.`)
  }
  const now = Math.floor(Date.now() / 1000)
  const expiryError = `The ${subject} update expired. Sign it again.`
  if (Number(expires) <= now || Number(expires) > now + 600) throw new Error(expiryError)
  const admin = new PublicKey(wallet)
  const message = [label, 'solana:devnet', family, wallet, value, revision, expires].join('\n')
  if (!verifyWalletSignature(admin, [message], signature)) throw new Error(`The ${subject} wallet signature could not be verified.`)
  requireAdministrator(await loadSquad(address), admin)
  if (Number(expires) <= Math.floor(Date.now() / 1000)) throw new Error(expiryError)
  return { address: address.toBase58(), value, revision: Number(revision), signature }
}
