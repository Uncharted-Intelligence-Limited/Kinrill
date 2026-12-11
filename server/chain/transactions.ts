import { Connection, PublicKey, TransactionMessage, VersionedTransaction } from '@solana/web3.js'
import type { AddressLookupTableAccount, ConfirmedSignatureInfo, FetchFn, ParsedTransactionWithMeta, Signer, TransactionInstruction } from '@solana/web3.js'

const rpc = process.env.SOLANA_RPC_URL?.trim() || 'https://api.devnet.solana.com'
const readMethods = new Set([
  'getAccountInfo', 'getBalance', 'getBlockHeight', 'getEpochInfo', 'getFeeForMessage', 'getGenesisHash', 'getLatestBlockhash',
  'getMultipleAccounts', 'getProgramAccounts', 'getSignatureStatuses', 'getSignaturesForAddress', 'getTransaction', 'isBlockhashValid',
])
const lostSocket = new Set(['ECONNRESET', 'EPIPE', 'UND_ERR_SOCKET'])

function isReadRequest(body: BodyInit | null | undefined) {
  if (typeof body !== 'string') return false
  try {
    const payload = JSON.parse(body)
    const requests = Array.isArray(payload) ? payload : [payload]
    return requests.length > 0 && requests.every((request) => readMethods.has(request?.method))
  } catch {
    return false
  }
}

const fetchRpc: FetchFn = async (input, init) => {
  try {
    return await fetch(input, init)
  } catch (error) {
    const code = (error as { cause?: { code?: string } } | null)?.cause?.code
    if (!code || !lostSocket.has(code) || init?.signal?.aborted || !isReadRequest(init?.body)) throw error
    // A fresh connection can recover a read interrupted by a closed upstream socket.
    return fetch(input, init)
  }
}

export const connection = new Connection(rpc, { commitment: 'confirmed', fetch: fetchRpc })
const devnetGenesis = 'EtWTRABZaYq6iMfeYKouRu166VU2xqa1wcaWoxPkrZBG'
let checkedGenesis: Promise<void> | undefined

export function verifyDevnet() {
  checkedGenesis ??= connection.getGenesisHash().then((hash) => {
    if (hash !== devnetGenesis) throw new Error('The configured Solana RPC is not Devnet.')
  }).catch((error: unknown) => {
    checkedGenesis = undefined
    throw error
  })
  return checkedGenesis
}

export async function checkBlockhash(blockhash: string | null, minimumSlot: string | null) {
  const slot = Number(minimumSlot)
  if (!blockhash || !/^[1-9A-HJ-NP-Za-km-z]{32,44}$/.test(blockhash) ||
      !minimumSlot || !/^\d+$/.test(minimumSlot) || !Number.isSafeInteger(slot)) {
    throw new Error('Invalid transaction validity check.')
  }
  const { value } = await connection.isBlockhashValid(new PublicKey(blockhash).toBase58(), {
    commitment: 'confirmed', minContextSlot: slot,
  })
  return { valid: value }
}

export function matchParsedTransactions(
  entries: readonly Pick<ConfirmedSignatureInfo, 'signature' | 'slot'>[],
  transactions: readonly (ParsedTransactionWithMeta | null)[],
) {
  const bySignature = new Map<string, ParsedTransactionWithMeta>()
  for (const transaction of transactions) {
    const signature = transaction?.transaction.signatures[0]
    if (transaction && signature) bySignature.set(signature, transaction)
  }
  return entries.map(({ signature, slot }) => {
    const transaction = bySignature.get(signature)
    return transaction && transaction.slot === slot ? transaction : null
  })
}

export type TransactionPlan = {
  payer: PublicKey
  instructions: TransactionInstruction[]
  signers?: Signer[]
  lookupTables?: AddressLookupTableAccount[]
}

export async function prepareTransaction(plan: TransactionPlan) {
  await verifyDevnet()
  const { context, value } = await connection.getLatestBlockhashAndContext('confirmed')
  const message = new TransactionMessage({
    payerKey: plan.payer, recentBlockhash: value.blockhash, instructions: plan.instructions,
  }).compileToV0Message(plan.lookupTables)
  return simulatePreparedTransaction(new VersionedTransaction(message), context.slot, value.lastValidBlockHeight, plan.signers)
}

export class TransactionSimulationError extends Error {
  constructor(message: string) {
    super(message)
    this.name = 'TransactionSimulationError'
  }
}

async function simulatePreparedTransaction(
  transaction: VersionedTransaction, minContextSlot: number, lastValidBlockHeight: number, signers?: Signer[],
) {
  if (transaction.serialize().length > 1232) throw new Error('This transaction is too large to execute in one step.')
  const simulation = await connection.simulateTransaction(transaction, { sigVerify: false, commitment: 'confirmed', minContextSlot })
  const simulationError = simulation.value.err
  const emptyFeePayer = simulationError === 'AccountNotFound' && await connection
    .getMultipleAccountsInfo([transaction.message.staticAccountKeys[0]], 'confirmed')
    .then(([account]) => account === null || account?.lamports === 0, () => false)
  if (simulationError === 'InvalidAccountForFee' || emptyFeePayer) {
    throw new TransactionSimulationError('Solana could not use this wallet to pay fees. Open Wallet and check its Devnet SOL balance.')
  }
  if (simulationError === 'InsufficientFundsForFee') {
    throw new TransactionSimulationError('This wallet needs more Devnet SOL to pay the network fee. Open Wallet for the test SOL faucet.')
  }
  if (simulationError) {
    const explanation = simulation.value.logs?.findLast((entry) => entry.includes('Error Message:'))
      ?.split('Error Message:').at(-1)?.trim()
      || simulation.value.logs?.findLast((entry) => entry.startsWith('Program log: Error: '))
        ?.slice('Program log: Error: '.length).trim()
    throw new TransactionSimulationError(explanation || `Solana rejected the transaction (${JSON.stringify(simulationError)}).`)
  }
  const fee = await connection.getFeeForMessage(transaction.message, 'confirmed')
  if (fee.value === null) throw new Error('The network fee could not be determined. Refresh and try again.')
  if (signers?.length) transaction.sign(signers)
  return {
    transaction: Buffer.from(transaction.serialize()).toString('base64'),
    feePayer: transaction.message.staticAccountKeys[0].toBase58(),
    feeLamports: String(fee.value),
    feePayerLamportChange: simulatedPayerLamportChange(simulation.value),
    blockhash: transaction.message.recentBlockhash,
    lastValidBlockHeight,
    minContextSlot,
    cluster: 'solana:devnet',
  }
}

function simulatedPayerLamportChange(simulation: object): string | undefined {
  // Newer Devnet nodes report both balances for the same simulation. The payer is account zero.
  if (!('preBalances' in simulation) || !Array.isArray(simulation.preBalances) ||
      !('postBalances' in simulation) || !Array.isArray(simulation.postBalances) ||
      simulation.preBalances.length !== simulation.postBalances.length) return undefined
  const [before] = simulation.preBalances
  const [after] = simulation.postBalances
  if (!Number.isSafeInteger(before) || !Number.isSafeInteger(after) || before < 0 || after < 0) return undefined
  return (BigInt(after) - BigInt(before)).toString()
}
