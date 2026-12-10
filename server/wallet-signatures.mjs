import { createPublicKey, verify } from 'node:crypto'
import { getBase58Encoder } from '@solana/kit'

export function verifyWalletSignature(wallet, messages, signature) {
  const key = createPublicKey({
    key: Buffer.concat([Buffer.from('302a300506032b6570032100', 'hex'), wallet.toBuffer()]), format: 'der', type: 'spki',
  })
  const bytes = getBase58Encoder().encode(signature)
  return bytes.length === 64 && messages.some((message) => verify(null, Buffer.from(message), key, bytes))
}
