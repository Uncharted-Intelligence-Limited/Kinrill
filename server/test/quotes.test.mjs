import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createQuoteService, createSolHistoryService } from '../quotes.mjs'

test('CoinGecko requests coalesce and stale estimates are labeled', async () => {
  let calls = 0
  let time = 1_800_000_000_000
  let offline = false
  const prices = createQuoteService({
    key: 'test-key', plan: 'pro', now: () => time,
    fetcher: async (url, options) => {
      ++calls
      assert.equal(url.host, 'pro-api.coingecko.com')
      assert.equal(options.headers['x-cg-pro-api-key'], 'test-key')
      for (const code of ['usd', 'hkd', 'eur', 'zar']) {
        assert.ok(url.searchParams.get('vs_currencies').split(',').includes(code))
      }
      if (offline) throw new Error('upstream offline')
      return Response.json({
        solana: { usd: 80, eur: 70.4321, hkd: -1, zar: '1300', jpy: null, last_updated_at: time / 1000 },
        seeker: { usd: null },
      })
    },
  })
  const [a, b] = await Promise.all([prices(), prices()])
  assert.deepEqual(a, b)
  assert.equal(calls, 1)
  assert.equal(a.quotes.length, 1)
  assert.deepEqual(a.quotes[0].fiat, { EUR: 70.4321 })
  offline = true
  time += 61_000
  const saved = await prices()
  assert.equal(saved.stale, true)
  assert.deepEqual(saved.quotes, a.quotes)
  time += 15 * 60_000
  await assert.rejects(prices)
})

test('SOL history computes the largest ordered peak-to-trough move and keeps its chart markers', async () => {
  const hour = 3_600_000
  const start = 1_800_000_000_000
  let time = start + 30 * 24 * hour
  let offline = false
  let calls = 0
  const prices = Array.from({ length: 721 }, (_, index) => [start + index * hour, 100])
  prices[6][1] = 70
  prices[55][1] = 120
  prices[61][1] = 90
  prices[706][1] = 99
  const history = createSolHistoryService({ key: 'test-demo', now: () => time, fetcher: async (url, options) => {
    calls++
    assert.equal(url.host, 'api.coingecko.com')
    assert.equal(url.pathname, '/api/v3/coins/solana/market_chart')
    assert.equal(url.searchParams.get('days'), '30')
    assert.equal(options.headers['x-cg-demo-api-key'], 'test-demo')
    if (offline) return Response.json({}, { status: 429 })
    return Response.json({ prices: [...prices].reverse() })
  } })
  const [sol] = await Promise.all([history(), history()])
  assert.equal(calls, 1)
  assert.equal(sol.drawdown.peak.at, prices[0][0])
  assert.equal(sol.drawdown.trough.at, prices[6][0])
  assert.ok(Math.abs(sol.drawdown.fraction - 0.3) < 1e-12)
  assert.ok(sol.samples.some(({ at }) => at === sol.drawdown.trough.at))
  assert.equal(sol.samples.at(-1).at, time)
  offline = true
  time += hour
  assert.equal((await history()).stale, true)
  time += 24 * hour
  await assert.rejects(history)
})

test('SOL history rejects a feed with a missing segment despite recent timestamps', async () => {
  const end = 1_800_000_000_000
  const history = createSolHistoryService({ now: () => end, fetcher: async () => Response.json({
    prices: [[end - 30 * 24 * 3_600_000, 100], [end, 120]],
  }) })
  await assert.rejects(history, /incomplete SOL price history/)
})
