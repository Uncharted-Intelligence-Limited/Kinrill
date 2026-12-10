const COINS = { solana: 'SOL', seeker: 'SKR', 'usd-coin': 'USDC' }
const CACHE_FRESH_MS = 60_000
const CACHE_STALE_MS = 15 * 60_000

export function createQuoteService({ key, plan = 'demo', fetcher = fetch, now = Date.now } = {}) {
  const origin = plan === 'pro' ? 'https://pro-api.coingecko.com' : 'https://api.coingecko.com'
  const header = plan === 'pro' ? 'x-cg-pro-api-key' : 'x-cg-demo-api-key'
  const url = new URL('/api/v3/simple/price', origin)
  url.search = new URLSearchParams({
    ids: Object.keys(COINS).join(','),
    vs_currencies: 'usd',
    include_24hr_change: 'true',
    include_last_updated_at: 'true',
  }).toString()
  let snapshot
  let pending

  async function load() {
    const result = await fetcher(url, {
      headers: key ? { [header]: key, Accept: 'application/json' } : { Accept: 'application/json' },
      signal: AbortSignal.timeout(8_000),
    })
    if (!result.ok) throw new Error('CoinGecko is temporarily unavailable.')
    const data = await result.json()
    const quotes = []
    for (const [id, asset] of Object.entries(COINS)) {
      const coin = data[id]
      const updatedAt = coin?.last_updated_at * 1000
      if (!Number.isFinite(coin?.usd) || coin.usd <= 0 || !Number.isFinite(updatedAt) || updatedAt <= 0) continue
      quotes.push({
        asset,
        usd: coin.usd,
        updatedAt,
        change24h: Number.isFinite(coin.usd_24h_change) ? coin.usd_24h_change : undefined,
      })
    }
    if (!quotes.length) throw new Error('CoinGecko returned no usable market prices.')
    snapshot = { quotes, fetchedAt: now(), source: 'CoinGecko' }
    return snapshot
  }

  return async function getQuotes() {
    if (snapshot && now() - snapshot.fetchedAt < CACHE_FRESH_MS) return { ...snapshot, stale: false }
    pending ??= load().finally(() => { pending = undefined })
    try {
      return { ...await pending, stale: false }
    } catch (error) {
      if (snapshot && now() - snapshot.fetchedAt < CACHE_STALE_MS) return { ...snapshot, stale: true }
      throw error
    }
  }
}
