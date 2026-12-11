import { createHash } from 'node:crypto'
import { createSolanaRpc, getTransactionDecoder } from '@solana/kit'
import { PublicKey } from '@solana/web3.js'
import { connection } from './transactions.ts'

const rpc = createSolanaRpc(connection.rpcEndpoint)
const decoder = getTransactionDecoder()
const signaturePattern = /^[1-9A-HJ-NP-Za-km-z]{80,90}$/
const walletPattern = /^[1-9A-HJ-NP-Za-km-z]{32,44}$/
const searchLimit = 64
const pending = { status: 'pending' }

function positiveInteger(value) {
  if (!/^\d{1,16}$/.test(value ?? '') || !Number.isSafeInteger(Number(value)) || Number(value) < 1) {
    throw new Error('Invalid transaction recovery window.')
  }
  return Number(value)
}

function readTransaction(signature, commitment) {
  return rpc.getTransaction(signature, { encoding: 'base64', commitment, maxSupportedTransactionVersion: 1 }).send()
}

export async function recoverReceipt({ wallet, messageHash, minimumSlot, lastValidBlockHeight }, read = readTransaction) {
  if (!walletPattern.test(wallet ?? '') || !/^[a-f0-9]{64}$/.test(messageHash ?? '')) {
    throw new Error('Invalid transaction recovery details.')
  }
  const payer = new PublicKey(wallet)
  const firstSlot = positiveInteger(minimumSlot)
  const lastHeight = positiveInteger(lastValidBlockHeight)
  const finalized = await connection.getEpochInfo('finalized')
  const pastWindow = finalized.blockHeight > lastHeight
  const commitment = pastWindow ? 'finalized' : 'confirmed'
  const minContextSlot = pastWindow ? Math.max(firstSlot, finalized.absoluteSlot) : firstSlot
  const recent = await connection.getSignaturesForAddress(payer, { limit: searchLimit, minContextSlot }, commitment)
  let complete = recent.length < searchLimit || recent.at(-1).slot < firstSlot
  const candidates = recent.filter(({ slot }) => slot >= firstSlot)
  for (let offset = 0; offset < candidates.length; offset += 6) {
    const batch = candidates.slice(offset, offset + 6)
    const details = await Promise.allSettled(batch.map(({ signature }) => signaturePattern.test(signature)
      ? read(signature, commitment) : null))
    for (const [index, entry] of batch.entries()) {
      const detail = details[index]
      const result = detail.status === 'fulfilled' ? detail.value : null
      if (!result?.meta || !Object.hasOwn(result.meta, 'err') || result.slot !== BigInt(entry.slot) ||
          !Array.isArray(result.transaction) || result.transaction[1] !== 'base64') {
        complete = false
        continue
      }
      try {
        const { messageBytes } = decoder.decode(Buffer.from(result.transaction[0], 'base64'))
        if (createHash('sha256').update(messageBytes).digest('hex') === messageHash) {
          return { signature: entry.signature, status: result.meta.err ? 'failed' : commitment }
        }
      } catch {
        complete = false
      }
    }
  }
  return pastWindow && complete ? { status: 'expired' } : pending
}
