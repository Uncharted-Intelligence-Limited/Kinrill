const COINS = { solana: 'SOL', seeker: 'SKR', 'usd-coin': 'USDC' }
// Fiat codes supported by CoinGecko's Simple Price endpoint.
const FIAT = [
  'aed', 'amd', 'aoa', 'ars', 'aud', 'azn', 'bam', 'bdt', 'bgn', 'bhd', 'bmd', 'bob', 'brl', 'cad', 'chf', 'clp',
  'cny', 'cop', 'crc', 'czk', 'dkk', 'dop', 'egp', 'etb', 'eur', 'gbp', 'gel', 'ghs', 'gtq', 'hkd', 'hnl', 'huf',
  'idr', 'ils', 'inr', 'isk', 'jmd', 'jod', 'jpy', 'kes', 'khr', 'krw', 'kwd', 'kzt', 'lbp', 'lkr', 'mad', 'mdl',
  'mga', 'mmk', 'mxn', 'myr', 'ngn', 'nok', 'nzd', 'pen', 'pgk', 'php', 'pkr', 'pln', 'ron', 'rub', 'sar', 'sek',
  'sgd', 'svc', 'thb', 'try', 'twd', 'uah', 'ugx', 'uyu', 'uzs', 'vef', 'vnd', 'xaf', 'xof', 'zar', 'zmw',
]
const CACHE_FRESH_MS = 60_000
const CACHE_STALE_MS = 15 * 60_000
const HOUR = 60 * 60_000
const DAY = 24 * HOUR
const HISTORY_DAYS = 30
const RESERVE_MINTS = {
  SOL: 'So11111111111111111111111111111111111111112',
  SKR: 'SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3',
}
const USDC_MINT = 'EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v'
const SOLANA_ADDRESS = /^[1-9A-HJ-NP-Za-km-z]{32,44}$/

function marketClient({ origin, fetcher = fetch, headers = {} }) {
  return async (path, parameters) => {
    const url = new URL(path, origin)
    url.search = new URLSearchParams(parameters)
    const result = await fetcher(url, {
      headers: { ...headers, Accept: 'application/json', 'User-Agent': 'Kinrill/0.1' },
      signal: AbortSignal.timeout(8_000),
    })
    if (!result.ok) {
      const error = await result.json().catch(() => null)
      const code = error?.status?.error_code ?? error?.error_code
      const details = Number.isInteger(code) ? ` (code ${code})` : ''
      throw new Error(`${url.hostname} returned HTTP ${result.status}${details}.`)
    }
    return result.json()
  }
}

function coinGeckoClient({ key, plan = 'demo', fetcher }) {
  const origin = plan === 'pro' ? 'https://pro-api.coingecko.com' : 'https://api.coingecko.com'
  const header = plan === 'pro' ? 'x-cg-pro-api-key' : 'x-cg-demo-api-key'
  return marketClient({ origin, fetcher, headers: key ? { [header]: key } : {} })
}

function cachedMarketData(load, now, freshMs, staleMs, source = 'CoinGecko') {
  let snapshot
  let pending
  return async () => {
    if (snapshot && now() - snapshot.fetchedAt < freshMs) return { ...snapshot, stale: false }
    pending ??= load().then((data) => {
      snapshot = { ...data, fetchedAt: now(), source }
      return snapshot
    }).finally(() => { pending = undefined })
    try {
      return { ...await pending, stale: false }
    } catch (error) {
      if (snapshot && now() - snapshot.fetchedAt < staleMs) return { ...snapshot, stale: true }
      throw error
    }
  }
}

export function createReserveLiquidityService({ now = Date.now, ...options } = {}) {
  const authenticated = Boolean(options.key)
  const get = authenticated ? coinGeckoClient(options)
    : marketClient({ origin: 'https://api.geckoterminal.com', fetcher: options.fetcher })
  const prefix = authenticated ? '/api/v3/onchain' : '/api/v2'
  const services = Object.entries(RESERVE_MINTS).map(([asset, mint]) => cachedMarketData(async () => {
    const data = await get(`${prefix}/networks/solana/tokens/${mint}/pools`, { include: 'dex' })
    if (!Array.isArray(data?.data)) throw new Error('Unexpected liquidity response.')
    const pool = largestUsdcPool(data, mint)
    return { asset, pool }
  }, now, 5 * CACHE_FRESH_MS, 30 * CACHE_FRESH_MS, authenticated ? 'CoinGecko' : 'GeckoTerminal'))
  return async () => {
    const results = await Promise.allSettled(services.map((load) => load()))
    const markets = results.flatMap((result) => result.status === 'fulfilled' ? [result.value] : [])
    if (!markets.length) throw new AggregateError(results.map((result) => result.reason), 'Reserve liquidity is temporarily unavailable.')
    return { markets }
  }
}

function largestUsdcPool(data, mint) {
  const expected = new Set([`solana_${mint}`, `solana_${USDC_MINT}`])
  let selected = null
  for (const row of data.data) {
    const { attributes, relationships } = row ?? {}
    const base = relationships?.base_token?.data?.id
    const quote = relationships?.quote_token?.data?.id
    const address = attributes?.address
    const liquidityUsd = Number(attributes?.reserve_in_usd)
    if (base === quote || !expected.has(base) || !expected.has(quote) ||
        typeof address !== 'string' || !SOLANA_ADDRESS.test(address) ||
        !Number.isFinite(liquidityUsd) || liquidityUsd <= (selected?.liquidityUsd ?? 0)) continue
    const dexId = relationships?.dex?.data?.id
    const dexName = Array.isArray(data.included) ? data.included.find((item) => item?.type === 'dex' && item.id === dexId)?.attributes?.name : null
    const h24 = attributes?.volume_usd?.h24
    const volumeUsd = h24 == null || h24 === '' ? NaN : Number(h24)
    selected = { address, liquidityUsd, volumeUsd: Number.isFinite(volumeUsd) && volumeUsd >= 0 ? volumeUsd : null,
      dexName: typeof dexName === 'string' ? dexName : null }
  }
  return selected
}

export function createQuoteService({ now = Date.now, ...options } = {}) {
  const get = coinGeckoClient(options)
  return cachedMarketData(async () => {
    const data = await get('/api/v3/simple/price', {
      ids: Object.keys(COINS).join(','), vs_currencies: ['usd', ...FIAT].join(','), precision: 'full',
      include_24hr_change: 'true', include_last_updated_at: 'true',
    })
    const quotes = []
    for (const [id, asset] of Object.entries(COINS)) {
      const coin = data[id]
      const updatedAt = coin?.last_updated_at * 1000
      if (!Number.isFinite(coin?.usd) || coin.usd <= 0 || !Number.isFinite(updatedAt) || updatedAt <= 0) continue
      const fiat = Object.fromEntries(FIAT.filter((code) => Number.isFinite(coin[code]) && coin[code] > 0)
        .map((code) => [code.toUpperCase(), coin[code]]))
      quotes.push({
        asset,
        usd: coin.usd,
        updatedAt,
        fiat,
        change24h: Number.isFinite(coin.usd_24h_change) ? coin.usd_24h_change : undefined,
      })
    }
    if (!quotes.length) throw new Error('CoinGecko returned no usable market prices.')
    return { quotes }
  }, now, CACHE_FRESH_MS, CACHE_STALE_MS)
}

export function createSolHistoryService({ now = Date.now, ...options } = {}) {
  const get = coinGeckoClient(options)
  return cachedMarketData(async () => {
    const data = await get('/api/v3/coins/solana/market_chart', { vs_currency: 'usd', days: String(HISTORY_DAYS) })
    const end = now()
    const start = end - HISTORY_DAYS * DAY
    const chronological = new Map()
    for (const pair of Array.isArray(data?.prices) ? data.prices : []) {
      if (!Array.isArray(pair)) continue
      const [at, usd] = pair
      if (Number.isSafeInteger(at) && at >= start && at <= end && Number.isFinite(usd) && usd > 0) {
        chronological.set(at, { at, usd })
      }
    }
    const samples = [...chronological.values()].sort((a, b) => a.at - b.at)
    const first = samples[0]
    const last = samples.at(-1)
    if (!first || first.at - start > HOUR * 6 || end - last.at > HOUR * 6 ||
        samples.some((sample, index) => index > 0 && sample.at - samples[index - 1].at > HOUR * 6)) {
      throw new Error('CoinGecko returned an incomplete SOL price history.')
    }

    let peak = first
    let drawdown = { fraction: 0, peak: first, trough: first }
    const chartDays = new Map()
    for (const sample of samples) {
      if (sample.usd > peak.usd) peak = sample
      const fraction = 1 - sample.usd / peak.usd
      if (fraction > drawdown.fraction) drawdown = { fraction, peak, trough: sample }
      chartDays.set(Math.floor(sample.at / DAY), sample)
    }
    const chart = new Map([...chartDays.values(), first, drawdown.peak, drawdown.trough].map((sample) => [sample.at, sample]))
    return { days: HISTORY_DAYS, asOf: last.at, drawdown, samples: [...chart.values()].sort((a, b) => a.at - b.at) }
  }, now, HOUR, DAY)
}
