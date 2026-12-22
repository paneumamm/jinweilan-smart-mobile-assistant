<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElAlert } from 'element-plus'
import { api, session, type Workspace } from '../../api/trade'
import {
  directionLabels, fetchOrderDetail, sourceLabels, statusLabels, type TradeOrderDetailVO,
} from '../../api/tradeOrder'

const route = useRoute()
const order = ref<TradeOrderDetailVO | null>(null)
const logs = ref<Workspace['logs']>([])
const loading = ref(false)
const logsLoading = ref(false)
const error = ref('')
const kindLabels: Record<string, string> = { OPEN: '建仓', REBALANCE: '调仓', CORRECTION: '差错处理', CREATE: '制单' }

const money = (value: number) => Number(value).toLocaleString('zh-CN', {
  minimumFractionDigits: 2, maximumFractionDigits: 2,
})
const nav = (value: number) => Number(value).toFixed(4)
const quantity = (value: number) => Number(value).toLocaleString('zh-CN', {
  minimumFractionDigits: 4, maximumFractionDigits: 4,
})
const time = (value: string) => {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString('zh-CN', { hour12: false })
}
const label = (labels: Record<string, string>, value: string) => labels[value] || value

async function loadLogs(orderId: number) {
  logsLoading.value = true
  try {
    const workspace = await api<Workspace>('workspace')
    if (order.value?.id === orderId) logs.value = workspace.logs.filter(l => l.order_id === orderId)
  } catch {
    // 既有工作台日志仅为兼容展示，失败不影响 Phase 2 详情主体。
    logs.value = []
  } finally {
    logsLoading.value = false
  }
}

async function load(id: number) {
  error.value = ''
  ordersReset()
  if (!Number.isInteger(id) || id <= 0) {
    error.value = '无效的交易单 ID'
    return
  }
  loading.value = true
  try {
    order.value = await fetchOrderDetail(id)
    void loadLogs(id)
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    loading.value = false
  }
}

function ordersReset() {
  order.value = null
  logs.value = []
}

watch(() => route.params.id, raw => {
  const id = Number(raw)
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
    <p v-if="loading" class="empty">正在加载交易单详情…</p>

    <template v-else-if="order">
      <div class="headline">
        <div>
          <small>交易单编号</small>
          <strong>{{ order.orderNo }}</strong>
        </div>
        <span class="tag" :class="{ neutral: order.status !== 'PENDING' }">{{ label(statusLabels, order.status) }}</span>
        <div class="amount">
          <small>申请总金额（元）</small>
          <strong>{{ money(order.totalAmount) }}</strong>
        </div>
      </div>

      <h3>基础信息</h3>
      <div class="facts">
        <div><span>系统编号</span><b>#{{ order.id }}</b></div>
        <div><span>交易来源</span><b>{{ label(sourceLabels, order.sourceType) }}</b></div>
        <div><span>来源标识</span><b>{{ order.sourceId }}</b></div>
        <div><span>交易类型</span><b>{{ label(kindLabels, order.kind) }}</b></div>
        <div><span>财富账户</span><b>{{ order.accountId }} · {{ order.accountName }}</b></div>
        <div><span>所属组合</span><b>{{ order.portfolioId }} · {{ order.portfolioName }}</b></div>
        <div><span>操作人</span><b>{{ order.createdBy }}</b></div>
        <div><span>创建时间</span><b>{{ time(order.createdAt) }}</b></div>
        <div><span>最后更新</span><b>{{ time(order.updatedAt) }}</b></div>
        <div class="wide"><span>驳回原因</span><b :class="{ 'reject-text': order.rejection }">{{ order.rejection || '—' }}</b></div>
        <div class="wide"><span>备注</span><b>{{ order.remark || '—' }}</b></div>
      </div>

      <h3>基金明细 <small>共 {{ order.items.length }} 笔</small></h3>
      <div v-if="order.items.length" class="scroll">
        <table>
          <thead>
            <tr>
              <th>序号</th><th>交易方向</th><th>转出基金</th><th>转入基金（目标）</th>
              <th>申请金额（元）</th><th>参考净值</th><th>净值日期</th><th>参考份额（估算）</th><th>明细状态</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(item, index) in order.items" :key="item.id">
              <td>{{ index + 1 }}</td>
              <td><span class="tag" :class="{ neutral: item.tradeDirection === 'CONVERT' }">{{ label(directionLabels, item.tradeDirection) }}</span></td>
              <td>
                <template v-if="item.sourceFundCode">{{ item.sourceFundName }} · {{ item.sourceFundCode }}</template>
                <span v-else class="muted">现金</span>
              </td>
              <td>{{ item.fundName }} · {{ item.fundCode }} <small>{{ item.fundCategory }}</small></td>
              <td>{{ money(item.tradeAmount) }}</td>
              <td>{{ nav(item.referenceNetValue) }}</td>
              <td>{{ item.referenceNetValueDate || '未知' }}</td>
              <td>{{ quantity(item.tradeQuantity) }}</td>
              <td>{{ label(statusLabels, item.status) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">该交易单暂无明细</p>
      <p class="hint">参考净值及净值日期取创建时基金基础数据的模拟快照，后续净值更新不回写历史明细；历史日期无法确认时显示“未知”。参考份额按申请金额 ÷ 参考净值保留 4 位小数四舍五入，仅作教学参考，不代表真实份额确认。</p>

      <h3>操作记录 <small>沿用 Phase 1 既有日志</small></h3>
      <p v-if="logsLoading" class="muted">正在加载操作记录…</p>
      <div v-else-if="logs.length" class="scroll">
        <table>
          <thead><tr><th>时间</th><th>操作人</th><th>动作</th></tr></thead>
          <tbody>
            <tr v-for="l in logs" :key="l.id">
              <td>{{ time(l.created_at) }}</td><td>{{ l.actor }}</td><td>{{ label(statusLabels, l.action) === l.action ? label(kindLabels, l.action) : label(statusLabels, l.action) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="empty">暂无操作记录</p>
      <p class="hint">Phase 2 仅读取并展示既有记录；下单、驳回与完整操作历史仍沿用 Phase 1 模拟入口，将在 Phase 4 统一完善。</p>
    </template>
  </div>
</template>

<style scoped>
.back{margin-left:auto}
.headline{display:flex;align-items:center;gap:18px;border:1px solid var(--line);padding:18px 22px;background:#f8fbfd}
.headline small{display:block}
.headline strong{font-size:20px;color:#1b3551;letter-spacing:.4px}
.headline .amount{margin-left:auto;text-align:right}
.headline .amount strong{font-size:24px;color:#0c8b70;font-variant-numeric:tabular-nums}
h3{font-size:15px;font-weight:600;color:#243b55;margin:24px 0 10px;display:flex;align-items:center;gap:9px}
h3:before{content:"";width:3px;height:14px;background:var(--green)}
.facts{display:grid;grid-template-columns:repeat(auto-fill,minmax(270px,1fr));border-top:1px solid var(--line);border-left:1px solid var(--line)}
.facts>div{display:flex;gap:14px;padding:10px 14px;border-right:1px solid var(--line);border-bottom:1px solid var(--line);min-width:0}
.facts span{color:#75849a;flex:none}
.facts b{font-weight:500;color:#263b58;overflow-wrap:anywhere}
.facts .wide{grid-column:1/-1}
.facts b.reject-text{color:#cf4c3c}
.hint{color:#75849a;font-size:12px;margin-top:10px}
</style>
