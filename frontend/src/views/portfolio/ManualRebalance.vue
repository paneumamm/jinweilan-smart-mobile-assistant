<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElAlert, ElButton, ElMessageBox, ElOption, ElSelect } from 'element-plus'
import { useMobile } from '../../useMobile'
import { api, type Leg, type Workspace } from '../../api/trade'

type Weights = Record<string, number>
interface Preview {
  previewHash: string
  excluded: number[]
  rows: {
    account: number
    cash: number
    before: Weights
    after: Weights
    trades: Leg[]
  }[]
}

const mobile = useMobile()
const props = defineProps<{
  portfolio: number
  name: string
  original: Weights
  funds: Workspace['funds']
  pending: number[]
  refreshing: boolean
}>()
const emit = defineEmits<{ close: []; created: [ids: number[]]; refresh: [] }>()
let active = true
onBeforeUnmount(() => { active = false })
const percent = (value: number) => Number((value * 100).toFixed(8)).toString()
const original = props.original
const initial = () => Object.fromEntries(Object.entries(original).map(([code, value]) => [code, percent(value)]))
const inputs = ref<Record<string, string>>(initial())
const preview = ref<Preview>()
const submitting = ref(false)
const busy = computed(() => submitting.value || props.refreshing)
const error = ref('')
const requestId = ref('')
const available = computed(() => props.funds.filter(f => !(f.code in inputs.value)))
const restricted = (f: Workspace['funds'][number]) =>
  (f.status !== undefined && f.status !== 'ACTIVE') ||
  (f.subscription_status !== undefined && f.subscription_status !== 'OPEN')
const restriction = (f: Workspace['funds'][number]) =>
  f.status === 'INACTIVE' ? ' · 已停用' : restricted(f) ? ' · 申购受限' : ''
function addFund(code: string) {
  const fund = available.value.find(f => f.code === code)
  if (fund && !restricted(fund)) inputs.value[code] = ''
}
const codes = computed(() => [...new Set([...Object.keys(original), ...Object.keys(inputs.value)])])
const fund = (code: string | null) => props.funds.find(f => f.code === code)?.name ?? code ?? '现金'
const money = new Intl.NumberFormat('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

// Keep the editor in integer units of 0.00000001 percentage points.
function units(text: string) {
  if (!/^\d{1,3}(?:\.\d{1,8})?$/.test(text)) return NaN
  const [whole, fraction = ''] = text.split('.')
  return Number(whole + fraction.padEnd(8, '0'))
}
const total = computed(() => Object.values(inputs.value).reduce((sum, text) => sum + units(text), 0))
const invalid = computed(() => Object.values(inputs.value).some(text => {
  const value = units(text)
  return !Number.isFinite(value) || value <= 0 || value > 1e10
}))
const valid = computed(() => !invalid.value && total.value === 1e10)
const draft = computed(() => ({
  portfolio: props.portfolio,
  original,
  weights: Object.fromEntries(Object.entries(inputs.value).map(([code, text]) =>
    [code, (units(text) / 1e10).toFixed(10)])),
}))
const candidates = computed(() => preview.value?.rows.filter(row => row.trades.length) ?? [])
const details = computed(() => candidates.value.flatMap(row => row.trades.map(leg => ({ account: row.account, ...leg }))))
watch([inputs, () => props.original], () => {
  preview.value = undefined
  error.value = ''
}, { deep: true })

function change(code: string) {
  const delta = units(inputs.value[code] ?? '0') - units(percent(original[code] || 0))
  if (!Number.isFinite(delta)) return '—'
  return (delta > 0 ? '+' : '') + Number((delta / 1e8).toFixed(8))
}

async function calculate() {
  if (!valid.value || busy.value) return
  submitting.value = true
  error.value = ''
  preview.value = undefined
  try {
    preview.value = await api<Preview>('portfolio-plans/preview', draft.value)
    requestId.value = crypto.randomUUID()
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    submitting.value = false
  }
}

async function confirmPlan() {
  if (!preview.value || busy.value || !candidates.value.length || props.pending.length) return
  const ids = candidates.value.map(row => row.account).join('、')
  const confirmed = await ElMessageBox.confirm(
    '将更新「' + props.name + '」的标准配置，为账户 ' + ids + ' 生成 ' + candidates.value.length +
    ' 张交易单。持仓在交割成功后更新，驳回交易单不会撤销标准配置。',
    '确认批量制单', { confirmButtonText: '确认制单', cancelButtonText: '取消' },
  ).catch(() => false)
  if (!active || !confirmed || !preview.value) return
  submitting.value = true
  error.value = ''
  try {
    const orders = await api<number[]>('portfolio-plans', {
      draft: draft.value, previewHash: preview.value.previewHash, requestId: requestId.value,
    })
    emit('created', orders)
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <section class="manual">
    <div class="editor-head">
      <h2>手动调仓 · {{ name }}</h2>
      <button :disabled="busy" @click="emit('refresh')">刷新账户</button>
      <button :disabled="busy" @click="inputs = initial()">重置权重</button>
      <button :disabled="busy" @click="emit('close')">退出编辑</button>
    </div>
    <div class="editor-head">
      <ElSelect :key="available.length" :model-value="''" filterable placeholder="从基金池添加基金" aria-label="从基金池添加基金"
        :disabled="busy || !available.length" @change="addFund">
        <ElOption v-for="f in available" :key="f.code" :value="f.code" :disabled="restricted(f)" :label="f.code + ' · ' + f.name + ' · ' + f.category + restriction(f)"/>
      </ElSelect>
      <small>按调仓前的成份基金匹配账户</small>
    </div>
    <div class="scroll"><table class="record-table" aria-label="调仓前后权重对比">
      <thead><tr><th>基金</th><th>调仓前</th><th>目标权重</th><th>变化（百分点）</th><th>操作</th></tr></thead>
      <tbody><tr v-for="code in codes" :key="code">
        <td data-label="基金">{{ fund(code) }}　<small>{{ code }}</small>
          <span v-if="!original[code]" class="tag">新增</span>
          <span v-else-if="!(code in inputs)" class="tag neutral">移除</span>
        </td>
        <td data-label="调仓前">{{ percent(original[code] || 0) }}%</td>
        <td data-label="目标权重">
          <input v-if="code in inputs" v-model.trim="inputs[code]" inputmode="decimal" :disabled="busy"
            :aria-label="code + ' 目标权重'" placeholder="请输入" maxlength="12">
          <span v-else>0</span> %
        </td>
        <td data-label="变化（百分点）">{{ change(code) }}</td>
        <td data-label="操作">
          <button v-if="code in inputs" :disabled="busy" @click="delete inputs[code]">移除</button>
          <button v-else :disabled="busy" @click="inputs[code] = percent(original[code])">恢复</button>
        </td>
      </tr></tbody>
    </table></div>
    <div class="summary">
      <strong :class="{ warn: !valid }" aria-live="polite">合计 {{ Number.isFinite(total) ? Number((total / 1e8).toFixed(8)) + '%' : '—' }}</strong>
      <span v-if="invalid" class="warn">请输入大于 0 且不超过 100 的权重，最多 8 位小数。</span>
      <span v-else-if="!valid" class="warn">目标权重合计须为 100%。</span>
      <ElButton :disabled="!valid || busy" type="primary" @click="calculate">预览调仓</ElButton>
    </div>
    <ElAlert v-if="error && !preview" type="error" :title="error" :closable="false"/>
    <ElAlert v-if="pending.length" type="warning" :closable="false"
      :title="'账户 ' + pending.join('、') + ' 有待处理交易单，请处理后点击“刷新账户”并重新预览。'"/>
    <template v-if="preview">
      <h2>账户持仓对比（元）</h2>
      <p>{{ candidates.length }} 户待调整，{{ preview.rows.length - candidates.length }} 户已达标。
        <span v-if="preview.excluded.length">持仓不匹配，已排除 {{ preview.excluded.join('、') }}。</span>
      </p>
      <template v-if="mobile">
        <table v-for="row in preview.rows" :key="row.account" class="position-comparison">
          <caption>财富账号 {{ row.account }}</caption>
          <thead><tr><th>资产</th><th>调仓前</th><th>预计调仓后</th></tr></thead>
          <tbody>
            <tr><td>现金</td><td>{{ money.format(row.cash) }}</td><td class="after">0.00</td></tr>
            <tr v-for="code in codes" :key="code">
              <td>{{ fund(code) }}</td>
              <td>{{ money.format(row.before[code] || 0) }}</td>
              <td class="after">{{ money.format(row.after[code] || 0) }}</td>
            </tr>
          </tbody>
        </table>
      </template>
      <div v-else-if="preview.rows.length" class="scroll"><table aria-label="账户持仓对比">
        <thead><tr><th>财富账号</th><th>配置</th><th>现金</th><th v-for="code in codes" :key="code">{{ fund(code) }}</th></tr></thead>
        <tbody v-for="row in preview.rows" :key="row.account">
          <tr><td rowspan="2">{{ row.account }}</td><td>调仓前</td><td>{{ money.format(row.cash) }}</td>
            <td v-for="code in codes" :key="code">{{ money.format(row.before[code] || 0) }}</td></tr>
          <tr class="after"><td>预计调仓后</td><td>0.00</td>
            <td v-for="code in codes" :key="code">{{ money.format(row.after[code] || 0) }}</td></tr>
        </tbody>
      </table></div>
      <h2>交易指令 · {{ details.length }} 笔</h2>
      <div v-if="details.length" class="scroll"><table class="record-table" aria-label="交易指令">
        <thead><tr><th>财富账号</th><th>调出</th><th>调入</th><th>转换金额（元）</th><th>调入净值（元）</th><th>预计调入份额</th></tr></thead>
        <tbody><tr v-for="(leg, i) in details" :key="i">
          <td data-label="财富账号">{{ leg.account }}</td><td data-label="调出">{{ fund(leg.source) }}</td><td data-label="调入">{{ fund(leg.target) }}</td><td data-label="转换金额（元）">{{ money.format(leg.amount) }}</td>
          <td data-label="调入净值（元）">{{ leg.referenceNetValue?.toFixed(4) ?? '—' }}</td>
          <td data-label="预计调入份额">{{ leg.quantity?.toFixed(4) ?? '—' }}</td>
        </tr></tbody>
      </table></div>
      <p v-else>没有匹配且需要调仓的账户。</p>
      <ElAlert v-if="error" type="error" :title="error" :closable="false"/>
      <div class="summary">
        <div class="submission-info">
          <small v-if="pending.length" class="warn">账户 {{ pending.join('、') }} 存在待处理交易单。<RouterLink :to="{ path: '/trade-order', query: { status: 'PENDING' } }">查看交易单</RouterLink></small>
          <small v-else-if="!candidates.length">暂无可生成交易单的账户。</small>
          <small v-else>制单时更新标准配置，实际持仓以交割结果为准。</small>
        </div>
        <ElButton type="primary" :disabled="!candidates.length || !!pending.length || busy" @click="confirmPlan">
          批量生成交易单（{{ candidates.length }} 户）
        </ElButton>
      </div>
    </template>
  </section>
</template>

<style scoped>
.editor-head, .summary { display: flex; align-items: center; flex-wrap: wrap; gap: 12px }
.editor-head h2 { margin: 10px auto 14px 0 }
.editor-head .el-select { width: 260px; max-width: 100% }
input { width: 125px; padding: 4px 9px; color: inherit; border: 1px solid #c5d3e1; border-radius: 4px }
input:focus { outline: 2px solid var(--blue) }
.summary { margin: 16px 0; padding: 13px 16px; background: #f4f8fc }
.summary .el-button { margin-left: auto }
.submission-info { flex: 1; min-width: 200px }
@media(max-width:780px){
  .editor-head h2 { flex-basis:100%; margin-bottom:0 }
  .editor-head { justify-content:space-between; gap:4px }
  .position-comparison { table-layout:fixed; white-space:normal; overflow-wrap:anywhere }
  .position-comparison caption { text-align:left; margin:12px 0 6px; font-weight:600 }
  .position-comparison :is(th,td) { padding:6px; text-align:right }
  .position-comparison tr > :first-child { text-align:left }
  .editor-head .el-select { width: 100% }
  .submission-info { min-width: 0; flex-basis: 100% }
  .summary .el-button { margin-left: 0; width: 100% }
}
.warn { color: #b13c22 }
.after { background: #eefaf6; color: #067862 }
.tag { margin-left: 10px }
</style>
