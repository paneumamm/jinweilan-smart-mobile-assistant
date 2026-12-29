import test from 'node:test'
import assert from 'node:assert/strict'
import { duplicateOrders, timeline } from '../src/views/trade-order/orderInsights.ts'
import { rankAlternatives } from '../src/views/alternativeMatch.ts'

const date = seconds => new Date(seconds * 1000).toISOString()
const order = (id, status, seconds) => ({ id, account_id:104, status, created_at:date(seconds) })
const item = (id, outcome) => ({ id, order_id:id, source_code:'F02', target_code:'F01', amount:100, outcome })
function history(seconds = 600) {
  return { orders:[order(2,'PENDING',seconds),order(1,'PARTIAL',0)],
    items:[item(2,null),item(1,'SUCCESS'),{...item(1,'FAIL'),id:3}], logs:[],funds:[] }
}

test('检测窗口含 10 分钟，跨页按时间比较，仅匹配前单的成功明细', () => {
  assert.equal(duplicateOrders(history()).get(2)[0].priorId,1)
  assert.equal(duplicateOrders(history(601)).size,0)
  const w = history()
  w.items[1].outcome = 'FAIL'
  assert.equal(duplicateOrders(w).size,0)
  w.orders[1].status = 'PENDING'
  w.items[1].outcome = null
  assert.equal(duplicateOrders(w).get(2).length,1)
})
test('不同账户、方向或金额不报重复，驳回不作为前单', () => {
  for (const change of [{ amount:101 },{ source_code:null },{ target_code:'F05' }]) {
    const w = history()
    Object.assign(w.items[0],change)
    assert.equal(duplicateOrders(w).size,0)
  }
  const w = history()
  w.orders[0].account_id = 101
  assert.equal(duplicateOrders(w).size,0)
  w.orders[0].account_id = 104
  w.orders[1].status = 'REJECTED'
  w.items[1].outcome = null
  assert.equal(duplicateOrders(w).size,0)
})
test('失败交割、重发、重发结果分别保留真实时间，子单链接原单', () => {
  const w = history()
  w.orders[1].status = 'FAIL'
  w.orders[0].status = 'SUCCESS'
  w.items = [{...item(1,'FAIL'),new_order_id:2,settlement_id:9,settled_at:date(3),executed:0}]
  w.logs = [{id:2,order_id:2,action:'SUCCESS',created_at:date(650)}]
  const events = timeline(w,1)
  assert.deepEqual(events.map(e => e.at),[0,3,600,650].map(date))
  assert.equal(events[2].link,2)
  assert.equal(timeline(w,2)[0].link,1)
})
const fund = (code,risk,values) => ({
  code, category:'权益', risk_level:risk, status:'ACTIVE', subscription_status:'OPEN', net_value:1,
  navHistory:values.map((value,index) => ({ date:date(index), value })),
})
const row = { targetCode:'A', category:'权益', sourceCode:null }
const funds = [fund('A','R3',[1,1.2,1]),fund('B','R3',[1,1,1]),fund('C','R3',[1,1.2,1]),
  fund('D','R2',[1,1.2,1]),fund('E','R3',[1])]
test('同类优先按风险接近程度，再按共同净值日的涨跌差排序，资料不足不编造', () => {
  const result = rankAlternatives(row,funds,funds)
  assert.deepEqual(result.options.map(o => o.fund.code),['C','B','E','D'])
  assert.equal(result.options[0].trend.gap,0)
  assert.equal(result.options[2].trend,null)
})
test('排除转出、原目标、停用、暂停申购和非同类基金，来源不可赎回时不推荐', () => {
  const quotes = structuredClone(funds)
  quotes[1].redemption_status = 'OPEN'
  quotes[2].status = 'INACTIVE'
  quotes[3].category = '固收'
  quotes[4].subscription_status = 'SUSPENDED'
  const convert = {...row,sourceCode:'B'}
  assert.equal(rankAlternatives(convert,funds,quotes).options.length,0)
  quotes[1].redemption_status = 'SUSPENDED'
  assert.match(rankAlternatives(convert,funds,quotes).reason,/赎回/)
})
