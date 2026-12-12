import { connect } from "./transport.mjs"
import { PublicKey } from '@solana/web3.js'
import { getFamily, getWalletFunds, getActivity, getMonthlySpending, getReceipt, getEarnings, prepareFamilyAction } from '../family.mjs'
import { verifyDevnet, checkBlockhash } from '../chain/transactions.ts'
import { recoverReceipt } from '../chain/receipt-recovery.mjs'
import { loadSettlementContributions } from '../chain/settlement.ts'
import { getKaminoPositions } from '../kamino.mjs'

async function invoke(path, action) {
  const { pathname, searchParams: params } = new URL(path, 'https://device.invalid')
  const address = params.get('address')
  await verifyDevnet()
  switch (pathname) {
    case '/api/wallet': return getWalletFunds(address)
    case '/api/family': return getFamily(address)
    case '/api/activity': return getActivity(address, params.get('wallet'), params.get('cursor'))
    case '/api/budget': return getMonthlySpending(address)
    case '/api/kamino/positions': return getKaminoPositions(params.get('family'))
    case '/api/kamino/earnings': return getEarnings(params.get('family'))
    case '/api/settlement/contributions': return loadSettlementContributions(new PublicKey(address))
    case '/api/prepare': return prepareFamilyAction(action)
    case '/api/transaction-validity': return checkBlockhash(params.get('blockhash'), params.get('minimumSlot'))
    case '/api/receipt': return getReceipt(params.get('signature'), params.get('lastValidBlockHeight'))
    case '/api/receipt/recover': return recoverReceipt(Object.fromEntries(params))
    default: throw new Error('Unsupported device request.')
  }
}

connect(invoke)
