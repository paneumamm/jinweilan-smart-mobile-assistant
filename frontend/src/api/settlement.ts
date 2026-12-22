import { api } from './trade'

export interface PageResult<T> {
  items: T[]
  page: number
  size: number
  total: number
}

export interface SettlementRow {
  settlementId: number
  executionId: string
  itemId: number
  orderId: number
  orderKind: string
  accountId: number
  accountName: string
  sourceCode: string | null
  sourceName: string | null
  targetCode: string
  targetName: string
  category: string
  amount: number
  outcome: 'SUCCESS' | 'FAIL'
  executed: number
  reason: string | null
  settledAt: string
  newOrderId: number | null
  retryStatus: string | null
  retryAdvisor: string | null
  retriedAt: string | null
}

export interface SettlementFilter {
  account?: number
  outcome?: string
  kind?: string
  fund?: string
  category?: string
  page: number
  size: number
}

export function query(params: object) {
  const search = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (typeof value === 'string' && value.trim()) search.set(key, value.trim())
    if (typeof value === 'number') search.set(key, String(value))
  }
  const text = search.toString()
  return text ? '?' + text : ''
}

export function listSettlements(filter: SettlementFilter) {
  return api<PageResult<SettlementRow>>('settlements' + query(filter))
}

export function getSettlement(id: number) {
  return api<SettlementRow>('settlements/' + id)
}
