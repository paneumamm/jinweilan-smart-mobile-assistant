import { api } from './trade'

export type OrderSourceType = 'OPEN' | 'PORTFOLIO_REBALANCE' | 'ACCOUNT_REBALANCE' | 'CORRECTION'
export type OrderStatus = 'PENDING' | 'SUCCESS' | 'PARTIAL' | 'FAIL' | 'REJECTED'
export type OrderKind = 'OPEN' | 'REBALANCE' | 'CORRECTION'
export type TradeDirection = 'SUBSCRIBE' | 'CONVERT'
export type OrderItemStatus = 'PENDING' | 'SUCCESS' | 'FAIL' | 'REJECTED'
export type OrderScenario = 'SUCCESS' | 'FAIL' | 'PARTIAL' | 'TIMEOUT'

export interface PageResult<T> {
  items: T[]
  page: number
  size: number
  total: number
}

export interface TradeOrderListVO {
  id: number
  orderNo: string
  sourceType: OrderSourceType
  sourceId: string
  accountId: number
  accountName: string
  portfolioId: number
  portfolioName: string
  kind: OrderKind
  status: OrderStatus
  totalAmount: number
  createdBy: string
  remark: string | null
  rejection: string | null
  itemCount: number
  createdAt: string
  updatedAt: string
}

export interface TradeOrderItemVO {
  id: number
  orderId: number
  sourceFundCode: string | null
  sourceFundName: string | null
  fundCode: string
  fundName: string
  fundCategory: string
  tradeDirection: TradeDirection
  tradeAmount: number
  tradeQuantity: number
  referenceNetValue: number
  referenceNetValueDate: string | null
  status: OrderItemStatus
  failureReason: string | null
}

export interface TradeOrderDetailVO extends TradeOrderListVO {
  items: TradeOrderItemVO[]
}

export interface TradeOrderLogVO {
  id: number
  orderId: number
  orderNo: string
  actor: string | null
  action: string | null
  occurredAt: string | null
}

export interface TradeOrderQuery {
  orderNo?: string
  sourceType?: string
  sourceId?: string
  accountId?: number
  portfolioId?: number
  status?: string
  createdFrom?: string
  createdTo?: string
  page?: number
  size?: number
}

export const sourceLabels: Record<string, string> = {
  OPEN: '建仓',
  PORTFOLIO_REBALANCE: '组合调仓',
  ACCOUNT_REBALANCE: '账户调仓',
  CORRECTION: '差错处理',
}

export const statusLabels: Record<string, string> = {
  PENDING: '待处理',
  SUCCESS: '成功',
  PARTIAL: '部分成功',
  FAIL: '失败',
  REJECTED: '已驳回',
}

export const directionLabels: Record<string, string> = {
  SUBSCRIBE: '现金申购',
  CONVERT: '基金转换',
}

export async function fetchOrders(query: TradeOrderQuery) {
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined && value !== null && value !== '') params.set(key, String(value))
  }
  const suffix = params.toString()
  return api<PageResult<TradeOrderListVO>>('orders' + (suffix ? '?' + suffix : ''))
}

export async function fetchOrderDetail(id: number) {
  return api<TradeOrderDetailVO>('orders/' + id)
}

export interface ResultRow {
  code: string
  name: string
  category: string
  before: number
  target: number
  targetWeight: number
  actual: number
  actualWeight: number
  difference: number
}

export interface RebalanceResult {
  rootOrderId: number
  accountId: number
  status: OrderStatus
  planned: number
  executed: number
  remaining: number | null
  hasSnapshot: boolean
  rows: ResultRow[]
  categories: ResultRow[]
  attempts: {
    orderId: number
    itemId: number
    settlementId: number | null
    parentSettlementId: number | null
    source: string | null
    target: string
    requested: number
    executed: number
    status: OrderItemStatus
    reason: string | null
    nextOrderId: number | null
  }[]
}

export function fetchRebalanceResult(id: number) {
  return api<RebalanceResult>('orders/' + id + '/rebalance-result')
}

export async function fetchOrderLogs(id: number, page: number, size: number) {
  return api<PageResult<TradeOrderLogVO>>('orders/' + id + '/logs?page=' + page + '&size=' + size)
}

export async function decideTradeOrder(id: number, body: { scenario: OrderScenario } | { rejection: string }) {
  return api<string>('orders/' + id + '/decision', body)
}
