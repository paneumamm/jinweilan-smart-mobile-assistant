<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useMobile } from '../../useMobile'
import { useRoute, useRouter } from 'vue-router'
import { ElAlert, ElButton, ElConfigProvider, ElPagination } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { api, session, type Workspace } from '../../api/trade'
import { duplicateOrders, type Duplicate } from './orderInsights'
import TradeOrderDecision from '../../components/TradeOrderDecision.vue'
import {
  fetchOrders, sourceLabels, statusLabels,
  type OrderSourceType, type OrderStatus, type TradeOrderListVO,
} from '../../api/tradeOrder'

const mobile = useMobile()
const expanded = ref(false)
const route = useRoute()
const router = useRouter()
const orders = ref<TradeOrderListVO[]>([])
const accounts = ref<{ id: number; name: string }[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)
const error = ref('')
const decisionNotice = ref<{ type: 'success' | 'warning' | 'error' | 'info'; text: string } | null>(null)
const filters = reactive({
  orderNo: '',
  sourceType: '',
  accountId: '' as '' | number,
  status: '',
  from: '',
  to: '',
})
const filterCount = computed(() => Object.values(filters).filter(value => value !== '').length)
const advisor = computed(() => session.value?.role === 'advisor')
const sourceOptions: OrderSourceType[] = ['OPEN', 'PORTFOLIO_REBALANCE', 'ACCOUNT_REBALANCE', 'CORRECTION']
const statusOptions: OrderStatus[] = ['PENDING', 'SUCCESS', 'PARTIAL', 'FAIL', 'REJECTED']

const money = (value: number) => Number(value).toLocaleString('zh-CN', {
  minimumFractionDigits: 2, maximumFractionDigits: 2,
})
const time = (value: string) => {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString('zh-CN', { hour12: false })
}
const toIso = (local: string) => {
  if (!local) return undefined
  const date = new Date(local)
  return Number.isNaN(date.getTime()) ? undefined : date.toISOString()
}

const warnings = ref(new Map<number, Duplicate[]>())
const scanError = ref(false)
let scan = 0
async function loadAccounts() {
  const seq = ++scan
  try {
    const workspace = await api<Workspace>('workspace')
    if (seq !== scan) return
    warnings.value = duplicateOrders(workspace)
    scanError.value = false
    accounts.value = workspace.accounts.map(a => ({ id: a.id, name: a.name }))
  } catch {
    if (seq !== scan) return
    scanError.value = true
    warnings.value.clear()
    accounts.value = []
  }
}

async function load() {
  if (!session.value) return
  error.value = ''
  loading.value = true
  try {
    const result = await fetchOrders({
      orderNo: filters.orderNo.trim() || undefined,
      sourceType: filters.sourceType || undefined,
      accountId: filters.accountId === '' ? undefined : Number(filters.accountId),
      status: filters.status || undefined,
      createdFrom: toIso(filters.from),
      createdTo: toIso(filters.to),
      page: page.value,
      size: size.value,
    })
    void loadAccounts()
    orders.value = result.items
    total.value = result.total
    if (page.value > 1 && result.items.length === 0 && result.total > 0) {
      page.value = Math.max(1, Math.ceil(result.total / result.size))
      await load()
    }
  } catch (e) {
    error.value = (e as Error).message
    orders.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

async function search() {
  page.value = 1
  decisionNotice.value = null
  await load()
}

function reset() {
  filters.orderNo = ''
  filters.sourceType = ''
  filters.accountId = ''
  filters.status = ''
  filters.from = ''
  filters.to = ''
  decisionNotice.value = null
  error.value = ''
  if (route.query.status || route.query.accountId) {
    void router.replace({ path: route.path, query: {} })
  } else {
    void search()
  }
}

function onPageChange(next: number) {
  page.value = next
  decisionNotice.value = null
  void load()
}

function onSizeChange(next: number) {
  size.value = next
  page.value = 1
  decisionNotice.value = null
  void load()
}

function applyLinkedFilters() {
  if (route.path !== '/trade-order') return
  const status = route.query.status
  filters.status = typeof status === 'string' && statusOptions.includes(status as OrderStatus) ? status : ''
  const accountId = Number(route.query.accountId)
  filters.accountId = Number.isSafeInteger(accountId) && accountId > 0 ? accountId : ''
  void search()
}

watch(() => [route.query.status, route.query.accountId], applyLinkedFilters)
onMounted(() => {
  applyLinkedFilters()
})
</script>

<template>
  <div class="trade-orders">
    <div class="bar">
      <h2>交易单管理</h2>
      <span class="muted">{{ advisor ? '投顾视图' : '交易员视图' }} · 分页查询</span>
      <button :disabled="loading" @click="decisionNotice = null; load()">刷新</button>
    </div>

    <ElAlert v-if="error" :title="error" type="error" show-icon @close="error = ''"/>
    <ElAlert v-if="decisionNotice" :title="decisionNotice.text" :type="decisionNotice.type" show-icon @close="decisionNotice = null"/>

    <ElAlert v-if="scanError" type="warning" title="重复交易检查暂不可用，请刷新后核对。"/>
    <button v-if="mobile" class="filter-toggle" aria-controls="order-filters" :aria-expanded="expanded" @click="expanded = !expanded">
      {{ expanded ? '收起筛选' : '筛选交易单' }}{{ filterCount ? '（' + filterCount + '）' : '' }}
      <span aria-hidden="true">{{ expanded ? '▴' : '▾' }}</span>
    </button>
    <form v-show="!mobile || expanded" id="order-filters" class="tools filters" @submit.prevent="search">
      <label>交易单号
        <input v-model.trim="filters.orderNo" class="control" type="text" maxlength="32" placeholder="支持编号片段">
      </label>
      <label>来源
        <select v-model="filters.sourceType" aria-label="交易来源">
          <option value="">全部</option>
          <option v-for="s in sourceOptions" :key="s" :value="s">{{ sourceLabels[s] }}</option>
        </select>
      </label>
      <label>账户
        <select v-model="filters.accountId" aria-label="财富账户">
          <option value="">全部账户</option>
          <option v-for="a in accounts" :key="a.id" :value="a.id">{{ a.id }} · {{ a.name }}</option>
        </select>
      </label>
      <label>状态
        <select v-model="filters.status" aria-label="交易单状态">
          <option value="">全部</option>
          <option v-for="s in statusOptions" :key="s" :value="s">{{ statusLabels[s] }}</option>
        </select>
      </label>
      <div class="date-range">
        <label>创建时间从
          <input v-model="filters.from" class="control" type="datetime-local" aria-label="创建时间起始">
        </label>
        <label>至
          <input v-model="filters.to" class="control" type="datetime-local" aria-label="创建时间结束">
        </label>
      </div>
      <div class="action-group">
        <ElButton native-type="submit" type="primary" :loading="loading">查询</ElButton>
        <ElButton @click="reset">重置</ElButton>
      </div>
    </form>

    <p v-if="loading" class="empty">正在加载交易单…</p>
    <template v-else-if="orders.length">
      <div class="scroll desktop-orders">
        <table>
          <thead>
            <tr>
              <th>交易单编号</th><th>来源</th><th>财富账户</th><th>组合</th>
              <th class="numeric">申请总金额（元）</th><th>状态</th><th>备注 / 驳回原因</th><th>创建时间</th><th class="order-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="o in orders" :key="o.id">
              <td>
                <RouterLink :to="'/trade-order/' + o.id">{{ o.orderNo }}</RouterLink>
                <small> #{{ o.id }}</small>
                <RouterLink v-if="warnings.has(o.id)" class="repeat-label" :to="'/trade-order/' + o.id">疑似重复 · {{ warnings.get(o.id)?.length }} 笔</RouterLink>
              </td>
              <td><span class="tag" :class="{ neutral: o.sourceType !== 'OPEN' }">{{ sourceLabels[o.sourceType] || o.sourceType }}</span></td>
              <td>{{ o.accountId }} · {{ o.accountName }}</td>
              <td>{{ o.portfolioName }}</td>
              <td class="numeric">{{ money(o.totalAmount) }}</td>
              <td><span class="tag" :class="'status-' + o.status.toLowerCase()">{{ statusLabels[o.status] || o.status }}</span></td>
              <td class="note-cell">
                <div v-if="o.remark" class="remark-line">{{ o.remark }}</div>
                <div v-if="o.rejection" class="reason">驳回原因：{{ o.rejection }}</div>
                <span v-if="!o.remark && !o.rejection" class="muted">—</span>
              </td>
              <td>{{ time(o.createdAt) }}</td>
              <td class="order-actions">
                <RouterLink :to="'/trade-order/' + o.id">查看详情</RouterLink>
                <TradeOrderDecision :order="o" @changed="load" @notify="decisionNotice = $event"/>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <ul class="mobile-orders" aria-label="交易单">
        <li v-for="o in orders" :key="o.id" class="order-card">
          <div class="order-card-header">
            <strong>{{ o.accountId }} · {{ o.accountName }}</strong>
            <span class="tag" :class="'status-' + o.status.toLowerCase()">{{ statusLabels[o.status] || o.status }}</span>
          </div>
          <p class="order-card-reference">{{ o.orderNo }} · {{ sourceLabels[o.sourceType] || o.sourceType }}</p>
          <RouterLink v-if="warnings.has(o.id)" class="repeat-label" :to="'/trade-order/' + o.id">疑似重复 · {{ warnings.get(o.id)?.length }} 笔</RouterLink>
          <div class="order-card-footer">
            <div class="order-card-amount">
              <span class="muted">申请总金额（元）</span>
              <strong>{{ money(o.totalAmount) }}</strong>
            </div>
            <RouterLink class="order-card-link" :to="'/trade-order/' + o.id" :aria-label="`查看详情：${o.orderNo}`">
              查看详情 <span aria-hidden="true">›</span>
            </RouterLink>
          </div>
        </li>
      </ul>
      <div class="pager">
        <ElConfigProvider :locale="zhCn">
          <ElPagination
            class="desktop-pagination"
            :current-page="page" :page-size="size" :total="total"
            :page-sizes="[10, 20, 50, 100]"
            layout="total, sizes, prev, pager, next, jumper"
            @current-change="onPageChange" @size-change="onSizeChange"/>
          <ElPagination
            class="mobile-pagination"
            :current-page="page" :page-size="size" :total="total" :pager-count="3"
            layout="prev, pager, next"
            @current-change="onPageChange"/>
        </ElConfigProvider>
      </div>
    </template>
    <p v-else class="empty">暂无符合条件的交易单 <button type="button" @click="reset">清空筛选</button></p>
  </div>
</template>

<style scoped>
.repeat-label { display:block; width:fit-content; font-size:12px; border-radius:5px; background:#fff3d9; color:#91470b; padding:2px 8px; margin-top:4px }
.filters label{white-space:nowrap}
.control{height:33px;border:1px solid #d6dfe7;border-radius:3px;color:#384a60;background:white;padding:0 10px}
.control[type="text"]{width:160px}
.control[type="datetime-local"]{width:205px}
.pager{display:flex;justify-content:flex-end;margin-top:18px}
.mobile-orders,.mobile-pagination{display:none}
.desktop-orders table{border-collapse:separate;border-spacing:0}
.desktop-orders th,.desktop-orders td{border-left:0;border-top:0}
.desktop-orders tr>*:first-child{border-left:1px solid var(--line)}
.desktop-orders thead th{border-top:1px solid var(--line)}
.order-actions{position:sticky;right:0;z-index:1;white-space:nowrap;box-shadow:-1px 0 var(--line)}
td.order-actions{background:#fff}
th.order-actions{background:#f2f6fa}
.order-actions :deep(.order-decision){margin-left:8px}
td button{margin-left:8px}
.desktop-orders th,.desktop-orders td{padding-inline:7px}
.note-cell{white-space:normal;min-width:112px;max-width:240px}
.remark-line{color:#40546d;overflow-wrap:anywhere}
.note-cell .reason{font-size:12px;line-height:1.7}

@media(max-width:780px){
  .bar > .muted { display:none }
  .filter-toggle{display:flex;align-items:center;justify-content:space-between;width:100%;min-height:44px;background:#eef4f9;padding:0 12px;color:#245784}
  .desktop-orders,.desktop-pagination{display:none}
  .mobile-orders{display:grid;gap:10px;margin:14px 0 0;padding:0;list-style:none}
  .order-card{min-width:0;padding:12px;border:1px solid var(--line);border-radius:6px}
  .order-card-header,.order-card-footer{display:flex;align-items:center;justify-content:space-between;gap:12px}
  .order-card-header strong,.order-card-amount{min-width:0;overflow-wrap:anywhere}
  .order-card-header .tag,.order-card-link{flex-shrink:0;white-space:nowrap}
  .order-card-reference{margin:5px 0 8px;color:#566780;font-size:12px;overflow-wrap:anywhere}
  .order-card-footer{border-top:1px solid var(--line);padding-top:8px}
  .order-card-amount{display:grid;gap:2px;font-variant-numeric:tabular-nums}
  .order-card-amount .muted{font-size:12px}
  .order-card-amount strong{font-size:21px}
  .order-card-link{font-weight:600;display:inline-flex;align-items:center;min-height:44px;gap:6px;padding:0 8px}
  .pager{justify-content:center}
  .mobile-pagination{display:flex}
}
</style>
