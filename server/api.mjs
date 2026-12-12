import { createServer } from 'node:http'
import { createQuoteService, createReserveLiquidityService, createSolHistoryService } from './quotes.mjs'
import { serveAppLink } from './app-links.mjs'

async function readJson(request) {
  let body = ''
  for await (const chunk of request) {
    body += chunk
    if (body.length > 2048) throw new Error('Request too large.')
  }
  return JSON.parse(body)
}

function json(response, status, data, cache = 'no-store') {
  response.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': cache })
  response.end(JSON.stringify(data, (_key, value) => typeof value === 'bigint' ? value.toString() : value))
}

export function createApiServer(walletIcon, env = process.env) {
  const coinGecko = { key: env.COINGECKO_API_KEY, plan: env.COINGECKO_PLAN }
  const getQuotes = createQuoteService(coinGecko)
  const getSolHistory = createSolHistoryService(coinGecko)
  const getReserveLiquidity = createReserveLiquidityService(coinGecko)
  const fingerprints = [...new Set((env.KINRILL_APP_CERT_FINGERPRINTS ?? '').split(',')
    .map((entry) => entry.trim().toUpperCase()).filter(Boolean))]
  if (fingerprints.some((fingerprint) => !/^(?:[0-9A-F]{2}:){31}[0-9A-F]{2}$/.test(fingerprint))) {
    throw new Error('KINRILL_APP_CERT_FINGERPRINTS must contain colon-separated SHA-256 certificate fingerprints.')
  }

  return createServer(async (request, response) => {
    const { pathname: path, searchParams: query } = new URL(request.url, 'http://localhost')
    if ((path === '/health' || path === '/') && request.method === 'GET') {
      return json(response, 200, { service: 'kinrill', network: 'devnet' })
    }
    if (path === '/wallet-icon.webp' && request.method === 'GET') {
      response.writeHead(200, { 'Content-Type': 'image/webp', 'Cache-Control': 'public, max-age=3600' })
      return response.end(walletIcon)
    }
    if (request.method === 'GET' && serveAppLink(response, path)) return
    if (path === '/.well-known/assetlinks.json' && request.method === 'GET' && fingerprints.length) {
      // Solana Mobile's verifier requires an exact application/json media type.
      response.writeHead(200, { 'Content-Type': 'application/json', 'Cache-Control': 'public, max-age=300' })
      return response.end(JSON.stringify([{ relation: ['delegate_permission/common.handle_all_urls'], target: {
        namespace: 'android_app', package_name: 'com.uncharted.kinrill', sha256_cert_fingerprints: fingerprints,
      } }]))
    }
    if (path === '/api/quotes' && request.method === 'GET') {
      try {
        const prices = await getQuotes()
        return json(response, 200, prices, prices.stale ? 'no-store' : 'public, max-age=30')
      } catch (error) {
        console.warn('Market price request failed:', error.message)
        return json(response, 503, { message: 'Market prices are temporarily unavailable.' })
      }
    }
    if (path === '/api/market/sol-history' && request.method === 'GET') {
      try {
        const history = await getSolHistory()
        return json(response, 200, history, history.stale ? 'no-store' : 'public, max-age=300')
      } catch (error) {
        console.warn('SOL price history request failed:', error.message)
        return json(response, 503, { message: 'SOL price history is temporarily unavailable.' })
      }
    }
    if (path === '/api/market/reserve-liquidity' && request.method === 'GET') {
      try {
        const liquidity = await getReserveLiquidity()
        const fresh = liquidity.markets.length === 2 && liquidity.markets.every((market) => !market.stale)
        return json(response, 200, liquidity, fresh ? 'public, max-age=60' : 'no-store')
      } catch (error) {
        console.warn('Reserve liquidity request failed:', error.errors?.map((cause) => cause.message) ?? error.message)
        return json(response, 503, { message: 'Reserve liquidity is temporarily unavailable.' })
      }
    }
    if (['/api/family', '/api/activity', '/api/budget', '/api/prepare', '/api/receipt', '/api/receipt/recover', '/api/transaction-validity', '/api/wallet'].includes(path)) {
      try {
        const { getFamily, getActivity, getMonthlySpending, prepareFamilyAction, getReceipt, getWalletFunds } = await import('./family.mjs')
        const { checkBlockhash, verifyDevnet } = await import('./chain/transactions.ts')
        await verifyDevnet()
        if (path === '/api/transaction-validity' && request.method === 'GET') {
          return json(response, 200, await checkBlockhash(query.get('blockhash'), query.get('minimumSlot')))
        }
        if (path === '/api/wallet' && request.method === 'GET') return json(response, 200, await getWalletFunds(query.get('address')))
        if (path === '/api/family' && request.method === 'GET') return json(response, 200, await getFamily(query.get('address')))
        if (path === '/api/activity' && request.method === 'GET') {
          return json(response, 200, await getActivity(query.get('address'), query.get('wallet'), query.get('cursor')))
        }
        if (path === '/api/budget' && request.method === 'GET') {
          const { getBudgetPlan } = await import('./budget-plan.mjs')
          const address = query.get('address')
          const monthly = await getMonthlySpending(address)
          return json(response, 200, { ...monthly, plan: getBudgetPlan(address) })
        }
        if (path === '/api/receipt' && request.method === 'GET') {
          return json(response, 200, await getReceipt(query.get('signature'), query.get('lastValidBlockHeight')))
        }
        if (path === '/api/receipt/recover' && request.method === 'GET') {
          const { recoverReceipt } = await import('./chain/receipt-recovery.mjs')
          return json(response, 200, await recoverReceipt({
            wallet: query.get('wallet'), messageHash: query.get('messageHash'),
            minimumSlot: query.get('minimumSlot'), lastValidBlockHeight: query.get('lastValidBlockHeight'),
          }))
        }
        if (path === '/api/prepare' && request.method === 'POST') return json(response, 200, await prepareFamilyAction(await readJson(request)))
      } catch (error) {
        return json(response, 422, { message: error instanceof Error ? error.message : 'The Devnet action failed.' })
      }
    }
    if (path === '/api/budget/plan' && request.method === 'GET') {
      const { getBudgetPlan } = await import('./budget-plan.mjs')
      try {
        return json(response, 200, { plan: getBudgetPlan(query.get('address')) })
      } catch {
        return json(response, 422, { message: 'The shared family budget is unavailable.' })
      }
    }
    if (path === '/api/budget/plan' && request.method === 'POST') {
      const { BudgetPlanConflict, saveBudgetPlan } = await import('./budget-plan.mjs')
      try {
        const { verifyDevnet } = await import('./chain/transactions.ts')
        await verifyDevnet()
        return json(response, 200, await saveBudgetPlan(await readJson(request)))
      } catch (error) {
        return json(response, error instanceof BudgetPlanConflict ? 409 : 422,
          { message: error instanceof Error ? error.message : 'The family budget could not be saved.' })
      }
    }
    if (path === '/api/earnings/plan' && ['GET', 'POST'].includes(request.method)) {
      const { EarningsPlanConflict, getEarningsPlan, saveEarningsPlan } = await import('./earnings-plan.mjs')
      try {
        if (request.method === 'GET') {
          const address = query.get('address')
          return json(response, 200, getEarningsPlan(address))
        }
        const { verifyDevnet } = await import('./chain/transactions.ts')
        await verifyDevnet()
        return json(response, 200, await saveEarningsPlan(await readJson(request)))
      } catch (error) {
        return json(response, error instanceof EarningsPlanConflict ? 409 : 422,
          { message: error instanceof Error ? error.message : 'The family earnings split is unavailable.' })
      }
    }
    if (path === '/api/settlement/contributions' && request.method === 'GET') {
      try {
        const { planFamily } = await import('./family-plan-signatures.mjs')
        const { loadSettlementContributions } = await import('./chain/settlement.ts')
        const { verifyDevnet } = await import('./chain/transactions.ts')
        await verifyDevnet()
        const address = query.get('address')
        return json(response, 200, await loadSettlementContributions(planFamily(address)))
      } catch (error) {
        return json(response, 422, { message: error instanceof Error ? error.message : 'Contribution history is unavailable.' })
      }
    }
    if (['/api/approval/verify', '/api/approval/status', '/api/approval/publish', '/api/approval/withdraw', '/api/approval/decline', '/api/approval/inbox', '/api/approval/notifications'].includes(path) &&
        request.method === 'POST') {
      const { ApprovalAccessDenied, approvalStatus, declineApproval, publishApproval, readApprovalInbox, readApprovalNotifications, verifyApproval, withdrawApproval } = await import('./approval.mjs')
      try {
        const { verifyDevnet } = await import('./chain/transactions.ts')
        await verifyDevnet()
        const payload = await readJson(request)
        const actions = { '/api/approval/verify': verifyApproval, '/api/approval/status': approvalStatus,
          '/api/approval/publish': publishApproval, '/api/approval/withdraw': withdrawApproval, '/api/approval/decline': declineApproval,
          '/api/approval/inbox': readApprovalInbox, '/api/approval/notifications': readApprovalNotifications }
        return json(response, 200, await actions[path](payload))
      } catch (error) {
        return json(response, error instanceof ApprovalAccessDenied ? 403 : 422,
          { message: error instanceof Error ? error.message : 'Invalid approval request.' })
      }
    }
    if (path.startsWith('/api/kamino/')) {
      try {
        const { getKaminoPositions, buildKaminoAction } = await import('./kamino.mjs')
        const { verifyDevnet } = await import('./chain/transactions.ts')
        await verifyDevnet()
        if (path === '/api/kamino/positions' && request.method === 'GET') {
          const family = query.get('family')
          return json(response, 200, await getKaminoPositions(family))
        }
        if (path === '/api/kamino/earnings' && request.method === 'GET') {
          const { getEarnings } = await import('./family.mjs')
          const family = query.get('family')
          return json(response, 200, await getEarnings(family))
        }
        if (path === '/api/kamino/action' && request.method === 'POST') {
          const { family, operation, amount } = await readJson(request)
          return json(response, 200, await buildKaminoAction(family, operation, amount))
        }
      } catch (error) {
        console.error('Kamino Devnet request failed:', error?.message)
        return json(response, 422, { message: 'The Kamino Devnet action or market is unavailable. Refresh the position and try again.' })
      }
    }
    return json(response, 404, { message: 'Route not found.' })
  })
}
