import { PublicKey } from '@solana/web3.js'

export const USDC_MINT = '4zMMC9srt5Ri5X14GAgXhaHii3GnPAEERYPJgZJDncDU'
export const USDC_DECIMALS = 6
export const MEMO_PROGRAM = new PublicKey('MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr')
export const YIELD_SHARE_MEMO = 'Kinrill earnings transfer'

export type SpendingPeriod = 'OneTime' | 'Day' | 'Week' | 'Month'

export type SpendingLimit = {
  address: string
  member: string
  destinations: string[]
  amount: bigint
  remaining: bigint
  period: SpendingPeriod
  lastReset: number
}
