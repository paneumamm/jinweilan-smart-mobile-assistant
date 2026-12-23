import { api } from './trade'

export interface PreviewRow {
  fundCode: string
  fundName: string
  category: string
  actualAmount: number
  actualWeight: number
  targetWeight: number
  targetAmount: number
  deviationAmount: number
  deviationWeight: number
  status: 'BALANCED' | 'UNDER' | 'OVER' | 'MISSING' | 'EXTRA' | string
}

export interface PreviewTrade {
  source: string | null
  target: string
  amount: number
  referenceNetValue: number | null
  quantity: number | null
}

export interface AccountRebalancePreview {
  accountId: number
  accountName: string
  portfolioId: number
  cash: number
  cashWeight: number
  targetCash: number
  totalAssets: number
  matches: boolean
  kind: 'OPEN' | 'REBALANCE' | 'NONE' | string
  rows: PreviewRow[]
  trades: PreviewTrade[]
  hasPendingOrder: boolean
  executable: boolean
  issues: string[]
}

export interface AccountOrder {
  id: number
  orderNo: string
  sourceType: string
  sourceId: string
  accountId: number
  accountName: string
  portfolioId: number
  portfolioName: string
  kind: string
  status: string
  totalAmount: number
  createdBy: string
  remark: string
  rejection: string | null
  createdAt: string
}

export interface PageResult<T> {
  items: T[]
  page: number
  size: number
  total: number
}

export const previewAccount = (account: number) =>
  api<AccountRebalancePreview>('account-rebalances/' + account + '/preview')

export const accountOrders = (account: number) =>
  api<PageResult<AccountOrder>>(
    'orders?sourceType=ACCOUNT_REBALANCE&accountId=' + account + '&page=1&size=100',
  )
