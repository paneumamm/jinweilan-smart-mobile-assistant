<script setup lang="ts">
import { useMobile } from '../../useMobile'
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElAlert, ElConfigProvider, ElPagination } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import DuplicateWarning from '../../components/DuplicateWarning.vue'
import { duplicateOrders, timeline } from './orderInsights'
import { session, api, type Workspace } from '../../api/trade'
import TradeOrderDecision from '../../components/TradeOrderDecision.vue'
import RebalanceResultPanel from '../../components/RebalanceResultPanel.vue'
import {
  directionLabels, fetchOrderDetail, fetchOrderLogs, sourceLabels, statusLabels,
  type TradeOrderDetailVO, type TradeOrderLogVO,
} from '../../api/tradeOrder'

type NoticeType = 'success' | 'warning' | 'error' | 'info'
interface Notice { type: NoticeType; text: string }

const mobile = useMobile()
const route = useRoute()
const order = ref<TradeOrderDetailVO | null>(null)
const logs = ref<TradeOrderLogVO[]>([])
const loading = ref(false)
const logsLoading = ref(false)
const logsError = ref('')
const logsPage = ref(1)
const logsSize = ref(20)
const logsTotal = ref(0)
const error = ref('')
const decisionNotice = ref<Notice | null>(null)
const isTrader = computed(() => session.value?.role === 'trader')
const kindLabels: Record<string, string> = { OPEN: '建仓', REBALANCE: '调仓', CORRECTION: '差错处理' }
const actionLabels: Record<string, string> = {
  CREATE: '制单', SUCCESS: '成功', PARTIAL: '部分成功', FAIL: '失败', REJECTED: '驳回',
}
const snapshot = ref<Workspace>()
const insightError = ref(false)
const events = computed(() => snapshot.value && order.value ? timeline(snapshot.value, order.value.id) : [])
const matches = computed(() => snapshot.value && order.value ? duplicateOrders(snapshot.value).get(order.value.id) : null)
let orderRequestSeq = 0
let logsRequestSeq = 0

const money = (value: number) => Number(value).toLocaleString('zh-CN', {
  minimumFractionDigits: 2, maximumFractionDigits: 2,
})
const nav = (value: number) => Number(value).toFixed(4)
const quantity = (value: number) => Number(value).toLocaleString('zh-CN', {
  minimumFractionDigits: 4, maximumFractionDigits: 4,
})
/** 缺失或无法解析的时间显示未知，不把空值显示成 1970 或当前时间。 */
const time = (value: string | null | undefined) => {
  if (!value) return '未知'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '未知' : date.toLocaleString('zh-CN', { hour12: false })
}
const label = (labels: Record<string, string>, value: string | null | undefined) => {
  if (!value || !value.trim()) return '未知'
  return labels[value] || value
}
const actorText = (actor: string | null | undefined) => actor && actor.trim() ? actor : '未知'
const actionText = (action: string | null | undefined) => {
  if (!action || !action.trim()) return '未知'
  return actionLabels[action] || action
}

async function loadLogs(orderId: number, pageNo = logsPage.value) {
  const request = ++logsRequestSeq
  logsLoading.value = true
  logsError.value = ''
  try {
    const result = await fetchOrderLogs(orderId, pageNo, logsSize.value)
    if (request !== logsRequestSeq || order.value?.id !== orderId) return
    logs.value = result.items
    logsTotal.value = result.total
    logsPage.value = result.page
  } catch (e) {
    if (request !== logsRequestSeq || order.value?.id !== orderId) return
    logs.value = []
    logsTotal.value = 0
    logsError.value = (e as Error).message || '未知错误'
  } finally {
    if (request === logsRequestSeq) logsLoading.value = false
  }
}

async function onLogsPage(next: number) {
  logsPage.value = next
  if (order.value) await loadLogs(order.value.id, next)
}

async function onLogsSize(next: number) {
  logsSize.value = next
  logsPage.value = 1
  if (order.value) await loadLogs(order.value.id, 1)
}

async function load(id: number, keepNotice = false) {
  const request = ++orderRequestSeq
  ++logsRequestSeq
  if (!keepNotice) decisionNotice.value = null
  error.value = ''
  order.value = null
  snapshot.value = undefined
  insightError.value = false
  logs.value = []
  logsTotal.value = 0
  logsError.value = ''
  logsLoading.value = false
  if (!Number.isInteger(id) || id <= 0) {
    error.value = '无效的交易单 ID'
    return
  }
  loading.value = true
  try {
    const detail = await fetchOrderDetail(id)
    if (request !== orderRequestSeq) return
    order.value = detail
    void loadLogs(id, logsPage.value)
    void api<Workspace>('workspace').then(data => {
      if (request !== orderRequestSeq) return
      if (data.orders.find(o => o.id === id)?.status !== detail.status) insightError.value = true
      else snapshot.value = data
    }).catch(() => { if (request === orderRequestSeq) insightError.value = true })
  } catch (e) {
    if (request !== orderRequestSeq) return
    error.value = (e as Error).message
  } finally {
    if (request === orderRequestSeq) loading.value = false
  }
}

/** 决策成功/409/结果未知后重查同一订单的主单、全部明细和第一页历史；列表筛选不受影响。 */
async function reloadAfterDecision() {
  if (!order.value) return
  const id = order.value.id
  logsPage.value = 1
  await load(id, true)
}

watch(() => route.params.id, raw => {
  const id = Number(raw)
  logsPage.value = 1
  if (session.value) void load(id)
}, { immediate: true })
</script>

<template>
  <div class="trade-detail">
    <div class="bar">
      <h2>交易单详情</h2>
      <span class="muted">{{ order?.orderNo || (route.params.id ? '#' + route.params.id : '') }}</span>
      <RouterLink class="back" to="/trade-order">← 返回交易单列表</RouterLink>
    </div>

    <ElAlert v-if="error" :title="error" type="error" show-icon @close="error = ''"/>
    <ElAlert v-if="decisionNotice" :title="decisionNotice.text" :type="decisionNotice.type" show-icon @close="decisionNotice = null"/>
    <p v-if="loading" class="empty">正在加载交易单详情…</p>

    <template v-else-if="order">
      <div class="headline">
        <div>
          <small>交易单编号</small>
          <strong>{{ order.orderNo }}</strong>
        </div>
        <span class="tag" :class="'status-' + order.status.toLowerCase()">{{ label(statusLabels, order.status) }}</span>
        <div class="amount">
          <small>申请总金额（元）</small>
          <strong>{{ money(order.totalAmount) }}</strong>
        </div>
      </div>

      <DuplicateWarning v-if="matches?.length" :matches="matches"/>
      <div v-if="insightError" class="decision-row">时间轴或重复交易检查暂不可用，数据可能已更新。<button @click="load(order.id)">重新加载</button></div>
      <div v-if="order.status === 'PENDING'" class="decision-row">
        <template v-if="isTrader">
          <span class="muted">核对交易来源、账户、总额与全部明细后，可模拟下单或填写原因整单驳回。</span>
          <TradeOrderDecision :order="order" @changed="reloadAfterDecision" @notify="decisionNotice = $event"/>
        </template>
        <span v-else class="muted">等待交易员处理；投顾只读查看状态、逐笔结果、原因与操作历史。</span>
      </div>
      <div v-else-if="order.status === 'REJECTED'" class="decision-row final rejected">
        <b>该单已驳回，未提交模拟网关，未产生交割或资产变化。</b>
        <span v-if="order.rejection">原因：{{ order.rejection }}</span>
      </div>
      <div v-else class="decision-row final">
        <b>该单已进入终态“{{ label(statusLabels, order.status) }}”，不能再次下单或驳回。</b>
        <span v-if="order.status === 'FAIL' || order.status === 'PARTIAL'">失败或部分成功后的替换请由投顾通过差错处理入口按交割记录重新提交。</span>
      </div>

      <section v-if="events.length" class="lifecycle">
        <h3>交易生命周期 <small>按记录时间排列</small></h3>
        <ol>
          <li v-for="(event,index) in events" :key="index" :class="event.tone">
            <time>{{ event.tone === 'wait' ? '当前' : time(event.at) }}</time>
            <b>{{ event.title }}</b>
            <span>{{ event.info }} <RouterLink v-if="event.link" :to="'/trade-order/'+event.link">交易单 #{{ event.link }} ↗</RouterLink></span>
          </li>
        </ol>
      </section>
      <RebalanceResultPanel :order-id="order.id" :status="order.status"/>

      <h3>基础信息</h3>
      <div class="facts">
        <div><span>系统编号</span><b>#{{ order.id }}</b></div>
        <div><span>交易来源</span><b>{{ label(sourceLabels, order.sourceType) }}</b></div>
        <div><span>来源标识</span><b>{{ order.sourceId }}</b></div>
        <div><span>交易类型</span><b>{{ label(kindLabels, order.kind) }}</b></div>
        <div><span>财富账户</span><b>{{ order.accountId }} · {{ order.accountName }}</b></div>
        <div><span>所属组合</span><b>{{ order.portfolioId }} · {{ order.portfolioName }}</b></div>
        <div><span>操作人</span><b>{{ order.createdBy || '未知' }}</b></div>
        <div><span>创建时间</span><b>{{ time(order.createdAt) }}</b></div>
        <div><span>最后更新</span><b>{{ time(order.updatedAt) }}</b></div>
        <div class="wide"><span>驳回原因</span><b :class="{ 'reject-text': order.rejection }">{{ order.rejection || '—' }}</b></div>
        <div class="wide"><span>备注</span><b>{{ order.remark || '—' }}</b></div>
      </div>

      <h3>基金明细 <small>共 {{ order.items.length }} 笔</small></h3>
      <div v-if="order.items.length" class="scroll">
        <table class="record-table">
          <thead>
            <tr>
              <th>序号</th><th>交易方向</th><th>转出基金</th><th>转入基金（目标）</th>
              <th>申请金额（元）</th><th>参考净值</th><th>净值日期</th><th>参考份额（估算）</th><th>明细状态 / 失败原因</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(item, index) in order.items" :key="item.id">
              <td data-label="序号">{{ index + 1 }}</td>
              <td data-label="交易方向"><span class="tag" :class="{ neutral: item.tradeDirection === 'CONVERT' }">{{ label(directionLabels, item.tradeDirection) }}</span></td>
              <td data-label="转出基金">
                <template v-if="item.sourceFundCode">{{ item.sourceFundName }} · {{ item.sourceFundCode }}</template>
                <span v-else class="muted">现金</span>
              </td>
              <td data-label="转入基金（目标）">{{ item.fundName }} · {{ item.fundCode }} <small>{{ item.fundCategory }}</small></td>
              <td data-label="申请金额（元）">{{ money(item.tradeAmount) }}</td>
              <td data-label="参考净值">{{ nav(item.referenceNetValue) }}</td>
              <td data-label="净值日期">{{ item.referenceNetValueDate || '未知' }}</td>
              <td data-label="参考份额（估算）">{{ quantity(item.tradeQuantity) }} <small class="estimate">估算</small></td>
              <td data-label="明细状态 / 失败原因">
                <span class="tag item-state" :class="'item-' + String(item.status).toLowerCase()">{{ label(statusLabels, item.status) }}</span>
                <div v-if="item.status === 'FAIL'" class="failure-reason">失败原因：{{ item.failureReason || '未知（无可靠交割原因）' }}</div>
                <div v-else-if="item.status === 'SUCCESS'" class="success-note">已按可靠交割结果入账</div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">该交易单暂无明细</p>
      <p class="hint">参考净值及净值日期取创建时基金基础数据的模拟快照，后续净值更新不回写历史明细；历史日期无法确认时显示“未知”。参考份额按申请金额 ÷ 参考净值保留 4 位小数四舍五入，仅作教学估算，不是实际成交份额，也不代表真实份额确认。逐笔状态取自主单决策后的交割结果；失败原因仅在存在可靠交割记录时展示。</p>

      <h3>操作记录 <small>服务端按订单查询 · 时间与日志 ID 升序</small></h3>
      <ElAlert
        v-if="logsError" class="logs-error" type="error" show-icon
        :title="'操作记录加载失败：' + logsError + '。主单与明细以独立查询结果为准，未被此错误改写。'"/>
      <div v-if="logsError" class="logs-retry">
        <button type="button" @click="loadLogs(order.id)">重新加载操作记录</button>
        <span>不会推断或补造缺失的操作时间、操作者或中间状态。</span>
      </div>
      <template v-else>
        <p v-if="logsLoading" class="muted">正在加载操作记录…</p>
        <div v-else-if="logs.length" class="scroll">
          <table class="record-table">
            <thead><tr><th>时间</th><th>操作人</th><th>动作</th><th>订单标识</th><th>日志 ID</th></tr></thead>
            <tbody>
              <tr v-for="entry in logs" :key="entry.id">
                <td data-label="时间">{{ time(entry.occurredAt) }}</td>
                <td data-label="操作人">{{ actorText(entry.actor) }}</td>
                <td data-label="动作">{{ actionText(entry.action) }}</td>
                <td data-label="订单标识">{{ entry.orderNo }} <small>#{{ entry.orderId }}</small></td>
                <td data-label="日志 ID">{{ entry.id }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="empty">暂无操作记录</p>
        <p v-if="!logsLoading && !logs.length && logsTotal === 0" class="hint">该订单当前没有已保存的操作日志；历史缺失字段不会被补造为成功、已成交或其他中间状态。</p>
        <div v-if="logsTotal > 0" class="log-pager">
          <ElConfigProvider :locale="zhCn">
            <ElPagination
              :current-page="logsPage" :page-size="logsSize" :total="logsTotal"
              :page-sizes="[10, 20, 50, 100]" background small
              :pager-count="mobile ? 3 : 7" :layout="mobile ? 'total, sizes, prev, pager, next' : 'total, sizes, prev, pager, next, jumper'"
              @current-change="onLogsPage" @size-change="onLogsSize"/>
          </ElConfigProvider>
        </div>
      </template>
      <p class="hint">操作人、动作、发生时间来自服务端审计记录，缺失字段显示“未知”，不编造时间、操作者或中间状态。每张新单只有一次制单记录；有效终态对应一条成功、失败、部分成功或驳回记录，被拒绝的重复操作、超时与回滚不会产生终态日志。</p>
    </template>
  </div>
</template>

<style scoped>
.lifecycle ol { margin:0; padding:14px 20px; list-style:none; background:#f7faff; border-radius:10px }
.lifecycle li { position:relative; display:grid; grid-template-columns:160px 140px 1fr; gap:8px; padding:8px 0 8px 24px; overflow-wrap:anywhere; font-size:13px; --dot:var(--blue) }
.lifecycle li:not(:last-child)::before { content:""; position:absolute; left:5px; top:18px; height:100%; width:2px; background:#d6e1f3 }
.lifecycle li::after { content:""; position:absolute; left:0; top:12px; width:8px; height:8px; border-radius:50%; border:2px solid white; background:var(--dot); box-shadow:0 0 0 1px var(--dot) }
.lifecycle li.good { --dot:var(--green) }
.lifecycle li.bad { --dot:#bb4235 }
.lifecycle li.wait { --dot:#b36b09 }
.lifecycle b { color:var(--dot) }
.lifecycle time { color:var(--muted) }
@media(max-width:780px) { .lifecycle li { grid-template-columns:1fr; gap:2px } }
.back{margin-left:auto}
.headline{display:flex;align-items:center;gap:18px;border:1px solid var(--line);padding:18px 22px;background:#f8fbfd}
.headline small{display:block}
.headline strong{font-size:20px;color:#1b3551;letter-spacing:.4px}
.headline .amount{margin-left:auto;text-align:right}
.headline .amount strong{font-size:24px;color:#0c8b70;font-variant-numeric:tabular-nums}
.decision-row{display:flex;align-items:center;gap:12px;flex-wrap:wrap;border:1px solid #d9e7ee;border-left:3px solid #0c8b70;background:#f6fbfa;padding:11px 16px;margin-top:12px;font-size:13px;color:#36536a;min-height:40px}
.decision-row.final{border-left-color:#7b91a7;background:#f6f8fa}
.decision-row.rejected{border-left-color:#d66a5b;background:#fff8f6;color:#8f3d33}
.decision-row :deep(.order-decision){margin-left:0}
h3{font-size:15px;font-weight:600;color:#243b55;margin:24px 0 10px;display:flex;align-items:center;gap:9px}
h3:before{content:"";width:3px;height:14px;background:var(--green)}
.facts{display:grid;grid-template-columns:repeat(auto-fill,minmax(270px,1fr));border-top:1px solid var(--line);border-left:1px solid var(--line)}
.facts>div{display:flex;gap:14px;padding:10px 14px;border-right:1px solid var(--line);border-bottom:1px solid var(--line);min-width:0}
.facts span{color:#75849a;flex:none}
.facts b{font-weight:500;color:#263b58;overflow-wrap:anywhere}
.facts .wide{grid-column:1/-1}
.facts b.reject-text{color:#cf4c3c}
.hint{color:#75849a;font-size:12px;line-height:1.75;margin-top:10px}
.estimate{font-size:11px;color:#8795a6}
.item-state.item-success{color:#0c8b70;background:#e8f7f2}
.item-state.item-fail,.item-state.item-rejected{color:#c54235;background:#fff1ef}
.item-state.item-partial{color:#b2760f;background:#fff6e5}
.failure-reason{font-size:12px;line-height:1.65;color:#b14236;margin-top:5px;max-width:260px;white-space:normal;overflow-wrap:anywhere}
.success-note{font-size:11px;line-height:1.6;color:#5c8b80;margin-top:4px}
.logs-error{margin:8px 0}
.logs-retry{display:flex;align-items:center;gap:12px;font-size:12px;color:#7b899b;padding:8px 2px}
.logs-retry button{border:1px solid #d5dfe8;background:#fff;border-radius:3px;padding:5px 12px;color:#2b6d7c;cursor:pointer}
.log-pager{display:flex;justify-content:flex-end;margin-top:14px}
@media(max-width:780px){
  .headline{flex-wrap:wrap;padding:14px;gap:10px}
  .headline strong{font-size:17px;overflow-wrap:anywhere}
  .headline .amount{margin-left:0;width:100%;text-align:left}
  .facts{grid-template-columns:1fr}
  .decision-row{padding:10px}
}
</style>
