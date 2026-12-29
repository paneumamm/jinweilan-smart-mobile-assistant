import type { AccountRebalancePreview } from '../../api/account-rebalance'
import type { FundQuote } from '../../api/trade'

// 仅解释预览返回的权重，不参与金额、指令或可制单状态的计算。
export function diagnoseAccount(preview: AccountRebalancePreview, funds: FundQuote[]) {
  const { rows, cashWeight, totalAssets } = preview
  const target = rows.reduce((sum, row) => sum + row.targetWeight, 0)
  const invested = rows.reduce((sum, row) => sum + row.actualWeight, 0)
  if (totalAssets <= 0) return { state: 'empty' } as const
  if (Math.abs(target - 1) > 0.000001 || rows.some(r => r.targetWeight < 0)) {
    return { state: 'invalid' } as const
  }
  if (!rows.some(row => row.actualAmount > 0)) return { state: 'cash' } as const
  if (invested <= 0) return { state: 'invalid' } as const

  const levels = new Map(funds.map(f => [f.code, f.risk_level]))
  const missing: string[] = []
  let actualRisk = 0, targetRisk = 0
  let maxActual = 0, maxTarget = 0
  let distance = cashWeight
  for (const row of rows) {
    // 基金分散度和风险等级只比较已投资部分，现金单独计入配置和利用率。
    const share = row.actualWeight / invested
    distance += Math.abs(row.actualWeight - row.targetWeight)
    maxActual = Math.max(maxActual, share)
    maxTarget = Math.max(maxTarget, row.targetWeight)
    if (!row.actualAmount && !row.targetWeight) continue
    const level = levels.get(row.fundCode)
    if (!level || !/^R[1-5]$/.test(level)) {
      missing.push(row.fundCode)
      continue
    }
    const risk = Number(level.slice(1))
    actualRisk += share * risk
    targetRisk += row.targetWeight * risk
  }
  const deviation = Math.min(1, Number((distance / 2).toFixed(10)))
  const metrics = [
    { label: '配置匹配度', weight: 40, ratio: 1 - deviation },
    { label: '资产分散度', weight: 20, ratio: 1 - Math.max(0, maxActual - maxTarget) },
    { label: '风险匹配度', weight: 25, ratio: missing.length ? null : 1 - Math.abs(actualRisk - targetRisk) / 4 },
    { label: '资金利用率', weight: 15, ratio: 1 - cashWeight },
  ]
  const weighted = metrics.reduce((sum, metric) => sum + (metric.ratio ?? 0) * metric.weight, 0)
  const score = missing.length ? null : Math.round(Number(weighted.toFixed(10)))
  const gaps = rows.filter(r => r.deviationAmount !== 0)
    .sort((a, b) => Math.abs(b.deviationWeight) - Math.abs(a.deviationWeight))
  return {
    state: 'rated', score, deviation, metrics, maxActual, maxTarget,
    actualRisk, targetRisk, missing, largest: gaps[0],
    opposite: gaps.find(r => r.deviationWeight * gaps[0].deviationWeight < 0),
    extra: rows.filter(r => r.status === 'EXTRA').map(r => r.fundName),
    absent: rows.filter(r => r.status === 'MISSING').map(r => r.fundName),
  } as const
}
