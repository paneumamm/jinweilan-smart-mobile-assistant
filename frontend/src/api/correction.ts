import { api } from './trade'
import { query, type PageResult, type SettlementRow } from './settlement'

export interface AlternativeFund {
  code: string
  name: string
  category: string
}

export interface CorrectionRow {
  settlementId: number
  originalOrderId: number
  accountId: number
  accountName: string
  sourceCode: string | null
  sourceName: string | null
  originalTargetCode: string
  originalTargetName: string
  category: string
  amount: number
  executed: number
  reason: string | null
  settledAt: string
  newOrderId: number
  targetCode: string | null
  targetName: string | null
  advisor: string
  retryCreatedAt: string
  status: string
}

export function listCorrections(filter: { account?: number; status?: string; page: number; size: number }) {
  return api<PageResult<CorrectionRow>>('corrections' + query(filter))
}

export function listFailedSettlements(filter: { account?: number; category?: string; state?: string; page: number; size: number }) {
  return api<PageResult<SettlementRow>>('corrections/failed' + query(filter))
}

export function getCorrection(settlementId: number) {
  return api<CorrectionRow>('corrections/' + settlementId)
}

export function listAlternatives(settlementId: number) {
  return api<AlternativeFund[]>('corrections/' + settlementId + '/alternatives')
}

export function resendCorrection(settlement: number, target: string) {
  return api<number>('corrections', { settlement, target })
}
