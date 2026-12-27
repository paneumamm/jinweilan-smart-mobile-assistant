<script setup lang="ts">
import { useMobile } from '../useMobile'
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  ElAlert, ElButton, ElDescriptions, ElDescriptionsItem, ElDialog, ElInput,
  ElOption, ElPagination, ElSelect, ElTabPane, ElTable, ElTableColumn, ElTabs, ElTag,
} from 'element-plus'
import { api, session } from '../api/trade'
import {
  getCorrection, listAlternatives, listCorrections, listFailedSettlements,
  resendCorrection, type AlternativeFund, type CorrectionRow,
} from '../api/correction'
import { getSettlement, type SettlementRow } from '../api/settlement'

const mobile = useMobile()
const advisor = computed(() => session.value?.role === 'advisor')
const route = useRoute()
const accounts = ref<{ id: number; name: string }[]>([])
const tab = ref('failed')
const error = ref('')
const note = ref('')

const fAccount = ref<number | undefined>(Number(route.query.account) || undefined)
const fCategory = ref('')
const fState = ref('UNRETRIED')
const fPage = ref(1)
const fSize = ref(10)
const fTotal = ref(0)
const failed = ref<SettlementRow[]>([])
const fLoading = ref(false)

const hAccount = ref<number | undefined>(undefined)
const hStatus = ref('')
const hPage = ref(1)
const hSize = ref(10)
const hTotal = ref(0)
const history = ref<CorrectionRow[]>([])
const hLoading = ref(false)

const planVisible = ref(false)
const selected = ref<SettlementRow | null>(null)
const alternatives = ref<AlternativeFund[]>([])
const target = ref('')
const pending = ref(false)

const detailVisible = ref(false)
const detail = ref<CorrectionRow | null>(null)

const label: Record<string, string> = {
  OPEN: '建仓', REBALANCE: '调仓', CORRECTION: '差错处理',
  SUCCESS: '成功', FAIL: '失败', PARTIAL: '部分成功',
  PENDING: '待处理', REJECTED: '已驳回',
}

const time = (text: string | null) => text ? new Date(text).toLocaleString('zh-CN', { hour12: false }) : '—'
const money = (value: number | null) => (value ?? 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const fundName = (name: string | null, code: string | null) => name || code || '现金'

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

async function loadFailed() {
  if (!session.value) return
  fLoading.value = true
  error.value = ''
  try {
    const result = await listFailedSettlements({
      account: fAccount.value, category: fCategory.value, state: fState.value,
      page: fPage.value, size: fSize.value,
    })
    failed.value = result.items
    fTotal.value = result.total
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    fLoading.value = false
  }
}

async function loadHistory() {
  if (!session.value) return
  hLoading.value = true
  error.value = ''
  try {
    const result = await listCorrections({
      account: hAccount.value, status: hStatus.value, page: hPage.value, size: hSize.value,
    })
    history.value = result.items
    hTotal.value = result.total
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    hLoading.value = false
  }
}

function searchFailed() {
  fPage.value = 1
  void loadFailed()
}

function searchHistory() {
  hPage.value = 1
  void loadHistory()
}

function resetFailed() {
  fAccount.value = undefined
  fCategory.value = ''
  fState.value = 'UNRETRIED'
  searchFailed()
}

function resetHistory() {
  hAccount.value = undefined
  hStatus.value = ''
  searchHistory()
}

async function openRequestedPlan() {
  const id = Number(route.query.settlement)
  if (!advisor.value || !Number.isSafeInteger(id) || id <= 0) return
  try {
    const row = await getSettlement(id)
    if (row.outcome === 'FAIL' && row.accountId === fAccount.value && !row.newOrderId) {
      await openPlan(row)
    } else {
      note.value = '该交割单已处理或不属于当前账户，请刷新调仓结果。'
    }
  } catch (e) {
    error.value = (e as Error).message
  }
}

async function openPlan(row: SettlementRow) {
  if (row.newOrderId) return
  error.value = ''
  note.value = ''
  target.value = ''
  alternatives.value = []
  selected.value = row
  planVisible.value = true
  try {
    alternatives.value = await listAlternatives(row.settlementId)
  } catch (e) {
    error.value = (e as Error).message
    planVisible.value = false
  }
}

async function submitPlan() {
  if (!selected.value || !target.value || pending.value) return
  pending.value = true
  error.value = ''
  note.value = ''
  try {
    const orderId = await resendCorrection(selected.value.settlementId, target.value)
    planVisible.value = false
    note.value = '已生成重发交易单 #' + orderId + '，等待交易员复核处理。'
    await Promise.all([loadFailed(), loadHistory()])
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    pending.value = false
  }
}

async function showDetail(row: CorrectionRow) {
  error.value = ''
  try {
    detail.value = await getCorrection(row.settlementId)
    detailVisible.value = true
  } catch (e) {
    error.value = (e as Error).message
  }
}

function changeFailedPage(value: number) {
  fPage.value = value
  void loadFailed()
}

function changeFailedSize(value: number) {
  fSize.value = value
  fPage.value = 1
  void loadFailed()
}

function changeHistoryPage(value: number) {
  hPage.value = value
  void loadHistory()
}

function changeHistorySize(value: number) {
  hSize.value = value
  hPage.value = 1
  void loadHistory()
}

watch(tab, (value) => {
  if (value === 'history') void loadHistory()
  else void loadFailed()
})

watch(() => session.value?.token, (token) => {
  if (token) {
    void loadAccounts()
    void loadFailed()
    void loadHistory()
    void openRequestedPlan()
  } else {
    failed.value = []
    history.value = []
    fTotal.value = 0
    hTotal.value = 0
    accounts.value = []
  }
}, { immediate: true })
</script>

<template>
  <div class="module-page correction-page">
    <div class="bar">
      <h2>{{ $route.meta.title }}</h2>
      <span class="muted">{{ advisor ? '投顾' : '交易员' }}视图</span>
      <button :disabled="fLoading || hLoading" @click="tab === 'history' ? loadHistory() : loadFailed()">刷新</button>
    </div>
    <p class="page-description">{{ $route.meta.desc }}</p>
    <ElAlert v-if="error" :title="error" type="error" @close="error=''"/>
    <ElAlert v-if="note" :title="note" type="success" @close="note=''"/>
    <RouterLink v-if="route.query.order" :to="'/trade-order/' + route.query.order + '#rebalance-result'">
      返回调仓结果
    </RouterLink>
    <section v-if="!session">请先登录后查看差错处理信息。<RouterLink to="/login">前往登录 →</RouterLink></section>
    <template v-else>
      <ElTabs v-model="tab">
        <ElTabPane label="待处理失败交割" name="failed">
          <div class="tools">
            <label>财富账户
              <ElSelect v-model="fAccount" clearable placeholder="全部账户" style="width: 170px" @change="searchFailed">
                <ElOption v-for="a in accounts" :key="a.id" :label="a.id + ' · ' + a.name" :value="a.id"/>
              </ElSelect>
            </label>
            <label>重发状态
              <ElSelect v-model="fState" style="width: 130px" @change="searchFailed">
                <ElOption label="未重发" value="UNRETRIED"/><ElOption label="已重发" value="RETRIED"/>
                <ElOption label="全部" value="ALL"/>
              </ElSelect>
            </label>
            <label>基金类别
              <ElInput v-model="fCategory" clearable placeholder="如：混合" style="width: 140px"
                       @keyup.enter="searchFailed" @clear="searchFailed"/>
            </label>
            <div class="action-group"><ElButton type="primary" :loading="fLoading" @click="searchFailed">查询</ElButton>
              <ElButton @click="resetFailed">重置</ElButton></div>
          </div>

          <ul v-if="mobile" class="records">
            <li v-for="row in failed" :key="row.settlementId">
              <div class="record-head">
                <strong>{{ row.accountId }} · {{ row.accountName }}</strong>
                <RouterLink v-if="row.newOrderId" :to="'/trade-order/' + row.newOrderId">重发 #{{ row.newOrderId }} · {{ row.retryStatus ? (label[row.retryStatus] || row.retryStatus) : '—' }}</RouterLink>
                <ElTag v-else type="warning">未重发</ElTag>
              </div>
              <p class="muted">交割 #{{ row.settlementId }} · {{ row.category }}</p>
              <p>{{ fundName(row.sourceName, row.sourceCode) }} → {{ fundName(row.targetName, row.targetCode) }}</p>
              <p>指令 {{ money(row.amount) }} · 成交 <b>{{ money(row.executed) }}</b> 元</p>
              <p class="reason">失败原因：{{ row.reason || '—' }}</p>
              <div class="record-actions">
                <RouterLink :to="'/trade-order/' + row.orderId">原交易单 #{{ row.orderId }}</RouterLink>
                <ElButton v-if="!row.newOrderId && advisor" type="primary" @click="openPlan(row)">差错处理</ElButton>
                <span v-else-if="!advisor" class="muted">只读</span>
              </div>
            </li>
            <li v-if="!failed.length" class="empty">{{ fLoading ? '正在加载失败交割…' : '暂无失败交割单' }}</li>
          </ul>
          <ElTable v-else :data="failed" stripe :empty-text="fLoading ? '正在加载失败交割…' : '暂无失败交割单'">
            <ElTableColumn prop="settlementId" label="交割单" width="80"/>
            <ElTableColumn label="账户" min-width="140">
              <template #default="{ row }">{{ row.accountId }} · {{ row.accountName }}</template>
            </ElTableColumn>
            <ElTableColumn label="原交易单" width="90">
              <template #default="{ row }"><RouterLink :to="'/trade-order/' + row.orderId">#{{ row.orderId }}</RouterLink></template>
            </ElTableColumn>
            <ElTableColumn label="原来源 → 原目标" min-width="190">
              <template #default="{ row }">
                {{ fundName(row.sourceName, row.sourceCode) }} → {{ fundName(row.targetName, row.targetCode) }}
              </template>
            </ElTableColumn>
            <ElTableColumn prop="category" label="类别" width="90"/>
            <ElTableColumn align="right" label="指令 / 成交" width="150">
              <template #default="{ row }">{{ money(row.amount) }} / {{ money(row.executed) }}</template>
            </ElTableColumn>
            <ElTableColumn label="失败原因" min-width="150">
              <template #default="{ row }">{{ row.reason || '—' }}</template>
            </ElTableColumn>
            <ElTableColumn label="重发" min-width="130">
              <template #default="{ row }">
                <RouterLink v-if="row.newOrderId" :to="'/trade-order/' + row.newOrderId">#{{ row.newOrderId }} · {{ row.retryStatus ? (label[row.retryStatus] || row.retryStatus) : '—' }}</RouterLink>
                <ElTag v-else type="warning">未重发</ElTag>
              </template>
            </ElTableColumn>
            <ElTableColumn fixed="right" label="操作" width="110">
              <template #default="{ row }">
                <span v-if="row.newOrderId">—</span>
                <ElButton v-else-if="advisor" link type="primary" @click="openPlan(row)">差错处理</ElButton>
                <span v-else>只读</span>
              </template>
            </ElTableColumn>
          </ElTable>

          <div class="pager">
            <ElPagination :current-page="fPage" :page-size="fSize" :page-sizes="[10, 20, 50, 100]"
                          :total="fTotal" :pager-count="mobile ? 3 : 7" layout="total, sizes, prev, pager, next"
                          @current-change="changeFailedPage" @size-change="changeFailedSize"/>
          </div>
        </ElTabPane>

        <ElTabPane label="重发历史" name="history">
          <div class="tools">
            <label>财富账户
              <ElSelect v-model="hAccount" clearable placeholder="全部账户" style="width: 170px" @change="searchHistory">
                <ElOption v-for="a in accounts" :key="a.id" :label="a.id + ' · ' + a.name" :value="a.id"/>
              </ElSelect>
            </label>
            <label>重发单状态
              <ElSelect v-model="hStatus" clearable placeholder="全部" style="width: 130px" @change="searchHistory">
                <ElOption label="待处理" value="PENDING"/><ElOption label="成功" value="SUCCESS"/>
                <ElOption label="部分成功" value="PARTIAL"/><ElOption label="失败" value="FAIL"/>
                <ElOption label="已驳回" value="REJECTED"/>
              </ElSelect>
            </label>
            <div class="action-group"><ElButton type="primary" :loading="hLoading" @click="searchHistory">查询</ElButton>
              <ElButton @click="resetHistory">重置</ElButton></div>
          </div>

          <ul v-if="mobile" class="records">
            <li v-for="row in history" :key="row.settlementId">
              <div class="record-head">
                <strong>{{ row.accountId }} · {{ row.accountName }}</strong>
                <ElTag :type="row.status === 'SUCCESS' ? 'success' : row.status === 'PENDING' ? 'warning' : 'danger'">{{ label[row.status] || row.status }}</ElTag>
              </div>
              <p class="muted">原交割 #{{ row.settlementId }} · {{ row.advisor }} · {{ time(row.retryCreatedAt) }}</p>
              <p>{{ fundName(row.originalTargetName, row.originalTargetCode) }} → {{ fundName(row.targetName, row.targetCode) }}（{{ row.category }}）</p>
              <div class="record-actions">
                <span>原单 #{{ row.originalOrderId }} → 重发 #{{ row.newOrderId }}</span>
                <ElButton link type="primary" @click="showDetail(row)">查看详情</ElButton>
              </div>
            </li>
            <li v-if="!history.length" class="empty">{{ hLoading ? '正在加载重发记录…' : '暂无重发记录' }}</li>
          </ul>
          <ElTable v-else :data="history" stripe :empty-text="hLoading ? '正在加载重发记录…' : '暂无重发记录'">
            <ElTableColumn prop="settlementId" label="原交割单" width="90"/>
            <ElTableColumn label="账户" min-width="140">
              <template #default="{ row }">{{ row.accountId }} · {{ row.accountName }}</template>
            </ElTableColumn>
            <ElTableColumn label="原目标 → 替代基金" min-width="200">
              <template #default="{ row }">
                {{ fundName(row.originalTargetName, row.originalTargetCode) }} →
                {{ fundName(row.targetName, row.targetCode) }}
              </template>
            </ElTableColumn>
            <ElTableColumn prop="category" label="类别" width="90"/>
            <ElTableColumn label="原交易单" width="90">
              <template #default="{ row }">#{{ row.originalOrderId }}</template>
            </ElTableColumn>
            <ElTableColumn label="重发交易单" width="100">
              <template #default="{ row }">#{{ row.newOrderId }}</template>
            </ElTableColumn>
            <ElTableColumn prop="advisor" label="处理人" width="100"/>
            <ElTableColumn label="重发时间" width="160">
              <template #default="{ row }">{{ time(row.retryCreatedAt) }}</template>
            </ElTableColumn>
            <ElTableColumn label="状态" width="90">
              <template #default="{ row }">
                <ElTag :type="row.status === 'SUCCESS' ? 'success' : row.status === 'PENDING' ? 'warning' : 'danger'">
                  {{ label[row.status] || row.status }}
                </ElTag>
              </template>
            </ElTableColumn>
            <ElTableColumn fixed="right" label="操作" width="80">
              <template #default="{ row }">
                <ElButton link type="primary" @click="showDetail(row)">详情</ElButton>
              </template>
            </ElTableColumn>
          </ElTable>

          <div class="pager">
            <ElPagination :current-page="hPage" :page-size="hSize" :page-sizes="[10, 20, 50, 100]"
                          :total="hTotal" :pager-count="mobile ? 3 : 7" layout="total, sizes, prev, pager, next"
                          @current-change="changeHistoryPage" @size-change="changeHistorySize"/>
          </div>
        </ElTabPane>
      </ElTabs>

      <ElDialog v-model="planVisible" title="差错处理方案" width="720px"
        :close-on-click-modal="!pending" :close-on-press-escape="!pending" :show-close="!pending">
        <template v-if="selected">
          <ElDescriptions :column="mobile ? 1 : 2" border>
            <ElDescriptionsItem label="失败交割单">#{{ selected.settlementId }}</ElDescriptionsItem>
            <ElDescriptionsItem label="原交易单">#{{ selected.orderId }}</ElDescriptionsItem>
            <ElDescriptionsItem label="财富账户">{{ selected.accountId }} · {{ selected.accountName }}</ElDescriptionsItem>
            <ElDescriptionsItem label="失败原因">{{ selected.reason || '—' }}</ElDescriptionsItem>
            <ElDescriptionsItem label="原来源">{{ fundName(selected.sourceName, selected.sourceCode) }}</ElDescriptionsItem>
            <ElDescriptionsItem label="原目标">{{ fundName(selected.targetName, selected.targetCode) }}（{{ selected.category }}）</ElDescriptionsItem>
            <ElDescriptionsItem label="指令金额">{{ money(selected.amount) }} 元</ElDescriptionsItem>
            <ElDescriptionsItem label="成交金额">{{ money(selected.executed) }} 元</ElDescriptionsItem>
          </ElDescriptions>
          <div class="tools">
            <label>替代基金
              <ElSelect v-model="target" placeholder="选择同类基金" style="width: 300px" :disabled="!alternatives.length">
                <ElOption v-for="f in alternatives" :key="f.code"
                          :label="f.name + ' · ' + f.code + ' · ' + f.category" :value="f.code"/>
              </ElSelect>
            </label>
          </div>
          <p v-if="!alternatives.length">当前没有合格的同类替代基金。</p>
          <p v-else>确认后将生成 CORRECTION 待处理交易单，由交易员复核处理；原始失败记录保留。新单若再次失败，可在“待处理失败交割”继续处理。</p>
        </template>
        <template #footer>
          <ElButton :disabled="pending" @click="planVisible=false">取消</ElButton>
          <ElButton type="primary" :loading="pending" :disabled="!target" @click="submitPlan">确认并生成重发交易单</ElButton>
        </template>
      </ElDialog>

      <ElDialog v-model="detailVisible" title="重发记录详情" width="720px">
        <ElDescriptions v-if="detail" :column="mobile ? 1 : 2" border>
          <ElDescriptionsItem label="原交割单">#{{ detail.settlementId }}</ElDescriptionsItem>
          <ElDescriptionsItem label="原交易单">#{{ detail.originalOrderId }}</ElDescriptionsItem>
          <ElDescriptionsItem label="财富账户">{{ detail.accountId }} · {{ detail.accountName }}</ElDescriptionsItem>
          <ElDescriptionsItem label="处理人">{{ detail.advisor }}</ElDescriptionsItem>
          <ElDescriptionsItem label="原来源">{{ fundName(detail.sourceName, detail.sourceCode) }}</ElDescriptionsItem>
          <ElDescriptionsItem label="原目标">{{ fundName(detail.originalTargetName, detail.originalTargetCode) }}</ElDescriptionsItem>
          <ElDescriptionsItem label="替代基金">{{ fundName(detail.targetName, detail.targetCode) }}</ElDescriptionsItem>
          <ElDescriptionsItem label="类别">{{ detail.category }}</ElDescriptionsItem>
          <ElDescriptionsItem label="指令金额">{{ money(detail.amount) }} 元</ElDescriptionsItem>
          <ElDescriptionsItem label="原成交金额">{{ money(detail.executed) }} 元</ElDescriptionsItem>
          <ElDescriptionsItem label="失败原因">{{ detail.reason || '—' }}</ElDescriptionsItem>
          <ElDescriptionsItem label="原交割时间">{{ time(detail.settledAt) }}</ElDescriptionsItem>
          <ElDescriptionsItem label="重发交易单">#{{ detail.newOrderId }}</ElDescriptionsItem>
          <ElDescriptionsItem label="重发单状态">{{ label[detail.status] || detail.status }}</ElDescriptionsItem>
          <ElDescriptionsItem label="重发时间" :span="mobile ? 1 : 2">{{ time(detail.retryCreatedAt) }}</ElDescriptionsItem>
        </ElDescriptions>
      </ElDialog>
    </template>
  </div>
</template>

<style scoped>
.pager { display: flex; justify-content: flex-end; margin-top: 16px; }
</style>
