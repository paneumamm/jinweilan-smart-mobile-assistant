<script setup lang="ts">
import { useMobile } from '../useMobile'
import { ref, watch } from 'vue'
import {
  ElAlert, ElButton, ElDescriptions, ElDescriptionsItem, ElDialog, ElInput,
  ElOption, ElPagination, ElSelect, ElTable, ElTableColumn, ElTag,
} from 'element-plus'
import { api, session } from '../api/trade'
import { getSettlement, listSettlements, type SettlementRow } from '../api/settlement'

const mobile = useMobile()
const accounts = ref<{ id: number; name: string }[]>([])
const account = ref<number | undefined>(undefined)
const outcome = ref('')
const kind = ref('')
const fund = ref('')
const category = ref('')
const page = ref(1)
const size = ref(10)
const total = ref(0)
const rows = ref<SettlementRow[]>([])
const loading = ref(false)
const error = ref('')
const detail = ref<SettlementRow | null>(null)
const detailVisible = ref(false)

const label: Record<string, string> = {
  OPEN: '建仓', REBALANCE: '调仓', CORRECTION: '差错处理',
  SUCCESS: '成功', FAIL: '失败', PARTIAL: '部分成功',
  PENDING: '待处理', REJECTED: '已驳回',
}

const time = (text: string | null) => text ? new Date(text).toLocaleString('zh-CN', { hour12: false }) : '—'
const money = (value: number | null) => (value ?? 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const fundName = (name: string | null, code: string | null) => name || code || '现金'
const statusLabel = (value: string | null) => value ? (label[value] || value) : '—'

async function loadAccounts() {
  if (!session.value) {
    accounts.value = []
    return
  }
  try {
    const data = await api<{ accounts: { id: number; name: string }[] }>('workspace')
    accounts.value = data.accounts
  } catch {
    accounts.value = []
  }
}

async function load() {
  if (!session.value) return
  loading.value = true
  error.value = ''
  try {
    const result = await listSettlements({
      account: account.value, outcome: outcome.value, kind: kind.value,
      fund: fund.value, category: category.value, page: page.value, size: size.value,
    })
    rows.value = result.items
    total.value = result.total
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  void load()
}

function reset() {
  account.value = undefined
  outcome.value = ''
  kind.value = ''
  fund.value = ''
  category.value = ''
  search()
}

async function showDetail(id: number) {
  error.value = ''
  try {
    detail.value = await getSettlement(id)
    detailVisible.value = true
  } catch (e) {
    error.value = (e as Error).message
  }
}

function changePage(value: number) {
  page.value = value
  void load()
}

function changeSize(value: number) {
  size.value = value
  page.value = 1
  void load()
}

watch(() => session.value?.token, (token) => {
  if (token) {
    void loadAccounts()
    void load()
  } else {
    rows.value = []
    total.value = 0
    accounts.value = []
  }
}, { immediate: true })
</script>

<template>
  <div class="module-page settlement-page">
    <div class="bar">
      <h2>{{ $route.meta.title }}</h2>
      <span class="muted">{{ session?.role === 'advisor' ? '投顾' : '交易员' }}视图</span>
      <button :disabled="loading" @click="load">刷新</button>
    </div>
    <p class="page-description">{{ $route.meta.desc }}</p>
    <ElAlert v-if="error" :title="error" type="error" @close="error=''"/>
    <section v-if="!session">请先登录后查看交割信息。<RouterLink to="/login">前往登录 →</RouterLink></section>
    <template v-else>
      <div class="tools">
        <label>财富账户
          <ElSelect v-model="account" clearable placeholder="全部账户" style="width: 170px" @change="search">
            <ElOption v-for="a in accounts" :key="a.id" :label="a.id + ' · ' + a.name" :value="a.id"/>
          </ElSelect>
        </label>
        <label>结果
          <ElSelect v-model="outcome" clearable placeholder="全部" style="width: 110px" @change="search">
            <ElOption label="成功" value="SUCCESS"/><ElOption label="失败" value="FAIL"/>
          </ElSelect>
        </label>
        <label>类型
          <ElSelect v-model="kind" clearable placeholder="全部" style="width: 130px" @change="search">
            <ElOption label="建仓" value="OPEN"/><ElOption label="调仓" value="REBALANCE"/>
            <ElOption label="差错处理" value="CORRECTION"/>
          </ElSelect>
        </label>
        <label>基金代码
          <ElInput v-model="fund" clearable placeholder="来源或目标" style="width: 140px"
                   @keyup.enter="search" @clear="search"/>
        </label>
        <label>基金类别
          <ElInput v-model="category" clearable placeholder="如：混合" style="width: 120px"
                   @keyup.enter="search" @clear="search"/>
        </label>
        <div class="action-group"><ElButton type="primary" :loading="loading" @click="search">查询</ElButton>
          <ElButton @click="reset">重置</ElButton></div>
      </div>

      <ul v-if="mobile" class="records">
        <li v-for="row in rows" :key="row.settlementId">
          <div class="record-head">
            <strong>{{ row.accountId }} · {{ row.accountName }}</strong>
            <ElTag :type="row.outcome === 'SUCCESS' ? 'success' : 'danger'">{{ label[row.outcome] || row.outcome }}</ElTag>
          </div>
          <p class="muted">交割 #{{ row.settlementId }} · {{ label[row.orderKind] || row.orderKind }} · {{ time(row.settledAt) }}</p>
          <p>{{ fundName(row.sourceName, row.sourceCode) }} → {{ fundName(row.targetName, row.targetCode) }}</p>
          <p>指令 {{ money(row.amount) }} · 成交 <b>{{ money(row.executed) }}</b> 元</p>
          <RouterLink v-if="row.newOrderId" :to="'/trade-order/' + row.newOrderId">重发 #{{ row.newOrderId }} · {{ statusLabel(row.retryStatus) }}</RouterLink>
          <div class="record-actions">
            <RouterLink :to="'/trade-order/' + row.orderId">交易单 #{{ row.orderId }}</RouterLink>
            <ElButton link type="primary" @click="showDetail(row.settlementId)">查看详情</ElButton>
          </div>
        </li>
        <li v-if="!rows.length" class="empty">{{ loading ? '正在加载交割结果…' : '暂无交割结果' }}</li>
      </ul>
      <ElTable v-else :data="rows" stripe :empty-text="loading ? '正在加载交割结果…' : '暂无交割结果'">
        <ElTableColumn prop="settlementId" label="交割单" width="80"/>
        <ElTableColumn label="时间" width="162">
          <template #default="{ row }">{{ time(row.settledAt) }}</template>
        </ElTableColumn>
        <ElTableColumn label="账户" min-width="140">
          <template #default="{ row }">{{ row.accountId }} · {{ row.accountName }}</template>
        </ElTableColumn>
        <ElTableColumn label="交易单" width="78">
          <template #default="{ row }"><RouterLink :to="'/trade-order/' + row.orderId">#{{ row.orderId }}</RouterLink></template>
        </ElTableColumn>
        <ElTableColumn label="类型" width="90">
          <template #default="{ row }">{{ label[row.orderKind] || row.orderKind }}</template>
        </ElTableColumn>
        <ElTableColumn label="来源 → 目标" min-width="165">
          <template #default="{ row }">
            {{ fundName(row.sourceName, row.sourceCode) }} → {{ fundName(row.targetName, row.targetCode) }}
          </template>
        </ElTableColumn>
        <ElTableColumn align="right" label="指令金额" width="110">
          <template #default="{ row }">{{ money(row.amount) }}</template>
        </ElTableColumn>
        <ElTableColumn align="right" label="成交金额" width="110">
          <template #default="{ row }">{{ money(row.executed) }}</template>
        </ElTableColumn>
        <ElTableColumn label="结果" width="72">
          <template #default="{ row }">
            <ElTag :type="row.outcome === 'SUCCESS' ? 'success' : 'danger'">
              {{ label[row.outcome] || row.outcome }}
            </ElTag>
          </template>
        </ElTableColumn>
        <ElTableColumn label="重发" width="104">
          <template #default="{ row }">
            <RouterLink v-if="row.newOrderId" :to="'/trade-order/' + row.newOrderId">#{{ row.newOrderId }} · {{ statusLabel(row.retryStatus) }}</RouterLink>
            <span v-else>—</span>
          </template>
        </ElTableColumn>
        <ElTableColumn fixed="right" label="操作" width="66">
          <template #default="{ row }">
            <ElButton link type="primary" @click="showDetail(row.settlementId)">详情</ElButton>
          </template>
        </ElTableColumn>
      </ElTable>

      <div class="pager">
        <ElPagination :current-page="page" :page-size="size" :page-sizes="[10, 20, 50, 100]" :total="total"
                      :pager-count="mobile ? 3 : 7" layout="total, sizes, prev, pager, next" @current-change="changePage"
                      @size-change="changeSize"/>
      </div>

      <ElDialog v-model="detailVisible" title="交割单详情" width="720px">
        <ElDescriptions v-if="detail" :column="mobile ? 1 : 2" border>
          <ElDescriptionsItem label="交割单号">#{{ detail.settlementId }}</ElDescriptionsItem>
          <ElDescriptionsItem label="执行编号">{{ detail.executionId }}</ElDescriptionsItem>
          <ElDescriptionsItem label="交割结果">{{ label[detail.outcome] || detail.outcome }}</ElDescriptionsItem>
          <ElDescriptionsItem label="交割时间">{{ time(detail.settledAt) }}</ElDescriptionsItem>
          <ElDescriptionsItem label="财富账户">{{ detail.accountId }} · {{ detail.accountName }}</ElDescriptionsItem>
          <ElDescriptionsItem label="交易单">#{{ detail.orderId }} · {{ label[detail.orderKind] || detail.orderKind }}</ElDescriptionsItem>
          <ElDescriptionsItem label="来源">{{ fundName(detail.sourceName, detail.sourceCode) }}</ElDescriptionsItem>
          <ElDescriptionsItem label="目标">{{ fundName(detail.targetName, detail.targetCode) }}</ElDescriptionsItem>
          <ElDescriptionsItem label="类别">{{ detail.category }}</ElDescriptionsItem>
          <ElDescriptionsItem label="指令金额">{{ money(detail.amount) }} 元</ElDescriptionsItem>
          <ElDescriptionsItem label="成交金额">{{ money(detail.executed) }} 元</ElDescriptionsItem>
          <ElDescriptionsItem label="失败原因">{{ detail.reason || '—' }}</ElDescriptionsItem>
          <ElDescriptionsItem label="重发交易单" :span="mobile ? 1 : 2">
            <span v-if="detail.newOrderId">
              #{{ detail.newOrderId }} · {{ statusLabel(detail.retryStatus) }} · {{ time(detail.retriedAt) }}
            </span>
            <span v-else>未重发</span>
          </ElDescriptionsItem>
        </ElDescriptions>
      </ElDialog>
    </template>
  </div>
</template>

<style scoped>
.pager { display: flex; justify-content: flex-end; margin-top: 16px; }
</style>
