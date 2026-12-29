<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElAlert, ElButton, ElMessageBox, ElOption, ElSelect } from 'element-plus'
import { api, session, type Workspace } from '../../api/trade'
import AccountHealth from './AccountHealth.vue'
import DemoResetButton from '../../components/DemoResetButton.vue'
import {
  accountOrders,
  previewAccount,
  previewCustomAccount,
  confirmCustomAccount,
  customAccountHistory,
  type CustomAccountPreview,
  type CustomAccountHistory,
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
const standardPreview = ref<AccountRebalancePreview>()
const customPreview = ref<CustomAccountPreview>()
const mode = ref<'standard' | 'custom'>('standard')
const inputs = ref<Record<string, string>>({})
const customHistory = ref<CustomAccountHistory[]>([])
const preview = computed(() => mode.value === 'custom' && customPreview.value
  ? customPreview.value.preview : standardPreview.value)
const orders = ref<AccountOrder[]>([])
const busy = ref(false)
const resetting = ref(false)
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
const needsCustomPreview = computed(() => mode.value === 'custom' && !customPreview.value)
const canConfirm = computed(() => !!preview.value?.executable && !needsCustomPreview.value)
// 无差异是预览接口给出的正常结束提示，其他校验仍按原逻辑处理。
const balanced = computed(() => preview.value?.issues.length === 1 &&
  preview.value.issues[0] === '当前持仓与目标配置无差异，无需调仓')
const confirmLabel = computed(() => {
  if (needsCustomPreview.value) return '请先预览自定义方案'
  const current = preview.value
  if (!current) return '暂不可制单'
  if (current.executable) return `确认生成交易单（${current.trades.length} 笔）`
  if (current.hasPendingOrder) return '有待处理交易单'
  if (current.issues.length && !balanced.value) return '校验未通过'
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

// 百分比最多 8 位小数，对应后端 10 位比例精度。
const percentInput = (weight: number) => Number((weight * 100).toFixed(8)).toString()
const availableFunds = computed(() => (workspace.value?.funds ?? []).filter(f => !(f.code in inputs.value)))
function units(text: string) {
  if (!/^\d{1,3}(?:\.\d{1,8})?$/.test(text)) return NaN
  const [whole, fraction = ''] = text.split('.')
  return Number(whole + fraction.padEnd(8, '0'))
}
const totalUnits = computed(() => Object.values(inputs.value).reduce((sum, value) => sum + units(value), 0))
const weightsValid = computed(() => totalUnits.value === 1e10 && Object.values(inputs.value).every(value => {
  const weight = units(value)
  return Number.isFinite(weight) && weight > 0 && weight <= 1e10
}))
const customWeights = computed(() => Object.fromEntries(Object.entries(inputs.value)
  .map(([code, value]) => [code, (units(value) / 1e10).toFixed(10)])))

function invalidateCustom() {
  customPreview.value = undefined
  requestId.value = ''
}
function resetWeights() {
  const rows = standardPreview.value?.rows ?? []
  inputs.value = Object.fromEntries(rows.filter(row => row.targetWeight > 0)
    .map(row => [row.fundCode, percentInput(row.targetWeight)]))
  invalidateCustom()
}
function switchMode(next: 'standard' | 'custom') {
  if (mode.value === next || busy.value) return
  mode.value = next
  if (next === 'custom') resetWeights()
  else {
    invalidateCustom()
    requestId.value = crypto.randomUUID()
  }
  error.value = ''
}
function addFund(code: string) {
  if (availableFunds.value.some(f => f.code === code)) inputs.value[code] = ''
}
function removeFund(code: string) {
  delete inputs.value[code]
}
const fundRestriction = (code: string) => {
  const fund = workspace.value?.funds.find(f => f.code === code)
  if (fund?.status === 'INACTIVE') return '已停用'
  const labels = []
  if (fund?.subscription_status && fund.subscription_status !== 'OPEN') labels.push('申购受限')
  if (fund?.redemption_status && fund.redemption_status !== 'OPEN') labels.push('赎回受限')
  return labels.join('、') || '正常'
}
function historyTarget(sourceId: string) {
  return customHistory.value.find(item => item.planId === sourceId)?.weights
}
function historyTargetLabel(sourceId: string) {
  const weights = historyTarget(sourceId)
  return weights ? Object.entries(weights).map(([code, weight]) => fundName(code) + ' ' + percent(weight)).join('、') : ''
}
watch(inputs, () => { invalidateCustom(); error.value = '' }, { deep: true, flush: 'sync' })

async function calculateCustom() {
  if (!advisor.value || busy.value || !weightsValid.value || !accountId.value) return
  stopPolling()
  busy.value = true
  error.value = ''
  invalidateCustom()
  try {
    customPreview.value = await previewCustomAccount(accountId.value, customWeights.value)
    requestId.value = crypto.randomUUID()
    updatedAt.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
    schedulePolling()
  }
}

async function loadAccountData() {
  if (!accountId.value) {
    standardPreview.value = undefined
    invalidateCustom()
    customHistory.value = []
    orders.value = []
    requestId.value = ''
    updatedAt.value = ''
    return
  }
  const account = accountId.value
  const [standard, page, history] = await Promise.all([
    previewAccount(account), accountOrders(account), customAccountHistory(account),
  ])
  standardPreview.value = standard
  orders.value = page.items
  customHistory.value = history
  if (mode.value === 'custom') invalidateCustom()
  else requestId.value = crypto.randomUUID()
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
  const pending = standardPreview.value?.hasPendingOrder || orders.value.some(o => o.status === 'PENDING')
  if (!session.value || !accountId.value || !pending) return
  pollTimer = setTimeout(() => {
    if (busy.value || resetting.value || !session.value) {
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
    mode.value = 'standard'
    inputs.value = {}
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

function clearAccountData() {
  standardPreview.value = undefined
  mode.value = 'standard'
  inputs.value = {}
  invalidateCustom()
  customHistory.value = []
  orders.value = []
  updatedAt.value = ''
}

function afterReset(message: string) {
  workspace.value = undefined
  clearAccountData()
  note.value = message
  void refresh()
}

async function onAccountChange() {
  if (busy.value) return
  stopPolling()
  busy.value = true
  error.value = ''
  note.value = ''
  clearAccountData()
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
  if (!advisor.value || !current || !canConfirm.value || busy.value) return
  const custom = mode.value === 'custom' ? customPreview.value : undefined
  const weights = custom ? { ...customWeights.value } : undefined
  const key = requestId.value || crypto.randomUUID()
  stopPolling()
  busy.value = true
  const ok = await ElMessageBox.confirm(
    `将为账户「${current.accountName}」生成 ${current.trades.length} 笔交易指令（${kindLabel[current.kind] ?? current.kind}）。` +
      (custom ? '自定义目标仅适用于本次账户调仓。' : '') +
      '实际持仓在交割完成后更新，确认制单不会直接修改持仓。',
    '确认单户调仓',
    { confirmButtonText: '确认制单', cancelButtonText: '取消' },
  ).catch(() => false)
  if (!ok) {
    busy.value = false
    schedulePolling()
    return
  }
  error.value = ''
  note.value = ''
  try {
    const ids = custom && weights
      ? await confirmCustomAccount(current.accountId, weights, custom.previewHash, key)
      : await api<number[]>('plans', {
          scope: 'ACCOUNT',
          subject: current.accountId,
          requestId: key,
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
  <div class="account-rebalance" :aria-busy="busy || resetting" :inert="resetting">
    <div class="bar">
      <h2>{{ route.meta.title }}</h2>
      <span class="muted">{{ advisor ? '投顾' : '交易员' }}视图</span>
      <span class="muted">最近刷新：{{ updatedAt || '—' }}</span>
      <button :disabled="busy || resetting" @click="refresh">{{ busy ? '刷新中…' : '刷新' }}</button>
      <DemoResetButton v-model="resetting" :workspace="workspace" :disabled="busy"
                       @reset="afterReset" @error="error = $event; note = ''"/>
    </div>
    <div class="alerts" aria-live="polite">
      <ElAlert v-if="error" :title="error" type="error" @close="error = ''" />
      <ElAlert v-if="note" :title="note" type="success" @close="note = ''" />
      <ElAlert
        v-if="standardPreview?.hasPendingOrder"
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

      <section v-if="advisor && standardPreview" class="target-editor">
        <div class="mode-tools">
          <span class="muted">本次调仓目标</span>
          <ElButton :type="mode === 'standard' ? 'primary' : 'default'" :disabled="busy" @click="switchMode('standard')">
            恢复标准组合
          </ElButton>
          <ElButton :type="mode === 'custom' ? 'primary' : 'default'" :disabled="busy" @click="switchMode('custom')">
            自定义账户调仓
          </ElButton>
        </div>
        <template v-if="mode === 'custom'">
          <p class="muted">本次目标配置独立保存，交割成功后仅更新此账户的实际持仓。</p>
          <div class="mode-tools">
            <ElSelect :key="availableFunds.length" :model-value="''" filterable placeholder="从基金池选择"
              aria-label="添加目标基金" :disabled="busy || !availableFunds.length" @change="addFund">
              <ElOption v-for="fund in availableFunds" :key="fund.code" :value="fund.code"
                :label="fund.code + ' · ' + fund.name + ' · ' + fundRestriction(fund.code)"/>
            </ElSelect>
            <ElButton :disabled="busy" @click="resetWeights">恢复标准权重</ElButton>
          </div>
          <div class="scroll">
            <table class="record-table" aria-label="自定义目标配置">
              <thead><tr><th>基金代码</th><th>基金名称</th><th>交易状态</th><th>目标权重（%）</th><th>操作</th></tr></thead>
              <tbody>
                <tr v-for="(_, code) in inputs" :key="code">
                  <td data-label="基金代码">{{ code }}</td>
                  <td data-label="基金名称">{{ fundName(code) }}</td>
                  <td data-label="交易状态">{{ fundRestriction(code) }}</td>
                  <td data-label="目标权重（%）"><input v-model="inputs[code]" :aria-label="code + ' 目标权重（%）'" inputmode="decimal"
                    placeholder="输入百分比" :disabled="busy" type="text" class="weight-input"/></td>
                  <td data-label="操作"><ElButton type="danger" link :disabled="busy" @click="removeFund(code)">移除</ElButton></td>
                </tr>
              </tbody>
            </table>
          </div>
          <div class="mode-tools">
            <strong :class="{ sell: !weightsValid }">权重合计 {{ Number.isFinite(totalUnits) ? totalUnits / 1e8 + '%' : '—' }}</strong>
            <span class="muted" v-if="!weightsValid">每项权重须大于 0，合计 100%（最多 8 位小数）。</span>
            <ElButton type="primary" :disabled="busy || !weightsValid" @click="calculateCustom">预览自定义方案</ElButton>
          </div>
        </template>
      </section>

      <template v-if="preview">
        <div class="metrics">
          <div>总资产（元）<strong>{{ money(preview.totalAssets) }}</strong></div>
          <div>可用现金（元）<strong>{{ money(preview.cash) }}</strong></div>
          <div>现金占比<strong>{{ percent(preview.cashWeight) }}</strong></div>
          <div>调仓类型<strong>{{ kindLabel[preview.kind] ?? preview.kind }}</strong></div>
          <div>校验结果
            <strong>{{ needsCustomPreview ? '请先预览' : preview.executable ? '可制单' : preview.hasPendingOrder ? '有待处理单' : balanced ? '无需调仓' : '不可制单' }}</strong>
            <button v-if="advisor && canConfirm" class="jump-preview" @click="jumpToInstructions">查看指令 ↓</button>
          </div>
        </div>
        <AccountHealth :key="accountId" :balanced="balanced" :preview="preview" :funds="workspace.funds"
                       :custom="mode === 'custom'" :draft="needsCustomPreview" @instructions="jumpToInstructions"/>
        <p class="muted">
          标准组合匹配：{{ preview.matches ? '持仓集合一致' : '持仓集合不一致（单户调仓不要求一致）' }}；
          {{ needsCustomPreview ? '标准配置预计现金' : '预计调仓后现金' }}：¥ {{ money(preview.targetCash) }}
        </p>
        <ElAlert v-if="preview.issues.length && !balanced" type="warning" :closable="false" :title="needsCustomPreview ? '标准配置参考校验' : '调仓校验未通过'">
          <ul class="issues">
            <li v-for="(issue, index) in preview.issues" :key="index">{{ issue }}</li>
          </ul>
        </ElAlert>

        <h2>{{ mode === 'custom' ? (customPreview ? '持仓与自定义目标对比' : '标准配置参考（自定义方案尚未预览）') : '持仓与目标配置对比' }}</h2>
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
                  <span class="tag" :class="{ neutral: row.status === 'BALANCED', 'status-fail': row.status === 'OVER' || row.status === 'EXTRA' }">
                    {{ statusLabel[row.status] ?? row.status }}
                  </span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>

        <h2 ref="instructionHeading" tabindex="-1">{{ needsCustomPreview ? '标准组合参考指令' : '交易指令预览' }}</h2>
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
          :disabled="busy || !canConfirm"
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
                <th>调仓目标</th>
                <th>状态</th>
                <th>指令金额（元）</th>
                <th>创建人</th>
                <th>创建时间</th>
                <th>驳回原因</th>
                <th>调仓结果</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="order in historyOrders" :key="order.id">
                <td data-label="交易单号">
                  <router-link :to="'/trade-order/' + order.id">{{ order.orderNo || order.id }}</router-link>
                </td>
                <td data-label="类型">{{ kindLabel[order.kind] ?? order.kind }}</td>
                <td data-label="调仓目标">
                  <template v-if="historyTarget(order.sourceId)">
                    <strong>自定义</strong>
                    <div class="muted">{{ historyTargetLabel(order.sourceId) }}</div>
                  </template>
                  <span v-else>标准配置</span>
                </td>
                <td data-label="状态">
                  <span class="tag" :class="'status-' + order.status.toLowerCase()">
                    {{ orderStatusLabel[order.status] ?? order.status }}
                  </span>
                </td>
                <td data-label="指令金额（元）">{{ money(order.totalAmount) }}</td>
                <td data-label="创建人">{{ order.createdBy }}</td>
                <td data-label="创建时间">{{ time(order.createdAt) }}</td>
                <td data-label="驳回原因">{{ order.rejection || '—' }}</td>
                <td data-label="调仓结果"><router-link :to="'/trade-order/' + order.id + '#rebalance-result'">查看结果</router-link></td>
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
.target-editor { border-radius:10px; border: 1px solid var(--line); padding: 14px; margin: 12px 0; background: #fff }
.mode-tools { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; margin: 8px 0 }
.mode-tools :deep(.el-button + .el-button) { margin-left: 0 }
.mode-tools :deep(.el-select) { width: min(100%, 300px) }
.weight-input { width: 120px; max-width: 100%; padding: 6px; border: 1px solid var(--line); border-radius: 4px }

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
  .mode-tools:first-child .muted { width:100% }
  .mode-tools:first-child .el-button { flex:1; min-height:44px; padding-inline:4px; font-size:13px }
  .target-editor { padding:6px 10px }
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
