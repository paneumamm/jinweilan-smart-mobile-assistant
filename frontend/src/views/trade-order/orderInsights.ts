import type { Workspace, Item } from '../../api/trade'

export const windowMinutes = 10
export type Duplicate = { priorId:number; seconds:number; item:Item; settled:boolean }

// 用完整工作区逐笔比较，列表分页和筛选不改变检测结果。
export function duplicateOrders(data:Workspace) {
  const duplicates = new Map<number, Duplicate[]>()
  const byOrder = new Map<number, Item[]>()
  for (const item of data.items) {
    if (!byOrder.has(item.order_id)) byOrder.set(item.order_id, [])
    byOrder.get(item.order_id)!.push(item)
  }
  const seen = new Map<string, { id:number; time:number; settled:boolean }>()
  const orders = data.orders.map(o => ({ ...o, time: Date.parse(o.created_at) }))
    .filter(o => Number.isFinite(o.time)).sort((a,b) => a.time - b.time || a.id - b.id)
  for (const order of orders) {
    const hits: Duplicate[] = []
    const valid = new Map<string, boolean>()
    for (const item of byOrder.get(order.id) ?? []) {
      const key = JSON.stringify([order.account_id, item.source_code, item.target_code, item.amount])
      const prior = seen.get(key)
      if (prior && order.time - prior.time <= windowMinutes * 60000) {
        hits.push({ priorId:prior.id, seconds:Math.floor((order.time - prior.time) / 1000), item, settled:prior.settled })
      }
      if (order.status === 'PENDING' || item.outcome === 'SUCCESS') valid.set(key, item.outcome === 'SUCCESS')
    }
    if (hits.length) duplicates.set(order.id, hits)
    for (const [key, settled] of valid) seen.set(key, { id:order.id, time:order.time, settled })
  }
  return duplicates
}

type Event = { at:string | null; title:string; info:string; link?:number; tone?:'good'|'bad'|'wait' }
const actions: Record<string,string> = {
  SUCCESS:'交易成功', PARTIAL:'部分成功', FAIL:'交易失败', REJECTED:'交易员驳回', PENDING:'待处理',
}
export function timeline(data:Workspace, id:number) {
  const order = data.orders.find(o => o.id === id)
  if (!order) return []
  const events:Event[] = []
  const logs = data.logs.filter(l => l.order_id === id).sort((a,b) => a.id - b.id)
  const parent = data.items.find(i => i.new_order_id === id)
  const operator = (name:string | null | undefined) => name === 'advisor' ? '投顾' : name === 'trader' ? '交易员' : name || '操作人未知'
  const actor = logs.find(l => l.action === 'CREATE')?.actor
  events.push({ at:order.created_at, title:parent ? '生成重发单' : '生成交易单',
    info:operator(actor) + ' · 账户 ' + order.account_id + (parent ? ' · 来自交割 #' + parent.settlement_id : ''),
    link:parent?.order_id })
  const items = data.items.filter(i => i.order_id === id && i.settlement_id).sort((a,b) => a.id - b.id)
  const names = new Map(data.funds.map(f => [f.code,f.name]))
  for (const item of items) {
    const ok = item.outcome === 'SUCCESS'
    events.push({ at:item.settled_at, title:'交割 #' + item.settlement_id + (ok ? ' 成功' : ' 失败'),
      tone:ok ? 'good' : 'bad',
      info:(item.source_code || '现金') + ' → ' + (names.get(item.target_code) ?? item.target_code)
        + (ok ? ' · 已入账 ' : ' · 成交 ') + Number(item.executed).toFixed(2) + ' 元' + (item.reason ? ' · ' + item.reason : '') })
  }
  for (const log of logs.filter(l => l.action !== 'CREATE')) {
    events.push({ at:log.created_at, title:actions[log.action] || log.action || '操作记录',
      info:operator(log.actor) + (log.action === 'REJECTED' && order.rejection ? ' · ' + order.rejection : ''),
      tone:log.action === 'SUCCESS' ? 'good' : 'bad' })
  }
  for (const item of items.filter(i => i.new_order_id)) {
    const retry = data.orders.find(o => o.id === item.new_order_id)
    events.push({ at:retry?.created_at ?? null, title:'差错重发', info:'关联失败交割 #' + item.settlement_id,
      link:item.new_order_id! })
    const finish = data.logs.find(l => l.order_id === retry?.id && l.action === retry?.status)
    if (finish) events.push({ at:finish.created_at, title:'重发结果 · ' + (actions[finish.action] || finish.action),
      info:operator(finish.actor), link:finish.order_id, tone:finish.action === 'SUCCESS' ? 'good' : 'bad' })
  }
  if (order.status === 'PENDING') events.push({at:null, title:'等待交易员处理', info:'尚无最终处理结果', tone:'wait'})
  const time = (e:Event) => e.at ? Date.parse(e.at) : Infinity
  return events.sort((a,b) => time(a) - time(b))
}
