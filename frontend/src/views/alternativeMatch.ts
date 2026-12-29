import type { FundQuote } from '../api/trade'
import type { AlternativeFund } from '../api/correction'
import type { SettlementRow } from '../api/settlement'

function level(fund:FundQuote) {
  return /^R[1-5]$/.test(fund.risk_level ?? '') ? Number(fund.risk_level![1]) : null
}

// 对齐净值日，按相同起止日期计算两只基金的区间涨跌差。
function compareHistory(original:FundQuote, candidate:FundQuote) {
  const base = new Map(original.navHistory?.map(p => [p.date, p.value]))
  const pairs = (candidate.navHistory ?? []).filter(p => p.value > 0 && (base.get(p.date) ?? 0) > 0)
    .map(p => ({ a:base.get(p.date)!, b:p.value }))
  if (pairs.length < 3) return null
  let difference = 0
  for (let i = 1; i < pairs.length; i++) {
    const prev = pairs[i - 1]
    difference += Math.abs(pairs[i].a / prev.a - pairs[i].b / prev.b)
  }
  return { days:pairs.length, gap:difference * 100 / (pairs.length - 1) }
}

export function rankAlternatives(row:SettlementRow, candidates:AlternativeFund[], funds:FundQuote[]) {
  const quotes = new Map(funds.map(f => [f.code, f]))
  const original = quotes.get(row.targetCode)
  const source = row.sourceCode && quotes.get(row.sourceCode)
  if (!original || original.category !== row.category) return { reason:'原目标基金资料不完整，请刷新核对。', options:[] }
  if (row.sourceCode && (!source || source.status !== 'ACTIVE' || source.redemption_status !== 'OPEN')) {
    return { reason:'原转出基金当前无法确认可赎回，请先核对交易状态。', options:[] }
  }
  const baseRisk = level(original)
  const options = candidates.flatMap(candidate => {
    const f = quotes.get(candidate.code)
    if (!f || f.category !== row.category || f.code === row.targetCode || f.code === row.sourceCode ||
        f.status !== 'ACTIVE' || f.subscription_status !== 'OPEN' || !(Number(f.net_value) > 0)) return []
    const risk = level(f)
    const gap = baseRisk !== null && risk !== null ? risk - baseRisk : null
    return [{ fund:f, gap, trend:compareHistory(original,f) }]
  })
  options.sort((a,b) => Math.abs(a.gap ?? 10) - Math.abs(b.gap ?? 10)
    || (a.trend?.gap ?? Infinity) - (b.trend?.gap ?? Infinity)
    || a.fund.code.localeCompare(b.fund.code))
  return { options, reason:options.length ? '' : '暂无同类别、有效、可申购且净值可用的替代基金。' }
}
