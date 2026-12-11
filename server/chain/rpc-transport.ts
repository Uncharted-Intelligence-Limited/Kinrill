import { createDefaultRpcTransport, createSolanaRpcFromTransport, isJsonRpcPayload } from '@solana/kit'
import type { RpcTransport } from '@solana/kit'
import type { FetchFn } from '@solana/web3.js'

export const rpcEndpoint = process.env.SOLANA_RPC_URL?.trim() || 'https://api.devnet.solana.com'

const readMethods = new Set([
  'getAccountInfo', 'getBalance', 'getBlock', 'getBlockHeight', 'getBlockTime', 'getEpochInfo', 'getFeeForMessage',
  'getGenesisHash', 'getLatestBlockhash', 'getMinimumBalanceForRentExemption', 'getMultipleAccounts', 'getProgramAccounts',
  'getSignatureStatuses', 'getSignaturesForAddress', 'getSlot', 'getTokenAccountBalance', 'getTokenAccountsByOwner',
  'getTransaction', 'isBlockhashValid',
])
const lostSocket = new Set(['ECONNRESET', 'EPIPE', 'UND_ERR_SOCKET'])

function isReadRequest(payload: unknown) {
  const requests = Array.isArray(payload) ? payload : [payload]
  return requests.length > 0 && requests.every((request) => isJsonRpcPayload(request) && readMethods.has(request.method))
}

function isReadBody(body: RequestInit['body']) {
  if (typeof body !== 'string') return false
  try {
    return isReadRequest(JSON.parse(body))
  } catch {
    return false
  }
}

async function retryRead<T>(read: () => Promise<T>, signal: AbortSignal | null | undefined, canRetry: () => boolean) {
  signal?.throwIfAborted()
  try {
    return await read()
  } catch (error) {
    const code = (error as { cause?: { code?: string } } | null)?.cause?.code
    if (!code || !lostSocket.has(code) || signal?.aborted || !canRetry()) throw error
    // A fresh connection can recover a read interrupted by a closed upstream socket.
    return read()
  }
}

export const fetchRpc: FetchFn = (input, init) => retryRead(() => fetch(input, init), init?.signal, () => isReadBody(init?.body))

const defaultTransport = createDefaultRpcTransport({ url: rpcEndpoint })
const readTransport: RpcTransport = <T>(request: Parameters<RpcTransport>[0]) =>
  retryRead(() => defaultTransport<T>(request), request.signal, () => isReadRequest(request.payload))
export const readRpc = createSolanaRpcFromTransport(readTransport)
