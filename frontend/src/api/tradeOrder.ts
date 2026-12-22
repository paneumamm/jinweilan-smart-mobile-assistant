import { api } from './trade'

export type OrderSourceType = 'OPEN' | 'PORTFOLIO_REBALANCE' | 'ACCOUNT_REBALANCE' | 'CORRECTION'
export type OrderStatus = 'PENDING' | 'SUCCESS' | 'PARTIAL' | 'FAIL' | 'REJECTED'
export type OrderKind = 'OPEN' | 'REBALANCE' | 'CORRECTION'
export type TradeDirection = 'SUBSCRIBE' | 'CONVERT'
export type OrderItemStatus = 'PENDING' | 'SUCCESS' | 'FAIL' | 'REJECTED'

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
}

export interface TradeOrderDetailVO extends TradeOrderListVO {
  items: TradeOrderItemVO[]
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
