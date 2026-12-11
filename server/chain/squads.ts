import { createHash } from 'node:crypto'
import { getBase58Decoder } from '@solana/kit'
import { ASSOCIATED_TOKEN_PROGRAM_ID, createAssociatedTokenAccountIdempotentInstruction, createTransferCheckedInstruction, getAssociatedTokenAddressSync, NATIVE_MINT, TOKEN_PROGRAM_ID, unpackAccount } from '@solana/spl-token'
import * as squads from '@sqds/multisig'
import BN from 'bn.js'
import { Keypair, PublicKey, SYSVAR_CLOCK_PUBKEY, SystemProgram, TransactionMessage } from '@solana/web3.js'
import type { AccountInfo, TransactionInstruction } from '@solana/web3.js'
import type { SpendingLimit, SpendingPeriod } from './types.ts'
import { MEMO_PROGRAM, USDC_MINT, USDC_DECIMALS, YIELD_SHARE_MEMO } from './types.ts'
import { connection, type TransactionPlan } from './transactions.ts'

export const vaultIndexes = { spending: 0, savings: 1, credit: 2 } as const
export type VaultName = keyof typeof vaultIndexes
const vaultLabels = ['Spending vault', 'Savings vault', 'Credit vault']
const stableMint = new PublicKey(USDC_MINT)
const kaminoProgram = new PublicKey('KLend2g3cP87fffoy8q1mQqGKjrxjC8boSyAYavgmjD')
const fullPosition = (1n << 64n) - 1n
const kaminoActions: Record<string, 'deposit' | 'withdraw' | 'borrow' | 'repay'> = {
  d8e0bf1bcc9766af: 'deposit', eb34779895c51407: 'withdraw', a1808ff5abc7c206: 'borrow', '74aed54cb435d290': 'repay',
}
const kaminoSetup = new Map(Object.entries({
  refresh_reserve: 'Refresh Kamino reserve', refresh_obligation: 'Refresh Kamino position',
  init_user_metadata: 'Initialize Kamino wallet metadata', init_obligation: 'Initialize Kamino position',
  init_obligation_farms_for_reserve: 'Initialize Kamino farm account',
  refresh_obligation_farms_for_reserve: 'Refresh Kamino farm account',
}).map(([name, label]) => [createHash('sha256').update(`global:${name}`).digest('hex').slice(0, 16), label]))
const allowancePeriods = ['One-time', 'Every day', 'Every 7 days', 'Every 30 days']

export function getVault(multisigPda: PublicKey, vault: VaultName) {
  return squads.getVaultPda({ multisigPda, index: vaultIndexes[vault] })[0]
}

export function getUsdcAccount(owner: PublicKey) {
  return getAssociatedTokenAddressSync(stableMint, owner, true, TOKEN_PROGRAM_ID)
}

export async function readWalletFunds(owner: PublicKey) {
  const associatedUsdc = getUsdcAccount(owner)
  const [wallet, token] = await connection.getMultipleAccountsInfo([owner, associatedUsdc], 'confirmed')
  const usdc = token ? unpackAccount(associatedUsdc, token, TOKEN_PROGRAM_ID) : null
  if (usdc && (!usdc.owner.equals(owner) || !usdc.mint.equals(stableMint))) throw new Error('The wallet USDC account could not be verified.')
  return { address: owner.toBase58(), cluster: 'solana:devnet', solLamports: BigInt(wallet?.lamports ?? 0),
    usdc: usdc?.amount ?? 0n, usdcFrozen: usdc?.isFrozen ?? false }
}

export async function loadSquad(multisigPda: PublicKey, commitment: 'confirmed' | 'finalized' = 'confirmed') {
  return decodeSquad(multisigPda, await connection.getAccountInfo(multisigPda, commitment))
}

function decodeSquad(multisigPda: PublicKey, info: AccountInfo<Buffer> | null) {
  if (!info || info.data.length < 8 || !info.owner.equals(squads.PROGRAM_ID) ||
    !info.data.subarray(0, 8).every((byte, index) => byte === squads.generated.multisigDiscriminator[index])) {
    throw new Error('This address is not a Devnet Squads account.')
  }
  const [account] = squads.accounts.Multisig.fromAccountInfo(info)
  const [derived] = squads.getMultisigPda({ createKey: account.createKey })
  if (!derived.equals(multisigPda)) throw new Error('The family account address could not be verified.')
  return account
}

export async function createFamily(payer: PublicKey) {
  const [programConfigPda] = squads.getProgramConfigPda({})
  const { treasury } = await squads.accounts.ProgramConfig.fromAccountAddress(connection, programConfigPda)
  const createKey = Keypair.generate()
  const [multisigPda] = squads.getMultisigPda({ createKey: createKey.publicKey })
  const instruction = squads.instructions.multisigCreateV2({
    treasury, creator: payer, multisigPda, createKey: createKey.publicKey,
    configAuthority: null, threshold: 1, timeLock: 0, rentCollector: payer,
    members: [{ key: payer, permissions: squads.types.Permissions.all() }],
    memo: 'Kinrill',
  })
  return { multisigPda, plan: { payer, instructions: [instruction], signers: [createKey] } satisfies TransactionPlan }
}

export async function readFamily(multisigPda: PublicKey) {
  const [squad, assets, limits] = await Promise.all([
    loadSquad(multisigPda), readVaultBalances(multisigPda), readLimits(multisigPda),
  ])
  const proposals = await readProposals(multisigPda, BigInt(squad.staleTransactionIndex.toString()), limits)
  const administrators = administratorMembers(squad).map(({ key }) => key.toBase58())
  return { ...assets, limits, proposals, administrators, threshold: squad.threshold }
}

async function activeProposals(multisigPda: PublicKey, staleIndex: bigint) {
  const accounts = await connection.getProgramAccounts(squads.PROGRAM_ID, {
    commitment: 'confirmed', filters: [
      { memcmp: { offset: 0, bytes: getBase58Decoder().decode(Uint8Array.from(squads.generated.proposalDiscriminator)) } },
      { memcmp: { offset: 8, bytes: multisigPda.toBase58() } },
    ],
  })
  return accounts.map(({ account }) => squads.accounts.Proposal.fromAccountInfo(account)[0])
    .filter((proposal) => proposal.status.__kind === 'Approved' ||
      (proposal.status.__kind === 'Active' && BigInt(proposal.transactionIndex.toString()) > staleIndex))
    .sort((first, second) => Number(BigInt(second.transactionIndex.toString()) - BigInt(first.transactionIndex.toString())))
}

async function readProposals(multisigPda: PublicKey, staleIndex: bigint, limits: SpendingLimit[]) {
  const pending = await activeProposals(multisigPda, staleIndex)
  const records: StoredProposal[] = []
  for (let offset = 0; offset < pending.length && records.length < 16; offset += 16) {
    const batch = pending.slice(offset, offset + 16)
    const transactionAccounts = await connection.getMultipleAccountsInfo(batch.map((proposal) =>
      squads.getTransactionPda({ multisigPda, index: BigInt(proposal.transactionIndex.toString()) })[0]), 'confirmed')
    for (const [index, proposal] of batch.entries()) {
      const transaction = transactionAccounts[index]
      const proposalIndex = BigInt(proposal.transactionIndex.toString())
      const record: StoredProposal = { proposal, address: squads.getProposalPda({ multisigPda, transactionIndex: proposalIndex })[0].toBase58() }
      if (transaction?.owner.equals(squads.PROGRAM_ID)) {
        try {
          if (hasDiscriminator(transaction.data, squads.generated.configTransactionDiscriminator)) {
            if (proposalIndex <= staleIndex) continue
            const [config] = squads.accounts.ConfigTransaction.fromAccountInfo(transaction)
            if (config.multisig.equals(multisigPda) && BigInt(config.index.toString()) === proposalIndex) record.config = config
          } else if (hasDiscriminator(transaction.data, squads.generated.vaultTransactionDiscriminator)) {
            const [vault] = squads.accounts.VaultTransaction.fromAccountInfo(transaction)
            if (vault.multisig.equals(multisigPda) && BigInt(vault.index.toString()) === proposalIndex) record.vault = vault
          }
          if (record.config || record.vault) record.reviewHash = proposalHash(transaction.data)
        } catch {
          // Leave malformed or unsupported records available for rejection or cancellation.
        }
      }
      records.push(record)
      if (records.length === 16) break
    }
  }
  const receivers = await resolveUsdcReceivers(records.flatMap(({ vault }) => vault ? [vault.message] : []))
  return records.map((record) => describeProposal(record, receivers, limits))
}

type StoredProposal = {
  proposal: squads.generated.Proposal
  address: string
  reviewHash?: string
  config?: squads.generated.ConfigTransaction
  vault?: squads.generated.VaultTransaction
}
type VaultMessage = squads.generated.VaultTransaction['message']
type VaultInstruction = VaultMessage['instructions'][number]

function describeProposal({ proposal, address, reviewHash, config, vault }: StoredProposal, receivers: Map<string, PublicKey>, limits: SpendingLimit[]) {
  let description = 'Proposal details are unavailable.'
  let complete = false
  if (config) {
    description = config.actions.map((action) => describeConfigAction(action, limits)).join('\n')
    complete = config.actions.length > 0
  } else if (vault) {
    ({ description, complete } = describeVaultAction(vault, receivers))
  }
  return { index: proposal.transactionIndex.toString(), status: proposal.status.__kind, address, reviewHash: complete ? reviewHash : undefined,
    approved: proposal.approved.map((key) => key.toBase58()),
    rejected: proposal.rejected.map((key) => key.toBase58()),
    cancelled: proposal.cancelled.map((key) => key.toBase58()), description }
}

function describeConfigAction(action: squads.generated.ConfigAction, limits: SpendingLimit[]): string {
  switch (action.__kind) {
    case 'AddMember': {
      const permissions = Object.entries(squads.types.Permission)
        .filter(([, permission]) => squads.types.Permissions.has(action.newMember.permissions, permission))
        .map(([name]) => name.toLowerCase())
      return `Add member ${action.newMember.key.toBase58()}\nPermissions: ${permissions.join(', ') || 'none'}`
    }
    case 'RemoveMember': return `Remove member ${action.oldMember.toBase58()}`
    case 'ChangeThreshold': return `Set approval threshold to ${action.newThreshold}`
    case 'SetTimeLock': return `Set execution delay to ${action.newTimeLock} seconds`
    case 'SetRentCollector': return `Set rent collector to ${action.newRentCollector?.toBase58() ?? 'none'}`
    case 'RemoveSpendingLimit': {
      const address = action.spendingLimit.toBase58()
      const affected = limits.filter((limit) => limit.address === address).map((limit) => limit.member)
      return [`Remove allowance ${address}`, affected.length ? `Wallets losing access: ${affected.join(', ')}` : null].filter(Boolean).join('\n')
    }
    case 'AddSpendingLimit': {
      const quantity = BigInt(action.amount.toString())
      const amount = action.mint.equals(stableMint) ? `${decimalUnits(quantity, USDC_DECIMALS)} USDC` :
        action.mint.equals(PublicKey.default) ? `${decimalUnits(quantity, 9)} SOL` : `${quantity} base units of ${action.mint.toBase58()}`
      const vault = vaultLabels[action.vaultIndex] ?? `Vault ${action.vaultIndex}`
      return [`Set spending allowance from ${vault}`, `${amount} · ${allowancePeriods[action.period]}`,
        `Wallets: ${action.members.map((member) => member.toBase58()).join(', ')}`,
        action.destinations.length ? `Approved recipients:\n${action.destinations.map((key) => key.toBase58()).join('\n')}` : 'Any recipient is allowed.',
      ].join('\n')
    }
  }
}

function isTransferChecked(message: VaultMessage, ix: VaultInstruction) {
  return message.accountKeys[ix.programIdIndex]?.equals(TOKEN_PROGRAM_ID) && ix.data.length === 10 && ix.data[0] === 12
}

function isUsdcTransfer(message: VaultMessage, ix: VaultInstruction) {
  return isTransferChecked(message, ix) && ix.data[9] === USDC_DECIMALS &&
    message.accountKeys[ix.accountIndexes[1]]?.equals(stableMint)
}

async function resolveUsdcReceivers(messages: VaultMessage[]) {
  const receivers = new Map<string, PublicKey>()
  const destinations = new Map<string, PublicKey>()
  for (const message of messages) {
    for (const ix of message.instructions) {
      if (isUsdcTransfer(message, ix)) {
        const destination = message.accountKeys[ix.accountIndexes[2]]
        if (destination) destinations.set(destination.toBase58(), destination)
      } else if (message.accountKeys[ix.programIdIndex]?.equals(ASSOCIATED_TOKEN_PROGRAM_ID) &&
          (ix.data.length === 0 || (ix.data.length === 1 && (ix.data[0] === 0 || ix.data[0] === 1)))) {
        const [, ata, owner, mint, system, token] = Array.from(ix.accountIndexes, (index) => message.accountKeys[index])
        if (owner && ata && mint?.equals(stableMint) && system?.equals(SystemProgram.programId) &&
            token?.equals(TOKEN_PROGRAM_ID) && getUsdcAccount(owner).equals(ata)) receivers.set(ata.toBase58(), owner)
      }
    }
  }
  const unresolved = [...destinations].filter(([address]) => !receivers.has(address))
  for (let offset = 0; offset < unresolved.length; offset += 100) {
    const batch = unresolved.slice(offset, offset + 100)
    const accounts = await connection.getMultipleAccountsInfo(batch.map(([, key]) => key), 'confirmed').catch(() => [])
    for (const [index, account] of accounts.entries()) {
      if (!account) continue
      const [address, key] = batch[index]
      try {
        const token = unpackAccount(key, account, TOKEN_PROGRAM_ID)
        if (token.mint.equals(stableMint) && getUsdcAccount(token.owner).equals(key)) receivers.set(address, token.owner)
      } catch {
        // A missing or invalid account can still be shown as the explicit destination in the proposal.
      }
    }
  }
  return receivers
}

function hasEarningsMemo(vault: squads.generated.VaultTransaction) {
  return vault.message.instructions.some((ix) => vault.message.accountKeys[ix.programIdIndex]?.equals(MEMO_PROGRAM) &&
    Buffer.from(ix.data).toString() === YIELD_SHARE_MEMO)
}

function describeVaultAction(vault: squads.generated.VaultTransaction, receivers: Map<string, PublicKey>) {
  const familyAccounts = new Map((Object.keys(vaultIndexes) as VaultName[]).map((name) =>
    [getUsdcAccount(getVault(vault.multisig, name)).toBase58(), vaultLabels[vaultIndexes[name]]]))
  const instructions = vault.message.instructions.map((ix) => {
    const program = vault.message.accountKeys[ix.programIdIndex]
    const accounts = Array.from(ix.accountIndexes, (index) => vault.message.accountKeys[index])
    const data = Buffer.from(ix.data)
    if (!program || accounts.some((account) => !account)) return null
    if (isTransferChecked(vault.message, ix)) {
      const destination = accounts[2]?.toBase58()
      const mint = accounts[1]?.toBase58()
      if (!mint || !destination) return null
      const amount = data.readBigUInt64LE(1)
      const tokenAccount = `token account ${destination}`
      if (isUsdcTransfer(vault.message, ix)) {
        const recipient = familyAccounts.get(destination) ?? receivers.get(destination)?.toBase58()
        return `Transfer ${decimalUnits(amount, USDC_DECIMALS)} USDC to ${recipient ?? tokenAccount}`
      }
      return `Transfer ${amount} base units of ${mint} to ${tokenAccount}`
    }
    if (program.equals(SystemProgram.programId) && data.length === 12 && data.readUInt32LE(0) === 2) {
      const [source, recipient] = accounts
      if (!source || !recipient) return null
      const sol = decimalUnits(data.readBigUInt64LE(4), 9)
      if (recipient.equals(getAssociatedTokenAddressSync(NATIVE_MINT, source, true))) {
        return `Fund wrapped SOL account ${recipient.toBase58()} with ${sol} SOL`
      }
      return `Transfer ${sol} SOL to ${recipient.toBase58()}`
    }
    if (program.equals(ASSOCIATED_TOKEN_PROGRAM_ID) && (data.length === 0 || (data.length === 1 && (data[0] === 0 || data[0] === 1)))) {
      const [payer, account, owner, mint, system, token] = accounts
      if (!payer || !account || !owner || !mint || !system?.equals(SystemProgram.programId) || !token?.equals(TOKEN_PROGRAM_ID) ||
          !getAssociatedTokenAddressSync(mint, owner, true).equals(account)) return null
      const asset = mint.equals(stableMint) ? 'USDC' : mint.equals(NATIVE_MINT) ? 'wrapped SOL' : mint.toBase58()
      return `Set up ${asset} token account for ${owner.toBase58()} if needed · rent paid by ${payer.toBase58()}`
    }
    if (program.equals(TOKEN_PROGRAM_ID) && data.length === 1) {
      if (data[0] === 17 && accounts.length === 1) return `Sync wrapped SOL account ${accounts[0].toBase58()}`
      if (data[0] === 9 && accounts.length >= 3) return `Close token account ${accounts[0].toBase58()} and send its SOL to ${accounts[1].toBase58()}`
    }
    if (program.equals(MEMO_PROGRAM)) return 'Include a transaction memo'
    if (program.equals(kaminoProgram)) {
      const tag = data.subarray(0, 8).toString('hex')
      const action = kaminoActions[tag]
      if (action && data.length === 16) {
        return describeKaminoAmount(action, data.readBigUInt64LE(8), accounts[action === 'repay' ? 4 : 5])[0] ?? null
      }
      return kaminoSetup.get(tag) ?? null
    }
    return null
  })
  const vaultLabel = vaultLabels[vault.vaultIndex] ?? `Vault ${vault.vaultIndex}`
  const usesLookups = vault.message.addressTableLookups.length > 0
  const description = [hasEarningsMemo(vault) ? 'Move redeemed earnings to family spending' : null,
    `${vaultLabel} · ${vault.creator.toBase58()}`,
    usesLookups ? 'This proposal uses an address lookup table.' : null,
    ...instructions.map((line, index) => line ?? `Instruction ${index + 1} on ${
      vault.message.accountKeys[vault.message.instructions[index].programIdIndex]?.toBase58() ?? 'a lookup table program'}`),
  ].filter(Boolean).join('\n')
  return { description, complete: !usesLookups && instructions.length > 0 && instructions.every((line) => line !== null) }
}

function describeKaminoAmount(action: (typeof kaminoActions)[string], amount: bigint, mint: PublicKey | undefined) {
  if (mint?.equals(stableMint)) {
    const usdc = `${decimalUnits(amount, USDC_DECIMALS)} USDC`
    switch (action) {
      case 'deposit': return [`Supply ${usdc} to Kamino`]
      case 'borrow': return [`Borrow ${usdc} from Kamino into Credit`]
      case 'repay': return [amount === fullPosition ? 'Repay the full Kamino USDC debt from Credit' : `Repay up to ${usdc} from Credit`]
      case 'withdraw': return [amount === fullPosition ? 'Redeem all USDC savings from Kamino' : `Redeem Kamino USDC savings (${amount} collateral base units)`]
    }
  }
  if (mint?.equals(NATIVE_MINT)) {
    if (action === 'deposit') return [`Post ${decimalUnits(amount, 9)} SOL as Kamino collateral`]
    if (action === 'withdraw') return [amount === fullPosition ? 'Withdraw all SOL collateral from Kamino' : `Withdraw SOL collateral (${amount} collateral base units)`]
  }
  return []
}

function decimalUnits(amount: bigint, decimals: number) {
  const padded = amount.toString().padStart(decimals + 1, '0')
  const fraction = padded.slice(-decimals).replace(/0+$/, '')
  return [padded.slice(0, -decimals), fraction].filter(Boolean).join('.')
}

async function readVaultBalances(multisigPda: PublicKey) {
  const spending = getVault(multisigPda, 'spending')
  const savings = getVault(multisigPda, 'savings')
  const credit = getVault(multisigPda, 'credit')
  const [spendingAta, savingsAta, creditAta] = [spending, savings, credit].map(getUsdcAccount)
  const [spendingTokens, savingsTokens, creditTokens, spendingSol, savingsSol, creditSol, clock] =
    await connection.getMultipleAccountsInfo([spendingAta, savingsAta, creditAta, spending, savings, credit, SYSVAR_CLOCK_PUBKEY], 'confirmed')
  const savingsLamports = BigInt(savingsSol?.lamports ?? 0)
  const creditLamports = BigInt(creditSol?.lamports ?? 0)
  return {
    spending: spendingTokens ? unpackAccount(spendingAta, spendingTokens, TOKEN_PROGRAM_ID).amount : 0n,
    savings: savingsTokens ? unpackAccount(savingsAta, savingsTokens, TOKEN_PROGRAM_ID).amount : 0n,
    credit: creditTokens ? unpackAccount(creditAta, creditTokens, TOKEN_PROGRAM_ID).amount : 0n,
    savingsSol: savingsLamports,
    creditSol: creditLamports,
    liquidSol: BigInt(spendingSol?.lamports ?? 0) + savingsLamports + creditLamports,
    chainTime: clock ? Number(clock.data.readBigInt64LE(32)) : null,
  }
}

export async function readLimits(multisigPda: PublicKey): Promise<SpendingLimit[]> {
  const raw = await connection.getProgramAccounts(squads.PROGRAM_ID, {
    commitment: 'confirmed',
    filters: [
      { memcmp: { offset: 0, bytes: getBase58Decoder().decode(Uint8Array.from(squads.generated.spendingLimitDiscriminator)) } },
      { memcmp: { offset: 8, bytes: multisigPda.toBase58() } },
    ],
  })
  return raw.flatMap(({ pubkey, account }) => {
    const [state] = squads.accounts.SpendingLimit.fromAccountInfo(account)
    const [derived] = squads.getSpendingLimitPda({ multisigPda, createKey: state.createKey })
    if (!derived.equals(pubkey) || !state.multisig.equals(multisigPda) ||
      !state.mint.equals(stableMint) || state.vaultIndex !== vaultIndexes.spending) return []
    return state.members.map((member) => ({
      address: pubkey.toBase58(), member: member.toBase58(),
      destinations: state.destinations.map((destination) => destination.toBase58()),
      amount: BigInt(state.amount.toString()), remaining: BigInt(state.remainingAmount.toString()),
      lastReset: Number(state.lastReset.toString()), period: squads.generated.Period[state.period] as SpendingPeriod,
    }))
  })
}

export async function fundVault(payer: PublicKey, multisigPda: PublicKey, vault: VaultName, amount: bigint): Promise<TransactionPlan> {
  await loadSquad(multisigPda)
  const owner = getVault(multisigPda, vault)
  return { payer, instructions: usdcTransfer(payer, payer, owner, amount) }
}

export async function fundVaultWithSol(payer: PublicKey, multisigPda: PublicKey, vault: 'savings' | 'credit', lamports: bigint): Promise<TransactionPlan> {
  await loadSquad(multisigPda)
  return { payer, instructions: [SystemProgram.transfer({ fromPubkey: payer, toPubkey: getVault(multisigPda, vault), lamports })] }
}

export function usdcTransfer(payer: PublicKey, sourceOwner: PublicKey, recipient: PublicKey, amount: bigint) {
  const destination = getUsdcAccount(recipient)
  return [
    createAssociatedTokenAccountIdempotentInstruction(payer, destination, recipient, stableMint),
    createTransferCheckedInstruction(getUsdcAccount(sourceOwner), stableMint, destination, sourceOwner, amount, USDC_DECIMALS),
  ]
}

export function paymentRequestMemo(owner: PublicKey, requestId: string) {
  return {
    programId: MEMO_PROGRAM,
    keys: [{ pubkey: owner, isSigner: true, isWritable: false }],
    data: Buffer.from(`Kinrill request ${requestId}`),
  }
}

export async function requireUnsubmittedPaymentReservation(family: PublicKey, index: bigint, marker: string | undefined, minContextSlot: number) {
  const [proposalAddress] = squads.getProposalPda({ multisigPda: family, transactionIndex: index })
  const [transactionAddress] = squads.getTransactionPda({ multisigPda: family, index })
  const [familyInfo, proposal, transaction] = await connection.getMultipleAccountsInfo(
    [family, proposalAddress, transactionAddress], { commitment: 'finalized', minContextSlot },
  )
  const current = BigInt(decodeSquad(family, familyInfo).transactionIndex.toString())
  if (current < index && !proposal && !transaction) return

  // A still-readable transaction at the original index can prove that another operation took that index.
  // Missing accounts after the index was consumed give no proof about what executed and was later closed.
  if (current >= index && transaction?.owner.equals(squads.PROGRAM_ID)) {
    if (hasDiscriminator(transaction.data, squads.generated.configTransactionDiscriminator)) {
      const [config] = squads.accounts.ConfigTransaction.fromAccountInfo(transaction)
      if (config.multisig.equals(family) && BigInt(config.index.toString()) === index) return
    } else if (marker && hasDiscriminator(transaction.data, squads.generated.vaultTransactionDiscriminator)) {
      const [vault] = squads.accounts.VaultTransaction.fromAccountInfo(transaction)
      const memo = paymentRequestMemo(getVault(family, 'spending'), marker).data
      if (vault.multisig.equals(family) && BigInt(vault.index.toString()) === index && vault.message.addressTableLookups.length === 0 &&
          !vault.message.instructions.some((ix) => vault.message.accountKeys[ix.programIdIndex]?.equals(MEMO_PROGRAM) &&
            Buffer.from(ix.data).equals(memo))) return
    }
  }
  throw new Error(`Could not rule out an earlier payment proposal at #${index}. Check the family’s proposals or Activity before trying again.`)
}

export async function readRequestedPayment(family: PublicKey, index: bigint, payer: PublicKey, recipient: PublicKey,
  amount: bigint, requestId: string) {
  const [proposalAddress] = squads.getProposalPda({ multisigPda: family, transactionIndex: index })
  const [transactionAddress] = squads.getTransactionPda({ multisigPda: family, index })
  const [proposalInfo, transactionInfo] = await connection.getMultipleAccountsInfo([proposalAddress, transactionAddress], 'finalized')
  if (!proposalInfo && !transactionInfo) {
    const account = await loadSquad(family, 'finalized')
    return { status: BigInt(account.transactionIndex.toString()) < index ? 'waiting' : 'unavailable' }
  }
  if (!proposalInfo?.owner.equals(squads.PROGRAM_ID) || !transactionInfo?.owner.equals(squads.PROGRAM_ID) ||
      !hasDiscriminator(proposalInfo.data, squads.generated.proposalDiscriminator) ||
      !hasDiscriminator(transactionInfo.data, squads.generated.vaultTransactionDiscriminator)) {
    return { status: 'unavailable' }
  }
  const [proposal] = squads.accounts.Proposal.fromAccountInfo(proposalInfo)
  const [transaction] = squads.accounts.VaultTransaction.fromAccountInfo(transactionInfo)
  const owner = getVault(family, 'spending')
  const expected = [...usdcTransfer(owner, owner, recipient, amount), paymentRequestMemo(owner, requestId)]
  const message = transaction.message
  if (!proposal.multisig.equals(family) || BigInt(proposal.transactionIndex.toString()) !== index ||
      !transaction.multisig.equals(family) || BigInt(transaction.index.toString()) !== index ||
      !transaction.creator.equals(payer) || transaction.vaultIndex !== vaultIndexes.spending ||
      transaction.ephemeralSignerBumps.length !== 0 || message.addressTableLookups.length !== 0 ||
      message.instructions.length !== expected.length ||
      !expected.every((ix, position) => {
        const compiled = message.instructions[position]
        return message.accountKeys[compiled.programIdIndex]?.equals(ix.programId) &&
          Buffer.from(compiled.data).equals(ix.data) && compiled.accountIndexes.length === ix.keys.length &&
          ix.keys.every(({ pubkey }, offset) => message.accountKeys[compiled.accountIndexes[offset]]?.equals(pubkey))
      })) {
    return { status: 'unavailable' }
  }
  const proposalDetails = { proposal: proposalAddress.toBase58() }
  switch (proposal.status.__kind) {
    case 'Executed': return { ...proposalDetails, status: 'paid' }
    case 'Rejected': return { ...proposalDetails, status: 'rejected' }
    case 'Cancelled': return { ...proposalDetails, status: 'cancelled' }
    case 'Approved':
    case 'Executing': return { ...proposalDetails, status: 'approved' }
    case 'Draft':
    case 'Active': {
      const account = await loadSquad(family, 'finalized')
      return { ...proposalDetails, status: index <= BigInt(account.staleTransactionIndex.toString()) ? 'stale' : 'voting' }
    }
  }
}

export async function buildLimitChange(input: {
  payer: PublicKey; multisigPda: PublicKey; member: PublicKey; destinations: PublicKey[];
  amount: bigint; period: SpendingPeriod; replace?: PublicKey;
}) {
  const { payer, multisigPda } = input
  const destinations = [...new Map(input.destinations.map((key) => [key.toBase58(), key])).values()]
  if (!destinations.length) throw new Error('Add at least one approved recipient address.')
  const createKey = Keypair.generate().publicKey
  const [spendingLimit] = squads.getSpendingLimitPda({ multisigPda, createKey })
  const actions: squads.generated.ConfigAction[] = [{
    __kind: 'AddSpendingLimit', createKey, vaultIndex: vaultIndexes.spending, mint: stableMint,
    amount: new BN(input.amount.toString()), period: squads.generated.Period[input.period], members: [input.member], destinations,
  }]
  const targets = [spendingLimit]
  if (input.replace) {
    // Create the new account before Squads closes the old one and credits its rent back.
    actions.push({ __kind: 'RemoveSpendingLimit', spendingLimit: input.replace })
    targets.push(input.replace)
  }
  return buildConfig(payer, multisigPda, actions, targets)
}

export function revokeLimits(payer: PublicKey, multisigPda: PublicKey, spendingLimits: PublicKey[]) {
  return buildConfig(payer, multisigPda, spendingLimits.map((spendingLimit) => ({ __kind: 'RemoveSpendingLimit', spendingLimit })), spendingLimits)
}

export async function addAdministrator(payer: PublicKey, multisigPda: PublicKey, newAdministrator: PublicKey) {
  const account = await loadSquad(multisigPda)
  if (account.members.some(({ key }) => key.equals(newAdministrator))) throw new Error('This wallet already has administrator access.')
  const actions: squads.generated.ConfigAction[] = [{
    __kind: 'AddMember', newMember: { key: newAdministrator, permissions: squads.types.Permissions.all() },
  }]
  if (account.threshold < 2) actions.push({ __kind: 'ChangeThreshold', newThreshold: 2 })
  return buildConfig(payer, multisigPda, actions, [], account)
}

export async function removeAdministrator(payer: PublicKey, multisigPda: PublicKey, removed: PublicKey,
  currentThreshold: number, remainingThreshold: number) {
  const account = await loadSquad(multisigPda)
  requireAdministrator(account, payer)
  const administrators = administratorMembers(account)
  if (!administrators.some(({ key }) => key.equals(removed))) throw new Error('This wallet is no longer an administrator.')
  if (administrators.length === 1) throw new Error('Add another administrator before removing the last one.')
  const threshold = Math.min(account.threshold, administrators.length - 1)
  if (account.threshold !== currentThreshold || threshold !== remainingThreshold) throw new Error('The approval requirements changed. Refresh and review them again.')
  const actions: squads.generated.ConfigAction[] = [{ __kind: 'RemoveMember', oldMember: removed }]
  if (threshold !== account.threshold) actions.push({ __kind: 'ChangeThreshold', newThreshold: threshold })
  return buildConfig(payer, multisigPda, actions, [], account)
}

export async function changeApprovalThreshold(payer: PublicKey, multisigPda: PublicKey, currentThreshold: number, threshold: number) {
  const account = await loadSquad(multisigPda)
  requireAdministrator(account, payer)
  if (account.threshold !== currentThreshold) throw new Error('The approval requirements changed. Refresh and review them again.')
  if (!Number.isInteger(threshold) || threshold < 1 || threshold > administratorMembers(account).length || threshold === currentThreshold) {
    throw new Error('Choose a different approval count within the current administrator list.')
  }
  return buildConfig(payer, multisigPda, [{ __kind: 'ChangeThreshold', newThreshold: threshold }], [], account)
}

async function buildConfig(
  payer: PublicKey, multisigPda: PublicKey, actions: squads.generated.ConfigAction[], spendingLimits: PublicKey[],
  snapshot?: squads.generated.Multisig,
): Promise<TransactionPlan & { deferredIndex?: bigint }> {
  const account = snapshot ?? await loadSquad(multisigPda)
  requireAdministrator(account, payer)
  const transactionIndex = BigInt(account.transactionIndex.toString()) + 1n
  const immediate = account.threshold === 1 && account.timeLock === 0
  const instructions = [
    squads.instructions.configTransactionCreate({ multisigPda, transactionIndex, creator: payer, actions, memo: 'Kinrill' }),
    squads.instructions.proposalCreate({ multisigPda, transactionIndex, creator: payer }),
    squads.instructions.proposalApprove({ multisigPda, transactionIndex, member: payer }),
  ]
  if (immediate) instructions.push(squads.instructions.configTransactionExecute({
    multisigPda, transactionIndex, member: payer, rentPayer: payer, spendingLimits,
  }))
  return { payer, instructions, deferredIndex: immediate ? undefined : transactionIndex }
}

export function payWithAllowance(payer: PublicKey, multisigPda: PublicKey, spendingLimit: PublicKey, recipient: PublicKey, amount: bigint): TransactionPlan {
  const vault = getVault(multisigPda, 'spending')
  const destinationTokenAccount = getUsdcAccount(recipient)
  return { payer, instructions: [
    createAssociatedTokenAccountIdempotentInstruction(payer, destinationTokenAccount, recipient, stableMint),
    squads.generated.createSpendingLimitUseInstruction({
      multisig: multisigPda, member: payer, spendingLimit, vault, destination: recipient,
      systemProgram: SystemProgram.programId, mint: stableMint, vaultTokenAccount: getUsdcAccount(vault),
      destinationTokenAccount, tokenProgram: TOKEN_PROGRAM_ID,
    }, { args: { amount: new BN(amount.toString()), decimals: USDC_DECIMALS, memo: 'Kinrill payment' } }),
  ] }
}

export async function proposeVaultAction(
  payer: PublicKey, multisigPda: PublicKey, vault: VaultName, instructions: TransactionInstruction[], memo: string,
  shareEarnings = false,
) {
  const account = await loadSquad(multisigPda)
  requireAdministrator(account, payer)
  const transactionIndex = BigInt(account.transactionIndex.toString()) + 1n
  if (vault === 'savings') {
    const staleIndex = BigInt(account.staleTransactionIndex.toString())
    const active = (await activeProposals(multisigPda, staleIndex)).map((proposal) => BigInt(proposal.transactionIndex.toString()))
    for (let offset = 0; offset < active.length; offset += 100) {
      const proposals = await connection.getMultipleAccountsInfo(active.slice(offset, offset + 100).map((index) =>
        squads.getTransactionPda({ multisigPda, index })[0]), 'confirmed')
      for (const record of proposals) {
        if (!record?.owner.equals(squads.PROGRAM_ID) || !hasDiscriminator(record.data, squads.generated.vaultTransactionDiscriminator)) continue
        const [pending] = squads.accounts.VaultTransaction.fromAccountInfo(record)
        if (pending.vaultIndex === vaultIndexes.savings && (shareEarnings || hasEarningsMemo(pending))) {
          throw new Error('Resolve the pending Savings proposal before moving redeemed earnings.')
        }
      }
    }
  }
  const { blockhash } = await connection.getLatestBlockhash('confirmed')
  const transactionMessage = new TransactionMessage({ payerKey: getVault(multisigPda, vault), recentBlockhash: blockhash, instructions })
  const plan: TransactionPlan = { payer, instructions: [
    squads.instructions.vaultTransactionCreate({
      multisigPda, transactionIndex, creator: payer, vaultIndex: vaultIndexes[vault],
      ephemeralSigners: 0, transactionMessage, memo,
    }),
    squads.instructions.proposalCreate({ multisigPda, transactionIndex, creator: payer }),
    squads.instructions.proposalApprove({ multisigPda, transactionIndex, member: payer }),
  ] }
  return { plan, transactionIndex }
}

export async function executeVaultAction(
  payer: PublicKey, multisigPda: PublicKey, transactionIndex: bigint,
  validateYieldShare: (amount: bigint) => Promise<void>, reviewHash?: string,
): Promise<TransactionPlan> {
  const [proposalAddress] = squads.getProposalPda({ multisigPda, transactionIndex })
  const [transactionAddress] = squads.getTransactionPda({ multisigPda, index: transactionIndex })
  const [proposal, transaction] = await Promise.all([
    squads.accounts.Proposal.fromAccountAddress(connection, proposalAddress),
    connection.getAccountInfo(transactionAddress, 'confirmed'),
  ])
  if (proposal.status.__kind !== 'Approved' || !transaction?.owner.equals(squads.PROGRAM_ID)) {
    throw new Error('The proposal has not been approved by the required administrators.')
  }
  if (reviewHash !== undefined) verifyProposalHash(transaction, reviewHash)
  if (hasDiscriminator(transaction.data, squads.generated.configTransactionDiscriminator)) {
    const [config] = squads.accounts.ConfigTransaction.fromAccountInfo(transaction)
    const spendingLimits = config.actions.flatMap((action) => {
      if (action.__kind === 'AddSpendingLimit') return [squads.getSpendingLimitPda({ multisigPda, createKey: action.createKey })[0]]
      if (action.__kind === 'RemoveSpendingLimit') return [action.spendingLimit]
      return []
    })
    return { payer, instructions: [squads.instructions.configTransactionExecute({ multisigPda, transactionIndex, member: payer, rentPayer: payer, spendingLimits })] }
  }
  const [vault] = squads.accounts.VaultTransaction.fromAccountInfo(transaction)
  if (hasEarningsMemo(vault)) {
    const instructions = vault.message.instructions.filter((ix) =>
      vault.message.accountKeys[ix.programIdIndex]?.equals(TOKEN_PROGRAM_ID),
    )
    const transfer = instructions[0]
    const data = transfer && Buffer.from(transfer.data)
    const owner = getVault(multisigPda, 'savings')
    const destination = getUsdcAccount(getVault(multisigPda, 'spending'))
    const keys = transfer && Array.from(transfer.accountIndexes, (index) => vault.message.accountKeys[index])
    if (vault.vaultIndex !== vaultIndexes.savings || instructions.length !== 1 || data?.length !== 10 ||
        data[0] !== 12 || data[9] !== USDC_DECIMALS || !keys?.[0]?.equals(getUsdcAccount(owner)) ||
        !keys[1]?.equals(stableMint) || !keys[2]?.equals(destination) || !keys[3]?.equals(owner)) {
      throw new Error('The earnings proposal contains an unexpected transfer.')
    }
    await validateYieldShare(data.readBigUInt64LE(1))
  }
  const { instruction, lookupTableAccounts } = await squads.instructions.vaultTransactionExecute({
    connection, multisigPda, transactionIndex, member: payer,
  })
  return { payer, instructions: [instruction], lookupTables: lookupTableAccounts }
}

export async function approveProposal(payer: PublicKey, multisigPda: PublicKey, transactionIndex: bigint, reviewHash?: string): Promise<TransactionPlan> {
  requireAdministrator(await loadSquad(multisigPda), payer)
  if (reviewHash !== undefined) {
    const [address] = squads.getTransactionPda({ multisigPda, index: transactionIndex })
    verifyProposalHash(await connection.getAccountInfo(address, 'confirmed'), reviewHash)
  }
  return { payer, instructions: [squads.instructions.proposalApprove({ multisigPda, transactionIndex, member: payer })] }
}

function proposalHash(data: Buffer) {
  return createHash('sha256').update(data).digest('hex')
}

function verifyProposalHash(account: AccountInfo<Buffer> | null, reviewed: string) {
  if (typeof reviewed !== 'string' || !/^[a-f0-9]{64}$/.test(reviewed) ||
      !account?.owner.equals(squads.PROGRAM_ID) || proposalHash(account.data) !== reviewed) {
    throw new Error('The reviewed proposal could not be verified. Refresh and review the proposal again.')
  }
}

export async function declineProposal(
  payer: PublicKey, multisigPda: PublicKey, transactionIndex: bigint, vote: 'reject' | 'cancel',
): Promise<TransactionPlan> {
  requireAdministrator(await loadSquad(multisigPda), payer)
  const instruction = vote === 'reject' ? squads.instructions.proposalReject : squads.instructions.proposalCancel
  return { payer, instructions: [instruction({ multisigPda, transactionIndex, member: payer })] }
}

function hasDiscriminator(data: Buffer, expected: number[]) {
  return data.length >= expected.length && expected.every((byte, index) => data[index] === byte)
}

function administratorMembers(account: squads.generated.Multisig) {
  if (!account.configAuthority.equals(PublicKey.default)) return []
  const adminPermissions = squads.types.Permissions.all().mask
  return account.members.filter(({ permissions }) => permissions.mask === adminPermissions)
}

export function requireAdministrator(account: squads.generated.Multisig, payer: PublicKey) {
  if (!administratorMembers(account).some(({ key }) => key.equals(payer))) {
    throw new Error('This action requires a Kinrill administrator.')
  }
}
