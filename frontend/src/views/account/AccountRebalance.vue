<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElAlert, ElButton, ElMessageBox } from 'element-plus'
import { api, session, type Workspace } from '../../api/trade'
import {
  accountOrders,
  previewAccount,
  type AccountOrder,
  type AccountRebalancePreview,
} from '../../api/account-rebalance'

const route = useRoute()
const instructionHeading = ref<HTMLElement>()
function jumpToInstructions() {
  instructionHeading.value?.focus({ preventScroll: true })
  instructionHeading.value?.scrollIntoView({ block: 'start' })
}
const workspace = ref<Workspace>()
const accountId = ref(0)
const preview = ref<AccountRebalancePreview>()
const orders = ref<AccountOrder[]>([])
const busy = ref(false)
const error = ref('')
const note = ref('')
const requestId = ref('')
const updatedAt = ref('')

const POLL_MS = 5000
let pollTimer: ReturnType<typeof setTimeout> | undefined
const pendingCount = computed(() => orders.value.filter(o => o.status === 'PENDING').length)
// 账户建仓单的来源类型是 OPEN，真正属于本页历史的是账户调仓/建仓单；组合调仓与差错替换不计入。
const historyOrders = computed(() =>
  orders.value.filter(o => o.sourceType === 'ACCOUNT_REBALANCE' || o.sourceType === 'OPEN'),
)
const advisor = computed(() => session.value?.role === 'advisor')
const portfolioName = computed(
  () => workspace.value?.portfolios.find(p => p.id === preview.value?.portfolioId)?.name ?? '—',
)
const confirmLabel = computed(() => {
  const current = preview.value
  if (!current) return '暂不可制单'
  if (current.executable) return `确认生成交易单（${current.trades.length} 笔）`
  if (current.hasPendingOrder) return '有待处理交易单'
  if (current.issues.length) return '校验未通过'
  return '无需调仓'
})

const kindLabel: Record<string, string> = { OPEN: '建仓', REBALANCE: '调仓', NONE: '无需调仓' }
const statusLabel: Record<string, string> = {
  BALANCED: '已平衡',
  UNDER: '低配 · 需增持',
  OVER: '超配 · 需减持',
  MISSING: '目标未持有',
  EXTRA: '非目标持仓',
}
const orderStatusLabel: Record<string, string> = {
  PENDING: '待处理',
  SUBMITTED: '已提交',
  SUCCESS: '成功',
  PARTIAL: '部分成功',
  FAIL: '失败',
  REJECTED: '已驳回',
}

const money = (value: number | null | undefined) =>
  Number(value ?? 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const percent = (value: number | null | undefined) =>
  Number(value ?? 0).toLocaleString('zh-CN', { style: 'percent', maximumFractionDigits: 6 })
const signedMoney = (value: number) => (value > 0 ? '+' : '') + money(value)
const signedPercent = (value: number) => (value > 0 ? '+' : '') + percent(value)
const deviationClass = (value: number) => (value > 0 ? 'buy' : value < 0 ? 'sell' : '')
const fundName = (code: string | null) =>
  code == null ? '现金' : (workspace.value?.funds.find(f => f.code === code)?.name ?? code)
const time = (text: string | null | undefined) =>
  text ? new Date(text).toLocaleString('zh-CN', { hour12: false }) : '—'

async function loadAccountData() {
  if (!accountId.value) {
    preview.value = undefined
    orders.value = []
    requestId.value = ''
    updatedAt.value = ''
    return
  }
  preview.value = await previewAccount(accountId.value)
  const page = await accountOrders(accountId.value)
  orders.value = page.items
  requestId.value = crypto.randomUUID()
  updatedAt.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
}

function stopPolling() {
  if (pollTimer) {
    clearTimeout(pollTimer)
    pollTimer = undefined
  }
}

function schedulePolling() {
  stopPolling()
  const pending = preview.value?.hasPendingOrder || orders.value.some(o => o.status === 'PENDING')
  if (!session.value || !accountId.value || !pending) return
  pollTimer = setTimeout(() => {
    if (busy.value || !session.value) {
      schedulePolling()
      return
    }
    void refresh()
  }, POLL_MS)
}

async function reload() {
  workspace.value = await api<Workspace>('workspace')
  if (!workspace.value.accounts.some(a => a.id === accountId.value)) {
    accountId.value = workspace.value.accounts[0]?.id ?? 0
    note.value = ''
  }
  await loadAccountData()
}

async function refresh() {
  if (!session.value || busy.value) return
  stopPolling()
  busy.value = true
  error.value = ''
  try {
    await reload()
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
    schedulePolling()
  }
}

async function onAccountChange() {
  if (busy.value) return
  stopPolling()
  busy.value = true
  error.value = ''
  note.value = ''
  preview.value = undefined
  orders.value = []
  requestId.value = ''
  updatedAt.value = ''
  try {
    await loadAccountData()
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
    schedulePolling()
  }
}

async function confirmPlan() {
  const current = preview.value
  if (!current || !current.executable || busy.value) return
  const ok = await ElMessageBox.confirm(
    `将为账户「${current.accountName}」生成 ${current.trades.length} 笔交易指令（${kindLabel[current.kind] ?? current.kind}）。` +
      '实际持仓在交割完成后更新，确认制单不会直接修改持仓。',
    '确认单户调仓',
    { confirmButtonText: '确认制单', cancelButtonText: '取消' },
  ).catch(() => false)
  if (!ok) return
  busy.value = true
  error.value = ''
  note.value = ''
  try {
    const ids = await api<number[]>('plans', {
      scope: 'ACCOUNT',
      subject: current.accountId,
      requestId: requestId.value || crypto.randomUUID(),
    })
    note.value = '已生成交易单 #' + ids.join('、#')
    await reload()
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
    schedulePolling()
  }
}

onMounted(refresh)
onBeforeUnmount(stopPolling)
</script>
<template>
  <div class="account-rebalance" :aria-busy="busy">
    <div class="bar">
      <h2>{{ route.meta.title }}</h2>
      <span class="muted">{{ advisor ? '投顾' : '交易员' }}视图</span>
      <span class="muted">最近刷新：{{ updatedAt || '—' }}</span>
      <button :disabled="busy" @click="refresh">{{ busy ? '刷新中…' : '刷新' }}</button>
    </div>
    <div class="alerts" aria-live="polite">
      <ElAlert v-if="error" :title="error" type="error" @close="error = ''" />
      <ElAlert v-if="note" :title="note" type="success" @close="note = ''" />
      <ElAlert
        v-if="preview?.hasPendingOrder"
        type="info"
        :closable="false"
        :title="`存在待处理交易单，页面将每 5 秒自动刷新状态（当前 ${pendingCount} 笔）。`"
      />
    </div>
    <template v-if="workspace">
      <div class="tools">
        <label>财富账户
          <select v-model.number="accountId" :disabled="busy" @change="onAccountChange">
            <option v-for="a in workspace.accounts" :key="a.id" :value="a.id">
              {{ a.id }} · {{ a.name }}
            </option>
          </select>
        </label>
        <span class="muted">关联组合：{{ portfolioName }}</span>
        <span v-if="!advisor" class="muted">仅投顾可确认单户调仓</span>
      </div>

      <template v-if="preview">
        <div class="metrics">
          <div>总资产（元）<strong>{{ money(preview.totalAssets) }}</strong></div>
          <div>可用现金（元）<strong>{{ money(preview.cash) }}</strong></div>
          <div>现金占比<strong>{{ percent(preview.cashWeight) }}</strong></div>
          <div>调仓类型<strong>{{ kindLabel[preview.kind] ?? preview.kind }}</strong></div>
          <div>校验结果
            <strong>{{ preview.executable ? '可制单' : preview.hasPendingOrder ? '有待处理单' : '不可制单' }}</strong>
            <button v-if="advisor && preview.executable" class="jump-preview" @click="jumpToInstructions">查看指令 ↓</button>
          </div>
        </div>
        <p class="muted">
          标准组合匹配：{{ preview.matches ? '持仓集合一致' : '持仓集合不一致（单户调仓不要求一致）' }}；
          预计调仓后现金：¥ {{ money(preview.targetCash) }}
        </p>
        <ElAlert v-if="preview.issues.length" type="warning" :closable="false" title="调仓校验未通过">
          <ul class="issues">
            <li v-for="(issue, index) in preview.issues" :key="index">{{ issue }}</li>
          </ul>
        </ElAlert>

        <h2>持仓与目标配置对比</h2>
        <div class="scroll">
          <table class="record-table" aria-label="持仓与目标配置对比">
            <thead>
              <tr>
                <th>基金代码</th>
                <th>基金名称</th>
                <th>类型</th>
                <th>实际持仓（元）</th>
                <th>实际占比</th>
                <th>目标占比</th>
                <th>目标金额（元）</th>
                <th>偏差金额（元）</th>
                <th>偏差占比</th>
                <th>状态</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in preview.rows" :key="row.fundCode">
                <td data-label="基金代码">{{ row.fundCode }}</td>
                <td data-label="基金名称">{{ row.fundName }}</td>
                <td data-label="类型">{{ row.category }}</td>
                <td data-label="实际持仓（元）">{{ money(row.actualAmount) }}</td>
                <td data-label="实际占比">{{ percent(row.actualWeight) }}</td>
                <td data-label="目标占比">{{ percent(row.targetWeight) }}</td>
                <td data-label="目标金额（元）">{{ money(row.targetAmount) }}</td>
                <td data-label="偏差金额（元）" :class="deviationClass(row.deviationAmount)">{{ signedMoney(row.deviationAmount) }}</td>
                <td data-label="偏差占比" :class="deviationClass(row.deviationWeight)">{{ signedPercent(row.deviationWeight) }}</td>
                <td data-label="状态">
                  <span class="tag" :class="{ neutral: row.status === 'BALANCED' }">
                    {{ statusLabel[row.status] ?? row.status }}
                  </span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>

        <h2 ref="instructionHeading" tabindex="-1">交易指令预览</h2>
        <div v-if="preview.trades.length" class="scroll">
          <table class="record-table" aria-label="交易指令预览">
            <thead>
              <tr>
                <th>调出</th>
                <th>调入</th>
                <th>调整金额（元）</th>
                <th>参考净值</th>
                <th>估算份额</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(trade, index) in preview.trades" :key="index">
                <td data-label="调出">{{ fundName(trade.source) }}</td>
                <td data-label="调入">{{ fundName(trade.target) }}</td>
                <td data-label="调整金额（元）">{{ money(trade.amount) }}</td>
                <td data-label="参考净值">{{ trade.referenceNetValue == null ? '—' : trade.referenceNetValue.toFixed(4) }}</td>
                <td data-label="估算份额">{{ trade.quantity == null ? '—' : trade.quantity.toFixed(4) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="empty">当前账户无需调仓，暂无交易指令。</p>

        <ElButton
          v-if="advisor" class="confirm-account"
          type="primary"
          :disabled="busy || !preview?.executable"
          @click="confirmPlan"
        >
          {{ confirmLabel }}
        </ElButton>

        <h2>账户调仓历史</h2>
        <div v-if="historyOrders.length" class="scroll">
          <table class="record-table" aria-label="账户调仓历史">
            <thead>
              <tr>
                <th>交易单号</th>
                <th>类型</th>
                <th>状态</th>
                <th>指令金额（元）</th>
                <th>创建人</th>
                <th>创建时间</th>
                <th>驳回原因</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="order in historyOrders" :key="order.id">
                <td data-label="交易单号">
                  <router-link :to="'/trade-order/' + order.id">{{ order.orderNo || order.id }}</router-link>
                </td>
                <td data-label="类型">{{ kindLabel[order.kind] ?? order.kind }}</td>
                <td data-label="状态">
                  <span class="tag" :class="'status-' + order.status.toLowerCase()">
                    {{ orderStatusLabel[order.status] ?? order.status }}
                  </span>
                </td>
                <td data-label="指令金额（元）">{{ money(order.totalAmount) }}</td>
                <td data-label="创建人">{{ order.createdBy }}</td>
                <td data-label="创建时间">{{ time(order.createdAt) }}</td>
                <td data-label="驳回原因">{{ order.rejection || '—' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else class="empty">暂无账户调仓历史。</p>
      </template>
      <p v-else-if="busy" class="empty" role="status">正在加载账户调仓数据…</p>
      <p v-else class="empty">
        {{ workspace.accounts.length ? '请选择财富账户查看调仓预览。' : '当前暂无财富账户。' }}
      </p>
    </template>
  </div>
</template>
<style scoped>
.account-rebalance .bar { flex-wrap: wrap; row-gap: 4px }
.alerts { display: grid; gap: 8px; margin-bottom: 12px }
.alerts:empty { display: none }
.jump-preview { display:none }
.confirm-account { margin-top: 16px }
.issues { margin: 6px 0 0; padding-left: 20px; text-align: left }
.buy { color: #07876c }
.sell { color: #b13c22 }
@media (max-width: 1080px) {
  .account-rebalance .bar { gap: 8px 14px }
  .account-rebalance .bar button { margin-left: auto }
}
@media (max-width: 780px) {
  .jump-preview { display:block; min-height:44px }
  .account-rebalance .metrics > :last-child { flex-wrap:wrap; padding-block:2px; gap:6px }
  .account-rebalance :deep(.bar) { padding: 8px 0; gap: 6px 12px }
  .account-rebalance .bar .muted:last-of-type { order: 1; width: 100% }
  .account-rebalance .tools { flex-direction: column; align-items: stretch; gap: 8px }
  .account-rebalance .tools label { justify-content: space-between }
  .account-rebalance .tools select { flex: 1; min-width: 0; max-width: 70% }
  .account-rebalance .tools .el-button { margin-left: 0; width: 100% }
  .account-rebalance .metrics { grid-template-columns: 1fr 1fr }
  .account-rebalance .metrics > *:nth-child(odd) { border-left: 0 }
  .account-rebalance .metrics > *:nth-child(n+3) { border-top: 1px solid var(--line) }
  .account-rebalance h2 { margin: 16px 0 10px }
  .account-rebalance .scroll { margin-top: 10px }
}
</style>
