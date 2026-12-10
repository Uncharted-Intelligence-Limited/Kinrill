import { Connection, PublicKey, TransactionMessage, VersionedTransaction } from '@solana/web3.js'
import type { AddressLookupTableAccount, Signer, TransactionInstruction } from '@solana/web3.js'

const rpc = process.env.SOLANA_RPC_URL?.trim() || 'https://api.devnet.solana.com'
export const connection = new Connection(rpc, 'confirmed')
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

export type PreparedTransaction = Awaited<ReturnType<typeof prepareTransaction>>

export class TransactionSimulationError extends Error {
  constructor(message: string) {
    super(message)
    this.name = 'TransactionSimulationError'
  }
}

export async function refreshUnsignedTransaction<T extends PreparedTransaction>(previous: T): Promise<T> {
  await verifyDevnet()
  const transaction = VersionedTransaction.deserialize(Buffer.from(previous.transaction, 'base64'))
  if (transaction.signatures.length !== 1 || transaction.signatures[0].some((byte) => byte !== 0) ||
      transaction.message.staticAccountKeys[0].toBase58() !== previous.feePayer) {
    throw new Error('Only an unsigned transaction with the original fee payer can be refreshed.')
  }
  const { context, value } = await connection.getLatestBlockhashAndContext('confirmed')
  transaction.message.recentBlockhash = value.blockhash
  return {
    ...previous,
    ...await simulatePreparedTransaction(transaction, context.slot, value.lastValidBlockHeight),
  }
}

async function simulatePreparedTransaction(
  transaction: VersionedTransaction, minContextSlot: number, lastValidBlockHeight: number, signers?: Signer[],
) {
  if (transaction.serialize().length > 1232) throw new Error('This transaction is too large to execute in one step.')
  const [simulation, fee] = await Promise.all([
    connection.simulateTransaction(transaction, { sigVerify: false, commitment: 'confirmed', minContextSlot }),
    connection.getFeeForMessage(transaction.message, 'confirmed'),
  ])
  if (simulation.value.err) {
    const explanation = simulation.value.logs?.findLast((entry) => entry.includes('Error Message:'))
      ?.split('Error Message:').at(-1)?.trim()
      || simulation.value.logs?.findLast((entry) => entry.startsWith('Program log: Error: '))
        ?.slice('Program log: Error: '.length).trim()
    throw new TransactionSimulationError(explanation || `Solana rejected the transaction (${JSON.stringify(simulation.value.err)}).`)
  }
  if (fee.value === null) throw new Error('The network fee could not be determined. Refresh and try again.')
  if (signers?.length) transaction.sign(signers)
  return {
    transaction: Buffer.from(transaction.serialize()).toString('base64'),
    feePayer: transaction.message.staticAccountKeys[0].toBase58(),
    feeLamports: String(fee.value),
    blockhash: transaction.message.recentBlockhash,
    lastValidBlockHeight,
    minContextSlot,
    cluster: 'solana:devnet',
  }
}
