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

function coinGeckoClient({ key, plan = 'demo', fetcher = fetch }) {
  const origin = plan === 'pro' ? 'https://pro-api.coingecko.com' : 'https://api.coingecko.com'
  const header = plan === 'pro' ? 'x-cg-pro-api-key' : 'x-cg-demo-api-key'
  return async (path, parameters) => {
    const url = new URL(path, origin)
    url.search = new URLSearchParams(parameters)
    const result = await fetcher(url, {
      headers: key ? { [header]: key, Accept: 'application/json' } : { Accept: 'application/json' },
      signal: AbortSignal.timeout(8_000),
    })
    if (!result.ok) throw new Error('CoinGecko is temporarily unavailable.')
    return result.json()
  }
}

function cachedMarketData(load, now, freshMs, staleMs) {
  let snapshot
  let pending
  return async () => {
    if (snapshot && now() - snapshot.fetchedAt < freshMs) return { ...snapshot, stale: false }
    pending ??= load().then((data) => {
      snapshot = { ...data, fetchedAt: now(), source: 'CoinGecko' }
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
