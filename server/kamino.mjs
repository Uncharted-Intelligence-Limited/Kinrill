import kamino from '@kamino-finance/klend-sdk'
import { address, createNoopSigner, createSolanaRpc, fetchEncodedAccounts, getAddressEncoder, getProgramDerivedAddress } from '@solana/kit'
import { applyUsableOraclePrices } from './kamino-oracles.mjs'
import { loadSavingsEarnings } from './chain/savings.ts'

const { KaminoAction, KaminoMarket, KaminoObligation, LendingMarket, Reserve, VanillaObligation, getAllOracleAccounts,
  getSingleReserve, PROGRAM_ID } = kamino
const SQUADS = address('SQDS4ep65T869zMMBKyuUq6aD6EgTu8psMjkvj52pCf')
const SOL = address('So11111111111111111111111111111111111111112')
const USDC = address('4zMMC9srt5Ri5X14GAgXhaHii3GnPAEERYPJgZJDncDU')
const MARKET = address(process.env.KAMINO_MARKET || '9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr')
const SOL_RESERVE = address(process.env.KAMINO_SOL_RESERVE || '5jKCbPgqtJXbWfwi5zERhSmK16jrGuXdkicYekk1maVF')
const USDC_RESERVE = address(process.env.KAMINO_USDC_RESERVE || '6DndsViDZXLSsQoq9JxCFijdr91Q3uAXoRsHRqjvxFE6')
const CLOCK_SYSVAR = address('SysvarC1ock11111111111111111111111111111111')
const SYSVAR_OWNER = address('Sysvar1111111111111111111111111111111111111')
const rpc = createSolanaRpc(process.env.SOLANA_RPC_URL || 'https://api.devnet.solana.com')
const obligationType = new VanillaObligation(PROGRAM_ID)
const textEncoder = new TextEncoder()
const addressEncoder = getAddressEncoder()
const MAX_U64 = (1n << 64n) - 1n

const operationDetails = {
  supply: ['savings', USDC_RESERVE, 'buildDepositTxns'],
  redeem: ['savings', USDC_RESERVE, 'buildWithdrawTxns'],
  collateralize: ['credit', SOL_RESERVE, 'buildDepositTxns'],
  release: ['credit', SOL_RESERVE, 'buildWithdrawTxns'],
  borrow: ['credit', USDC_RESERVE, 'buildBorrowTxns'],
  repay: ['credit', USDC_RESERVE, 'buildRepayTxns'],
}

async function vault(family, name) {
  const multisig = address(family)
  const [derived] = await getProgramDerivedAddress({
    programAddress: SQUADS,
    seeds: [textEncoder.encode('multisig'), addressEncoder.encode(multisig), textEncoder.encode('vault'), Uint8Array.of(name === 'savings' ? 1 : 2)],
  })
  return derived
}

async function loadMarket() {
  // Read the configured reserves and the protocol clock from the same confirmed snapshot.
  const [marketAccount, usdcAccount, solAccount, clockAccount] = await fetchEncodedAccounts(
    rpc, [MARKET, USDC_RESERVE, SOL_RESERVE, CLOCK_SYSVAR], { commitment: 'confirmed' },
  )
  if (![marketAccount, usdcAccount, solAccount].every((account) => account.exists && account.programAddress === PROGRAM_ID) ||
      !clockAccount.exists || clockAccount.programAddress !== SYSVAR_OWNER || clockAccount.data.length !== 40) {
    throw new Error('The configured Kamino Devnet market is unavailable.')
  }
  const clock = Buffer.from(clockAccount.data)
  const instant = { slot: clock.readBigUInt64LE(0), blockTime: clock.readBigInt64LE(32) }
  const state = LendingMarket.decode(Buffer.from(marketAccount.data))
  const usdcState = Reserve.decode(Buffer.from(usdcAccount.data))
  const solState = Reserve.decode(Buffer.from(solAccount.data))
  if (usdcState.lendingMarket !== MARKET || usdcState.liquidity.mintPubkey !== USDC ||
      solState.lendingMarket !== MARKET || solState.liquidity.mintPubkey !== SOL) {
    throw new Error('The configured Kamino Devnet market is unavailable.')
  }
  const slotDurationMs = 400
  const oracleAccounts = await getAllOracleAccounts(rpc, [usdcState, solState])
  const [usdc, sol] = await Promise.all([
    getSingleReserve(USDC_RESERVE, rpc, slotDurationMs, usdcState, oracleAccounts, state.reserveRewardsMaxAprBps, PROGRAM_ID),
    getSingleReserve(SOL_RESERVE, rpc, slotDurationMs, solState, oracleAccounts, state.reserveRewardsMaxAprBps, PROGRAM_ID),
  ])
  const market = KaminoMarket.loadWithReserves(rpc, state, new Map([[USDC_RESERVE, usdc], [SOL_RESERVE, sol]]),
    MARKET, slotDurationMs, PROGRAM_ID)
  const [usdcPrice, solPrice] = applyUsableOraclePrices(oracleAccounts, [usdc, sol], instant.blockTime)
  const oraclePrices = usdcPrice !== null && solPrice !== null
    ? { SOL: solPrice.toNumber(), USDC: usdcPrice.toNumber() }
    : null
  return { market, instant, usdc, sol, oraclePrices }
}

function amountOf(positions, reserve, mode) {
  return positions?.find((position) => position.reserveAddress === reserve)?.amount[mode]().toFixed(0) ?? '0'
}

export function getSavingsEarnings(multisig) {
  return loadSavingsEarnings(multisig, MARKET, USDC_RESERVE)
}

export async function getKaminoPositions(family) {
  const [{ market, instant, usdc, sol, oraclePrices }, savingsVault, creditVault] = await Promise.all([
    loadMarket(), vault(family, 'savings'), vault(family, 'credit'),
  ])
  const obligationAddresses = await Promise.all([savingsVault, creditVault].map((owner) => obligationType.toPda(MARKET, owner)))
  const [savings, credit] = await KaminoObligation.loadAll(market, obligationAddresses, instant)
  const stats = credit?.refreshedStats
  return {
    market: MARKET,
    chainTime: Number(instant.blockTime),
    supplied: amountOf(savings?.getDeposits(), USDC_RESERVE, 'floor'),
    collateral: amountOf(credit?.getDeposits(), SOL_RESERVE, 'floor'),
    debt: amountOf(credit?.getBorrows(), USDC_RESERVE, 'ceil'),
    vaultLiquidity: usdc.getLiquidityAvailableAmount().floor().toFixed(0),
    maxBorrow: credit && oraclePrices ? credit.getMaxBorrowAmountV2(market, USDC_RESERVE, instant).floor().toFixed(0) : null,
    supplyApy: usdc.totalSupplyAPY(instant),
    borrowApy: usdc.totalBorrowAPY(instant),
    protocolLtv: stats?.loanToValue.isFinite() && oraclePrices ? stats.loanToValue.toNumber() : null,
    liquidationLtv: stats?.liquidationLtv.isFinite() && stats.liquidationLtv.gt(0) ? stats.liquidationLtv.toNumber() : sol.state.config.liquidationThresholdPct / 100,
    borrowFactor: usdc.getBorrowFactor().toNumber(),
    oraclePrices,
  }
}

export async function buildKaminoAction(family, operation, rawAmount) {
  if (!Object.hasOwn(operationDetails, operation)) throw new Error('Unsupported Kamino action.')
  if (typeof rawAmount !== 'string' || !/^\d{1,20}$/.test(rawAmount)) throw new Error('Invalid amount.')
  const amount = BigInt(rawAmount)
  if (amount <= 0n || amount > MAX_U64 || (amount === MAX_U64 && !['repay', 'redeem', 'release'].includes(operation))) {
    throw new Error('Invalid amount.')
  }
  const [name, reserveAddress, method] = operationDetails[operation]
  const [{ market, instant, oraclePrices }, vaultAddress] = await Promise.all([loadMarket(), vault(family, name)])
  if (operation === 'borrow' && !oraclePrices) throw new Error('Kamino’s configured oracle prices are unavailable. Refresh the credit tab.')
  const existing = await KaminoObligation.load(market, await obligationType.toPda(MARKET, vaultAddress), instant)
  if (!existing && !['supply', 'collateralize'].includes(operation)) throw new Error('This vault has no Kamino position.')
  const payload = await KaminoAction[method]({
    kaminoMarket: market, amount: amount.toString(), reserveAddress, owner: createNoopSigner(vaultAddress),
    obligation: existing ?? obligationType, currentLedgerInstant: instant, useV2Ixs: true,
    includeAtaIxs: false, extraComputeBudget: 0, requestElevationGroup: false,
    initUserMetadata: { skipInitialization: false, skipLutCreation: true },
  })
  const instructions = KaminoAction.actionToIxs(payload).map((instruction) => {
    if (instruction.programAddress !== PROGRAM_ID) throw new Error('The market requires an additional program instruction.')
    return {
      program: instruction.programAddress,
      data: Buffer.from(instruction.data ?? []).toString('base64'),
      keys: (instruction.accounts ?? []).map(({ address, role }) => ({ address, role })),
    }
  })
  const partialWithdrawal = amount !== MAX_U64 && (operation === 'redeem' || operation === 'release')
  const withdrawalRate = partialWithdrawal
    ? payload.reserve.getEstimatedCollateralExchangeRate(instant, market.state.referralFeeBps).toFixed()
    : undefined
  return { market: MARKET, operation, amount: amount.toString(), owner: vaultAddress, instructions, withdrawalRate }
}
