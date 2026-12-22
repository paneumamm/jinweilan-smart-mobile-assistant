<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElAlert, ElButton, ElConfigProvider, ElMessageBox, ElPagination } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { api, session, type Workspace } from '../../api/trade'
import {
  fetchOrders, sourceLabels, statusLabels,
  type OrderSourceType, type OrderStatus, type TradeOrderListVO,
} from '../../api/tradeOrder'

const orders = ref<TradeOrderListVO[]>([])
const accounts = ref<{ id: number; name: string }[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)
const busy = ref(false)
const error = ref('')
const note = ref('')
const scenario = ref('SUCCESS')
const filters = reactive({
  orderNo: '',
  sourceType: '',
  accountId: '' as '' | number,
  status: '',
  from: '',
  to: '',
})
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

async function loadAccounts() {
  try {
    const workspace = await api<Workspace>('workspace')
    accounts.value = workspace.accounts.map(a => ({ id: a.id, name: a.name }))
  } catch {
    // 账户下拉仅用于筛选；工作台快照失败不影响交易单列表本身。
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
  note.value = ''
  await load()
}

function reset() {
  filters.orderNo = ''
  filters.sourceType = ''
  filters.accountId = ''
  filters.status = ''
  filters.from = ''
  filters.to = ''
  scenario.value = 'SUCCESS'
  note.value = ''
  error.value = ''
  void search()
}

function onPageChange(next: number) {
  page.value = next
  note.value = ''
  void load()
}

function onSizeChange(next: number) {
  size.value = next
  page.value = 1
  note.value = ''
  void load()
}

async function send(id: number, body: object) {
  if (busy.value) return
  busy.value = true
  note.value = ''
  error.value = ''
  try {
    const result = await api<string>('orders/' + id + '/decision', body)
    note.value = '交易单 #' + id + ' 已处理 · ' + (statusLabels[result] || result)
    await load()
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}

async function decide(order: TradeOrderListVO) {
  await send(order.id, { scenario: scenario.value })
}

async function reject(order: TradeOrderListVO) {
  const answer = await ElMessageBox.prompt('填写驳回原因（最多 200 字）', '驳回交易单 #' + order.id, {
    inputPattern: /^.{1,200}$/,
    inputErrorMessage: '请填写有效原因',
    confirmButtonText: '确认驳回',
    cancelButtonText: '取消',
  }).catch(() => null)
  if (answer) await send(order.id, { rejection: answer.value })
}

onMounted(() => {
  void loadAccounts()
  void load()
})
</script>

<template>
  <div class="trade-orders">
    <div class="bar">
      <h2>交易单管理</h2>
      <span class="muted">{{ advisor ? '投顾视图' : '交易员视图' }} · 分页查询</span>
      <button :disabled="loading" @click="note = ''; load()">刷新</button>
    </div>

    <ElAlert v-if="error" :title="error" type="error" show-icon @close="error = ''"/>
    <ElAlert v-if="note" :title="note" type="success" show-icon @close="note = ''"/>

    <form class="tools filters" @submit.prevent="search">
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
      <label>创建时间从
        <input v-model="filters.from" class="control" type="datetime-local" aria-label="创建时间起始">
      </label>
      <label>至
        <input v-model="filters.to" class="control" type="datetime-local" aria-label="创建时间结束">
      </label>
      <ElButton native-type="submit" type="primary" :loading="loading">查询</ElButton>
      <ElButton @click="reset">重置</ElButton>
    </form>

    <div v-if="!advisor" class="tools">
      <label>模拟结果（沿用 Phase 1）
        <select v-model="scenario" aria-label="模拟结果">
          <option value="SUCCESS">全部成功</option>
          <option value="FAIL">全部失败</option>
          <option value="PARTIAL">首笔成功，其余失败</option>
          <option value="TIMEOUT">提交超时</option>
        </select>
      </label>
      <small>下单、驳回继续沿用既有 Phase 1 模拟决策；完整操作历史与状态机将在 Phase 4 统一完善，详见详情页操作记录。</small>
    </div>

    <p v-if="loading" class="empty">正在加载交易单…</p>
    <template v-else-if="orders.length">
      <div class="scroll">
        <table>
          <thead>
            <tr>
              <th>交易单编号</th><th>来源</th><th>财富账户</th><th>组合</th>
              <th>申请总金额（元）</th><th>状态</th><th>备注 / 驳回原因</th><th>创建时间</th><th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="o in orders" :key="o.id">
              <td>
                <RouterLink :to="'/trade-order/' + o.id">{{ o.orderNo }}</RouterLink>
                <small> #{{ o.id }}</small>
              </td>
              <td><span class="tag" :class="{ neutral: o.sourceType !== 'OPEN' }">{{ sourceLabels[o.sourceType] || o.sourceType }}</span></td>
              <td>{{ o.accountId }} · {{ o.accountName }}</td>
              <td>{{ o.portfolioName }}</td>
              <td>{{ money(o.totalAmount) }}</td>
              <td><span class="tag" :class="{ neutral: o.status !== 'PENDING' }">{{ statusLabels[o.status] || o.status }}</span></td>
              <td class="note-cell">
                <div v-if="o.remark" class="remark-line">{{ o.remark }}</div>
                <div v-if="o.rejection" class="reason">驳回原因：{{ o.rejection }}</div>
                <span v-if="!o.remark && !o.rejection" class="muted">—</span>
              </td>
              <td>{{ time(o.createdAt) }}</td>
              <td>
                <RouterLink :to="'/trade-order/' + o.id">查看详情</RouterLink>
                <template v-if="!advisor && o.status === 'PENDING'">
                  <button :disabled="busy" @click="decide(o)">一键下单</button>
                  <button :disabled="busy" @click="reject(o)">驳回</button>
                </template>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div class="pager">
        <ElConfigProvider :locale="zhCn">
          <ElPagination
            :current-page="page" :page-size="size" :total="total"
            :page-sizes="[10, 20, 50, 100]"
            layout="total, sizes, prev, pager, next, jumper"
            @current-change="onPageChange" @size-change="onSizeChange"/>
        </ElConfigProvider>
      </div>
    </template>
    <p v-else class="empty">暂无符合条件的交易单</p>
  </div>
</template>

<style scoped>
.filters label{white-space:nowrap}
.control{height:33px;border:1px solid #d6dfe7;border-radius:3px;color:#384a60;background:white;padding:0 10px}
.control[type="text"]{width:160px}
.control[type="datetime-local"]{width:205px}
.pager{display:flex;justify-content:flex-end;margin-top:18px}
td button{margin-left:8px}
.note-cell{white-space:normal;min-width:160px;max-width:240px}
.remark-line{color:#40546d;overflow-wrap:anywhere}
.note-cell .reason{font-size:12px;line-height:1.7}
</style>
