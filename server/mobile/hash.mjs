import { sha256 } from '@noble/hashes/sha2.js'
export function createHash(name) {
  if (name !== 'sha256') throw new Error('Unsupported hash.')
  const hash = sha256.create()
  return {
    update(bytes) { hash.update(Buffer.from(bytes)); return this },
    digest(encoding) { const result = Buffer.from(hash.digest()); return encoding ? result.toString(encoding) : result },
  }
}
