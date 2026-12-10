export const USDC_MINT = '4zMMC9srt5Ri5X14GAgXhaHii3GnPAEERYPJgZJDncDU'
export const USDC_DECIMALS = 6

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
