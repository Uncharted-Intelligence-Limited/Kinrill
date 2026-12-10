import Decimal from 'decimal.js'
import pythAccounts from '@kamino-finance/klend-sdk/dist/@codegen/pyth_rec/accounts/index.js'

const noAccount = '11111111111111111111111111111111'
const pythReceiver = 'rec5EKMGg6MxZYaMdyBfgwp4d5rB9T1VQH5pJv5LtFJ'

function isPythOnly({ pythConfiguration, scopeConfiguration, switchboardConfiguration }) {
  return pythConfiguration.price !== noAccount &&
    scopeConfiguration.priceFeed === noAccount &&
    switchboardConfiguration.priceAggregator === noAccount
}

export function validatePythPrice(update, token, chainTime) {
  if (!update || update.verificationLevel.kind !== 'Full' || token.blockPriceUsage !== 0) return null
  const { price, conf, exponent, publishTime, emaPrice, emaConf } = update.priceMessage
  const mantissa = BigInt(price.toString())
  const confidence = BigInt(conf.toString())
  const ema = BigInt(emaPrice.toString())
  const emaConfidence = BigInt(emaConf.toString())
  const timestamp = BigInt(publishTime.toString())
  const age = BigInt(chainTime) - timestamp
  if (timestamp <= 0n || age > BigInt(token.maxAgePriceSeconds.toString())) return null
  if (mantissa <= 0n || confidence * 50n > mantissa || ema < 0n || (ema > 0n && emaConfidence * 50n > ema)) return null
  const precision = Math.abs(exponent)
  if (!Number.isInteger(precision) || precision > 36) return null
  const tolerance = BigInt(token.maxTwapDivergenceBps.toString())
  if (tolerance > 0n) {
    const divergence = mantissa > ema ? mantissa - ema : ema - mantissa
    if (ema === 0n || age > BigInt(token.maxAgeTwapSeconds.toString()) ||
        divergence * 10_000n >= mantissa * tolerance) return null
  }
  const lower = BigInt(token.heuristic.lower.toString())
  const upper = BigInt(token.heuristic.upper.toString())
  if (lower > 0n || upper > 0n) {
    const boundPrecision = BigInt(token.heuristic.exp.toString())
    if (boundPrecision < 0n || boundPrecision > 36n) return null
    const comparableSpot = mantissa * 10n ** boundPrecision
    const spotScale = 10n ** BigInt(precision)
    if ((lower > 0n && comparableSpot < lower * spotScale) || (upper > 0n && comparableSpot > upper * spotScale)) return null
  }
  return { price: new Decimal(`${mantissa}e-${precision}`), timestamp }
}

/** KLend SDK 14.0.1 mixes exponent-scaled Pyth spot prices with raw confidence values. */
export async function loadUsableOraclePrices(rpc, reserves, chainTime) {
  const pythReserves = reserves.filter(({ state }) => isPythOnly(state.config.tokenInfo))
  const addresses = pythReserves.map(({ state }) => state.config.tokenInfo.pythConfiguration.price)
  const accounts = addresses.length
    ? (await rpc.getMultipleAccounts(addresses, { commitment: 'confirmed', encoding: 'base64' }).send()).value
    : []
  const updates = new Map(pythReserves.map((reserve, index) => [reserve, accounts[index]]))
  return reserves.map((reserve) => {
    const token = reserve.state.config.tokenInfo
    if (!updates.has(reserve)) {
      const { price, timestamp } = reserve.tokenOraclePrice
      return token.blockPriceUsage === 0 && timestamp > 0n &&
        BigInt(chainTime) - timestamp <= BigInt(token.maxAgePriceSeconds.toString()) &&
        reserve.hasValidOraclePrice() ? price : null
    }
    const account = updates.get(reserve)
    let update = null
    if (account?.owner === pythReceiver && !account.executable) {
      try {
        update = pythAccounts.priceUpdateV2.decode(Buffer.from(account.data[0], 'base64'))
      } catch {
        return null
      }
    }
    const valid = validatePythPrice(update, token, chainTime)
    if (!valid) return null
    // SDK obligation and borrowing calculations must use the same validated reading as the app.
    reserve.tokenOraclePrice = { ...reserve.tokenOraclePrice, ...valid, valid: true }
    return valid.price
  })
}
