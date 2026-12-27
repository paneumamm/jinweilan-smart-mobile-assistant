<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { session } from '../api/trade'
import { fetchRebalanceResult, statusLabels, type RebalanceResult, type OrderStatus } from '../api/tradeOrder'

const props = defineProps<{ orderId: number; status: OrderStatus }>()
const route = useRoute()
const result = ref<RebalanceResult>()
const error = ref('')
const loading = ref(false)
const byCategory = ref(false)
const panel = ref<HTMLElement>()
const rows = computed(() => byCategory.value ? result.value?.categories : result.value?.rows)
const money = (value: number) => value.toLocaleString('zh-CN', {
  minimumFractionDigits: 2, maximumFractionDigits: 2,
})
const percent = (value: number) => value.toLocaleString('zh-CN', {
  style: 'percent', maximumFractionDigits: 4,
})
let request = 0

async function refresh() {
  const current = ++request
  loading.value = true
  error.value = ''
  try {
    const data = await fetchRebalanceResult(props.orderId)
    if (current === request) result.value = data
  } catch (e) {
    if (current === request) error.value = (e as Error).message
  } finally {
    if (current === request) loading.value = false
  }
}

watch(() => [props.orderId, props.status], async () => {
  result.value = undefined
  byCategory.value = false
  await refresh()
  await nextTick()
  if (route.hash === '#rebalance-result') panel.value?.scrollIntoView({ block: 'start' })
}, { immediate: true })
</script>

<template>
  <section id="rebalance-result" ref="panel" :aria-busy="loading">
    <header>
      <h3>调仓结果</h3>
      <button type="button" :disabled="loading" @click="refresh">{{ loading ? '加载中…' : '刷新结果' }}</button>
    </header>
    <p v-if="error" role="alert" class="negative">{{ error }}</p>
    <template v-if="result">
      <div class="summary">
        <span>账户 {{ result.accountId }}</span>
        <RouterLink v-if="result.rootOrderId !== orderId" :to="'/trade-order/' + result.rootOrderId + '#rebalance-result'">
          返回原单 #{{ result.rootOrderId }}
        </RouterLink>
        <span>原单{{ statusLabels[result.status] }}</span>
        <span v-if="result.attempts.some(item => item.parentSettlementId)">
          重发成功 {{ result.attempts.filter(item => item.parentSettlementId && item.status === 'SUCCESS').length }}
          / {{ result.attempts.filter(item => item.parentSettlementId).length }} 笔
        </span>
        <strong>已执行 {{ money(result.executed) }} / {{ money(result.planned) }} 元</strong>
        <strong v-if="result.remaining !== null" :class="result.remaining ? 'negative' : 'balanced'">
          {{ result.remaining ? '距原目标还需调配 ' + money(result.remaining) + ' 元' : '已达到原目标' }}
        </strong>
      </div>
      <template v-if="result.hasSnapshot">
        <div class="controls">
          <span>仅计入本次调仓及关联重发的成功交割</span>
          <button type="button" :aria-pressed="byCategory" @click="byCategory = !byCategory">
            {{ byCategory ? '按基金查看' : '按类别汇总' }}
          </button>
        </div>
        <div class="scroll">
          <table class="record-table" aria-label="调仓结果对比">
            <thead><tr>
              <th>{{ byCategory ? '类别' : '基金' }}</th><th>调仓前（元）</th><th>本次目标</th>
              <th>交割后</th><th>与目标差额（元）</th>
            </tr></thead>
            <tbody>
              <tr v-for="row in rows" :key="byCategory ? row.category : row.code">
                <td :data-label="byCategory ? '类别' : '基金'">{{ byCategory ? '' : row.code }} {{ row.name }}</td>
                <td data-label="调仓前（元）">{{ money(row.before) }}</td>
                <td data-label="本次目标">{{ money(row.target) }} · {{ percent(row.targetWeight) }}</td>
                <td data-label="交割后">{{ money(row.actual) }} · {{ percent(row.actualWeight) }}</td>
                <td data-label="与目标差额（元）" :class="row.difference < 0 ? 'negative' : row.difference > 0 ? 'positive' : 'balanced'">
                  {{ row.difference > 0 ? '+' : '' }}{{ money(row.difference) }}
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>
      <p v-else>缺少调仓前快照，无法还原完整对比。</p>
      <details :open="result.status === 'PARTIAL' || result.status === 'FAIL'">
        <summary>执行与重发记录（{{ result.attempts.length }} 笔）</summary>
        <div class="scroll">
          <table class="record-table" aria-label="执行与重发记录">
            <thead><tr>
              <th>交易单</th><th>交割单</th><th>资金方向</th><th>申请 / 执行（元）</th>
              <th>状态与原因</th><th>后续处理</th>
            </tr></thead>
            <tbody>
              <tr v-for="item in result.attempts" :key="item.itemId">
                <td data-label="交易单">
                  <RouterLink :to="'/trade-order/' + item.orderId">#{{ item.orderId }}</RouterLink>
                  <span v-if="item.parentSettlementId"> · 重发自交割 #{{ item.parentSettlementId }}</span>
                </td>
                <td data-label="交割单">{{ item.settlementId ? '#' + item.settlementId : '—' }}</td>
                <td data-label="资金方向">{{ item.source || '现金' }} → {{ item.target }}</td>
                <td data-label="申请 / 执行（元）">{{ money(item.requested) }} / {{ money(item.executed) }}</td>
                <td data-label="状态与原因">{{ statusLabels[item.status] }} {{ item.reason }}</td>
                <td data-label="后续处理">
                  <RouterLink v-if="item.nextOrderId" :to="'/trade-order/' + item.nextOrderId">重发单 #{{ item.nextOrderId }}</RouterLink>
                  <RouterLink v-else-if="item.status === 'FAIL' && session?.role === 'advisor'"
                    :to="{ path: '/correction', query: { account: result.accountId, settlement: item.settlementId, order: result.rootOrderId } }">
                    查看差错处理
                  </RouterLink>
                  <span v-else>—</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </details>
    </template>
  </section>
</template>

<style scoped>
section { margin: 20px 0; scroll-margin-top: 16px; font-size: 13px; }
header, .controls, .summary { display: flex; align-items: center; flex-wrap: wrap; gap: 10px 20px; }
header, .controls { justify-content: space-between; margin: 10px 0; }
h3 { margin: 0; font-size: 15px; color: #243b55; }
.summary { padding: 14px; background: #f6f8fa; border: 1px solid var(--line); }
.controls { color: #556d83; }
button { color: #08765f; border: 1px solid var(--line); background: white; padding: 6px 12px; cursor: pointer; }
button:disabled { cursor: wait; }
.scroll { overflow-x: auto; }
table { min-width: 690px; font-variant-numeric: tabular-nums; }
th, td { text-align: right; }
th:first-child, td:first-child, details th, details td { text-align: left; }
details table { min-width: 850px; }
summary { cursor: pointer; padding: 14px 0; font-weight: 600; }
.negative { color: #b4392b; }
.positive { color: #205a9b; }
.balanced { color: #08765f; }
@media (max-width: 780px) {
  table, details table { min-width: 0; }
  td { text-align: left; }
  button, summary { min-height: 44px; }
}
</style>
