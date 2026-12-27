<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ArrowRight, Refresh } from '@element-plus/icons-vue'
import DemoResetButton from '../../components/DemoResetButton.vue'
import { api, session, type Workspace } from '../../api/trade'
import { statusLabels } from '../../api/tradeOrder'
import { entries } from '../../router'
import { useHealth } from '../../stores/health'

const health = useHealth()
const data = ref<Workspace>()
const error = ref('')
const loading = ref(false)
const resetting = ref(false)
const notice = ref('')
const colors: Record<string, string> = {
  PENDING: '#2879cb', SUCCESS: '#079379', PARTIAL: '#d58b18', FAIL: '#ce5146', REJECTED: '#78889e',
}
const counts = computed(() => {
  const totals = new Map(Object.keys(colors).map(key => [key, 0]))
  for (const order of data.value?.orders ?? []) {
    totals.set(order.status, (totals.get(order.status) ?? 0) + 1)
  }
  return totals
})
const distribution = computed(() => {
  let start = 0
  const total = data.value?.orders.length
  if (!total) return 'var(--line)'
  const stops: string[] = []
  for (const [key, count] of counts.value) {
    if (!count) continue
    const end = start + count / total * 100
    stops.push(`${colors[key] ?? '#8795a6'} ${start}% ${end}%`)
    start = end
  }
  return `conic-gradient(${stops.join(',')})`
})
const outstanding = computed(() => data.value?.items.filter(item => item.outcome === 'FAIL' && !item.new_order_id).length)

async function load() {
  if (loading.value) return
  loading.value = true
  void health.refresh()
  error.value = ''
  try { data.value = await api<Workspace>('workspace') }
  catch (e) { error.value = (e as Error).message }
  finally { loading.value = false }
}
function afterReset(message: string) {
  notice.value = message
  data.value = undefined
  void load()
}
onMounted(load)
</script>

<template>
  <div class="bar">
    <h2>{{ session?.role === 'advisor' ? '投顾' : '交易员' }}工作台</h2>
    <button :disabled="loading || resetting" @click="notice = ''; load()"><Refresh aria-hidden="true"/> {{ loading ? '刷新中' : '刷新数据' }}</button>
    <DemoResetButton v-model="resetting" :workspace="data" :disabled="loading"
                     @reset="afterReset" @error="error = $event; notice = ''"/>
  </div>
  <p v-if="notice" role="status">{{ notice }}</p>
  <p role="alert" v-if="error">{{ error }}</p>
  <div class="summary-grid" v-if="data">
    <RouterLink to="/trade-order?status=PENDING">
      待处理交易单 <ArrowRight/><strong>{{ counts.get('PENDING') }}</strong>
    </RouterLink>
    <RouterLink to="/correction" :class="{ attention: outstanding }">
      未重发失败交割 <ArrowRight/><strong>{{ outstanding }}</strong>
    </RouterLink>
    <RouterLink to="/account-rebalance">财富账户 <ArrowRight/><strong>{{ data.accounts.length }}</strong></RouterLink>
    <RouterLink to="/portfolio-rebalance">标准组合 <ArrowRight/><strong>{{ data.portfolios.length }}</strong></RouterLink>
  </div>
  <div class="workspace">
    <section>
      <h2>业务导航</h2>
      <RouterLink class="entry" v-for="e in entries" :key="e.path" :to="e.path">
        <component :is="e.icon"/><b>{{ e.title }}</b><span>{{ e.desc }}</span><ArrowRight/>
      </RouterLink>
    </section>
    <section v-if="data" class="breakdown">
      <h2>交易单状态</h2>
      <div class="ring" :style="{ background: distribution }">
        <b>{{ data.orders.length }} 笔</b>
      </div>
      <div>
        <div class="legend" v-for="[key, count] in counts" :key="key">
          <i :style="{ background: colors[key] ?? '#8795a6' }"></i>{{ statusLabels[key] || key }}<b>{{ count }}</b>
        </div>
      </div>
    </section>
  </div>
  <p class="health">API {{ health.api }}　数据库 {{ health.database }}　最近检测 {{ health.time }}</p>
</template>

<style scoped>
[role="status"] { color:var(--green) }
.bar { gap:8px 12px }
.summary-grid { display:grid; grid-template-columns:repeat(4,minmax(0,1fr)); border:1px solid var(--line); border-radius:10px; overflow:hidden }
.summary-grid a { padding:18px 22px; background:#f7f9fc; color:#465c74 }
.summary-grid a + a { border-left:1px solid var(--line) }
.summary-grid a:first-child { color:#07634f; background:#e7f7f2 }
.summary-grid a.attention { color:#915112; background:#fff7e9 }
.summary-grid strong { display:block; font-size:32px; line-height:1.25; margin-top:6px; font-variant-numeric:tabular-nums }
.summary-grid svg { float:right; margin-top:4px; width:14px }
.summary-grid a:hover { box-shadow:inset 0 -3px currentColor }
.summary-grid a:focus-visible { outline-offset:-3px }
.workspace { display:grid; grid-template-columns:minmax(0, 2fr) minmax(265px, 1fr); gap:32px; margin-top:12px }
.entry { gap:14px; padding:18px 8px; min-height:72px }
.entry b { flex:none; width:80px; font-size:15px }
.entry svg { flex:none; width:22px; color:#087f70 }
.entry svg:last-child { margin-left:auto; background:none; padding:0; color:#607690; width:15px }
.breakdown { border-left:1px solid var(--line); padding-left:32px }
.ring { margin:20px auto; width:134px; color:#193854; font-size:19px }
.ring { aspect-ratio:1; border-radius:50%; display:grid; place-items:center }
.ring b { display:grid; place-items:center; background:white; border-radius:50%; width:70%; aspect-ratio:1 }
.legend { display:flex; align-items:center; gap:9px; line-height:2.25 }
.legend i { width:9px; height:9px; border-radius:2px }
.legend b { margin-left:auto }
.health { margin-top:24px; font-size:13px; color:#5e7188 }
@media(max-width:1100px) {
  .workspace { grid-template-columns:1fr; gap:0 }
  .breakdown { border:0; padding:0; display:grid; grid-template-columns:42% 1fr; column-gap:14px }
  .breakdown h2 { grid-column:1/-1 }
  .ring { width:min(120px,100%); align-self:center; margin:0 auto }
  .summary-grid a { padding:14px 10px }
}
@media(max-width:780px) {
  .summary-grid { grid-template-columns:repeat(2,minmax(0,1fr)) }
  .summary-grid a { font-size:13px; padding:10px 12px }
  .summary-grid a:nth-child(3) { border-left:0 }
  .summary-grid a:nth-child(n+3) { border-top:1px solid var(--line) }
  .summary-grid strong { font-size:24px; margin-top:1px }
  .workspace { margin-top:0 }
  .entry { min-height:54px; padding:10px 6px }
  .entry b { width:auto }
  .health { font-size:12px }
  .summary-grid a { overflow-wrap:anywhere }
}
</style>
