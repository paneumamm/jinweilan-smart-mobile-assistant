<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElInput } from 'element-plus'
import { Search, Right, User, CircleCheck, Timer } from '@element-plus/icons-vue'
import AllocationChart from '../../components/AllocationChart.vue'
import type { Workspace } from '../../api/trade'

const props = defineProps<{ data: Workspace }>()
const query = ref('')
const category = ref('')
const categories = computed(() => [...new Set(props.data.funds.map(f => f.category))])
const funds = computed(() => {
  const term = query.value.trim().toLowerCase()
  return props.data.funds.filter(f =>
    (!category.value || f.category === category.value) &&
    (f.code.toLowerCase().includes(term) || f.name.toLowerCase().includes(term)))
})
const portfolios = computed(() => props.data.portfolios.map(portfolio => {
  const accounts = props.data.accounts.filter(a => a.portfolio_id === portfolio.id)
  const weights = accounts[0]?.snapshot.weights
  return {
    ...portfolio,
    weights,
    total: accounts.length,
    matched: accounts.filter(a => a.matches).length,
    adjust: accounts.filter(a => a.matches && a.preview.length).length,
  }
}))
const statusLabels: Record<string, string> = {
  OPEN: '开放', SUSPENDED: '暂停', CLOSED: '关闭', ACTIVE: '有效', INACTIVE: '停用',
}
function riskLevel(risk?: string) {
  return risk && /^R[1-5]$/.test(risk) ? Number(risk.slice(1)) : 0
}
</script>

<template>
  <section class="catalog">
    <section v-for="p in portfolios" :key="p.id" class="portfolio panel" :aria-label="p.name">
      <div class="portfolio-head">
        <h2><RouterLink class="name" :to="{ query: { portfolio: p.id } }">{{ p.name }}</RouterLink></h2>
        <span class="muted">目标配置</span>
        <RouterLink class="open" :to="{ query: { portfolio: p.id } }">查看组合 <Right/></RouterLink>
      </div>
      <div class="summary">
        <AllocationChart :weights="p.weights" :funds="data.funds"/>
        <dl>
          <div><dt><User/>关联账户</dt><dd>{{ p.total }} <small>户</small></dd></div>
          <div><dt><CircleCheck/>匹配账户</dt><dd>{{ p.matched }} <small>户</small></dd></div>
          <div><dt><Timer/>待调整</dt><dd :class="{ pending: p.adjust }">{{ p.adjust }} <small>户</small></dd></div>
        </dl>
      </div>
    </section>
    <p v-if="!portfolios.length" class="panel empty">暂无已有组合</p>
    <section class="panel pool">
      <div class="pool-tools">
        <h2>基金池 <small>{{ funds.length === data.funds.length ? '' : funds.length + ' / ' }}{{ data.funds.length }} 只</small></h2>
        <select v-model="category" aria-label="基金类型">
          <option value="">全部类型</option>
          <option v-for="type in categories" :key="type">{{ type }}</option>
        </select>
        <ElInput v-model="query" clearable :prefix-icon="Search" placeholder="搜索基金代码或名称" aria-label="搜索基金代码或名称"/>
      </div>
      <div class="scroll">
        <table class="record-table" aria-label="基金池">
          <thead><tr><th>基金代码</th><th>基金名称</th><th>基金类型</th><th>风险等级</th><th>申购 / 赎回</th><th>状态</th><th>所属组合 <small>（按可用快照）</small></th></tr></thead>
          <tbody :key="category + ':' + query">
            <tr v-for="f in funds" :key="f.code">
              <td data-label="基金代码">{{ f.code }}</td><td data-label="基金名称">{{ f.name }}</td><td data-label="基金类型">{{ f.category }}</td>
              <td data-label="风险等级">
                <span class="risk" :class="f.risk_level">{{ f.risk_level || '—' }}
                  <span v-if="riskLevel(f.risk_level)" class="meter" aria-hidden="true">
                    <i v-for="i in 5" :key="i" :class="{ filled: i <= riskLevel(f.risk_level) }"></i>
                  </span>
                </span>
              </td>
              <td data-label="申购 / 赎回"><span :class="{'restricted': f.subscription_status !== 'OPEN'}">{{ statusLabels[f.subscription_status || ''] || '—' }}</span>
                / <span :class="{'restricted': f.redemption_status !== 'OPEN'}">{{ statusLabels[f.redemption_status || ''] || '—' }}</span></td>
              <td data-label="状态"><span class="state" :class="f.status === 'ACTIVE' ? 'status-success' : 'status-fail'">{{ statusLabels[f.status || ''] || '未知' }}</span></td>
              <td data-label="所属组合（按可用快照）">
                <span v-for="p in portfolios.filter(p => p.weights && Object.hasOwn(p.weights, f.code))"
                  :key="p.id" class="membership">{{ p.name }}</span>
                <span class="unassigned muted">—</span>
              </td>
            </tr>
            <tr v-if="!funds.length"><td colspan="7" class="empty">
              暂无符合条件的基金
              <button v-if="query || category" @click="query = ''; category = ''">清空筛选</button>
            </td></tr>
          </tbody>
        </table>
      </div>
    </section>
  </section>
</template>

<style scoped>
.catalog { display:grid; grid-template-columns:minmax(0,1fr); gap:18px }
.panel { background:white; border-radius:var(--radius); box-shadow:var(--shadow); padding:20px 26px }
.portfolio-head, .open, .pool-tools, dt, .risk, .meter { display:flex; align-items:center; gap:10px }
.catalog h2 { margin:0; font-size:18px }
.name { color:var(--ink) }
.name:hover { color:var(--blue) }
.portfolio-head .muted { border-left:1px solid var(--line); padding-left:12px }
.open { margin-left:auto; padding:7px 16px; color:white; background:var(--blue); font-size:14px; border-radius:7px }
.open:hover { background:#164dc9 }
.open svg, dt svg { width:17px }
.summary { display:grid; grid-template-columns:45% 1fr; align-items:center; gap:5%; margin:10px 0 3px }
dl { margin:0; display:grid; grid-template-columns:repeat(3,1fr); border-left:1px solid var(--line) }
dt { gap:7px; justify-content:center; color:var(--muted) }
dt svg { color:var(--blue) }
dl div:nth-child(2) svg { color:#029684 }
dl div:last-child svg, .pending { color:#bd6604 }
dd { text-align:center; margin:8px 0 0; font:600 30px/1.2 Arial,sans-serif; color:var(--ink) }
dd small { font-weight:400 }
.pool { padding:0; overflow:hidden }
.pool-tools { padding:17px 24px; flex-wrap:wrap }
.pool-tools h2 { margin-right:auto }
h2 small { font-weight:400 }
.pool-tools .el-input { width:235px; max-width:100%; --el-input-height:36px }
.scroll { margin:0 }
td:first-child { font-weight:600; color:#36506d }
.meter { gap:3px; color:#0da08a }
.meter i { width:5px; height:12px; border-radius:1px; background:#e7ecf2 }
.R3 .meter { color:#e9a02b }
.R4 .meter { color:#ee8440 }
.R5 .meter { color:#e45457 }
.meter .filled { background:currentColor }
.state { color:#42615b; font-size:13px }
.membership { display:inline-block; color:#265ac3; font-size:13px; margin-right:5px; padding:1px 8px; background:#edf3ff; border-radius:5px }
.membership + .unassigned { display:none }
.status-fail, .restricted { color:#be3741 }
@media(min-width:781px) {
  .record-table tr > :first-child { padding-left:26px }
  .record-table tr:last-child td { border:none }
  tbody { animation:fade-in 150ms ease-out }
}
@media(min-width:781px) and (max-width:1000px) {
  .record-table tr > :is(td,th) { padding-inline:7px; font-size:13px }
  .record-table tr > :first-child { padding-left:14px }
  .record-table th small { display:block; font-size:12px }
  .risk { gap:5px }
  .meter { gap:2px }
  .meter i { width:4px }
}
@media(max-width:1080px) {
  .summary { grid-template-columns:1fr 1fr; gap:18px }
  dt { gap:4px; font-size:13px }
}
@media(max-width:940px) {
  .summary { grid-template-columns:1fr; margin-top:16px }
  dl { border:none; border-top:1px solid var(--line); padding-top:15px }
  dd { margin-top:4px; font-size:23px }
}
@media(max-width:780px) {
  .catalog { gap:12px }
  .portfolio, .pool-tools { padding:14px }
  .open { padding:10px 12px; gap:6px }
  .catalog h2 { font-size:16px }
  .pool-tools h2 { width:100% }
  .pool-tools .el-input { flex:1; min-width:156px }
  .pool-tools .el-input :deep(input::placeholder) { font-size:14px }
  .pool .record-table tr { grid-template-columns:auto 1fr auto; align-items:center; gap:7px; margin:0; border:0; border-radius:0; border-top:1px solid var(--line); padding:13px 14px }
  .record-table td::before { display:none }
  .record-table td:nth-child(2) { grid-area:1/1/2/3; font-size:16px; font-weight:600 }
  .record-table td:first-child { grid-area:2/1; font-size:13px; font-weight:400; color:var(--muted) }
  .record-table td:nth-child(3) { grid-area:2/2; font-size:13px; color:var(--muted) }
  .record-table td:nth-child(4) { grid-area:2/3; justify-self:end }
  .record-table td:nth-child(5) { grid-area:3/1/4/3; font-size:13px }
  .record-table td:nth-child(5)::before { display:inline; margin-right:6px }
  .record-table td:nth-child(6) { grid-area:1/3; justify-self:end }
  .record-table td:nth-child(7) { grid-area:3/3; justify-self:end }
  .unassigned { display:none }
  .record-table td[colspan] { grid-area:1/1/2/4 }
}
@media(max-width:360px) {
  dt svg { display:none }
  .pool-tools .el-input { flex-basis:100% }
  .record-table td:nth-child(5) { grid-column:1/-1 }
  .record-table td:nth-child(7) { grid-area:4/1/5/4; justify-self:start }
  .record-table td:nth-child(7):has(.unassigned:only-child) { display:none }
}
</style>
