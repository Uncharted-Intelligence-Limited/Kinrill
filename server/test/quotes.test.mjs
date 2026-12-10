import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createQuoteService } from '../quotes.mjs'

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
      if (offline) throw new Error('upstream offline')
      return Response.json({ solana: { usd: 80, last_updated_at: time / 1000 }, seeker: { usd: null } })
    },
  })
  const [a, b] = await Promise.all([prices(), prices()])
  assert.deepEqual(a, b)
  assert.equal(calls, 1)
  assert.equal(a.quotes.length, 1)
  offline = true
  time += 61_000
  assert.equal((await prices()).stale, true)
  time += 15 * 60_000
  await assert.rejects(prices)
})
