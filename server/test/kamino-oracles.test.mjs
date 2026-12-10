import assert from 'node:assert/strict'
import { test } from 'node:test'
import { validatePythPrice } from '../kamino-oracles.mjs'

const now = 1_796_912_386n
const update = {
  verificationLevel: { kind: 'Full' },
  priceMessage: {
    price: 6_033_029_012n, conf: 970_988n, exponent: -8, publishTime: now - 18n,
    emaPrice: 6_030_000_000n, emaConf: 972_000n,
  },
}
const token = {
  blockPriceUsage: 0, maxAgePriceSeconds: 120n, maxAgeTwapSeconds: 0n, maxTwapDivergenceBps: 0n,
  heuristic: { lower: 0n, upper: 0n, exp: 0n },
}

test('uses the same exponent for price and confidence and requires a verified, fresh update', () => {
  assert.equal(validatePythPrice(update, token, now)?.price.toString(), '60.33029012')
  assert.ok(validatePythPrice(update, token, update.priceMessage.publishTime + 120n))
  assert.equal(validatePythPrice(update, token, update.priceMessage.publishTime + 121n), null)
  assert.equal(validatePythPrice({ ...update, verificationLevel: { kind: 'Partial' } }, token, now), null)
  assert.equal(validatePythPrice({ ...update, priceMessage: { ...update.priceMessage, conf: 130_000_000n } }, token, now), null)
  assert.equal(validatePythPrice({ ...update, priceMessage: { ...update.priceMessage, emaConf: 130_000_000n } }, token, now), null)
})

test('enforces the market’s TWAP, heuristic and price usage settings', () => {
  const twap = { ...token, maxAgeTwapSeconds: 120n, maxTwapDivergenceBps: 50n }
  assert.ok(validatePythPrice(update, twap, now))
  assert.equal(validatePythPrice(update, { ...twap, maxAgeTwapSeconds: 10n }, now), null)
  assert.equal(validatePythPrice({ ...update, priceMessage: { ...update.priceMessage, emaPrice: 5_900_000_000n } }, twap, now), null)
  assert.ok(validatePythPrice(update, { ...token, heuristic: { lower: 6_000n, upper: 6_100n, exp: 2n } }, now))
  assert.equal(validatePythPrice(update, { ...token, heuristic: { lower: 6_100n, upper: 0n, exp: 2n } }, now), null)
  assert.equal(validatePythPrice(update, { ...token, blockPriceUsage: 1 }, now), null)
})
