<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElDialog } from 'element-plus'
import { api, type FundQuote } from '../../api/trade'

const props = defineProps<{ fund: FundQuote }>()
defineEmits<{ closed: [] }>()
const open = ref(true)
const bars = ref(false)
const focus = ref<number>()
type Quote = { date:string; value:number; daily:number | null; total:number }
const quotes = ref<Quote[]>([])
const periods = ['近7天', '近一个月', '自定义'] as const
const period = ref<typeof periods[number]>('近7天')
const anchor = props.fund.net_value_date ?? new Date().toISOString().slice(0,10)
function presetStart(month: boolean) {
  const date = new Date(anchor)
  if (month) {
    const day = date.getUTCDate()
    date.setUTCDate(0)
    date.setUTCDate(Math.min(day, date.getUTCDate()))
  } else {
    date.setUTCDate(date.getUTCDate() - 6)
  }
  return date.toISOString().slice(0,10)
}
const customStart = ref(presetStart(false))
const customEnd = ref(anchor)
const start = computed(() => period.value === '自定义' ? customStart.value : presetStart(period.value === '近一个月'))
const end = computed(() => period.value === '自定义' ? customEnd.value : anchor)
const loading = ref(false)
const error = ref('')
const retry = ref(0)
watch([start, end, retry], async ([from, to], _, onCleanup) => {
  let current = true
  onCleanup(() => { current = false })
  focus.value = undefined
  quotes.value = []
  loading.value = false
  error.value = ''
  if (!from || !to || from < '1000-01-01' || to.length !== 10 || from.length !== 10) {
    error.value = '请选择完整的起止日期'
    return
  }
  if (from > to) {
    error.value = '开始日期不能晚于结束日期'
    return
  }
  loading.value = true
  try {
    const params = new URLSearchParams({ code:props.fund.code, start:from, end:to })
    const data = await api<Quote[]>('fund-nav/history?' + params)
    if (current) quotes.value = data
  } catch {
    if (current) error.value = '净值查询失败'
  } finally {
    if (current) loading.value = false
  }
}, { immediate:true })
function pct(n?: number | null) {
  return n == null ? '—' : (n > 0 ? '+' : '') + n.toFixed(2) + '%'
}
function tone(n?: number | null) {
  return !n ? 'unchanged' : n > 0 ? 'rise' : 'fall'
}
const days = computed(() => quotes.value.map((p, i, all) => ({
  ...p, i, x: 100 * i / Math.max(1, all.length - 1),
})))
const latest = computed(() => days.value.at(-1))
const ticks = computed(() => {
  const last = days.value.length - 1
  const steps = Math.min(6, last)
  return Array.from({ length: steps + 1 }, (_, i) => Math.round(i * last / steps))
})
const active = computed(() => days.value[focus.value ?? -1] ?? days.value.at(-1))
const scale = computed(() => {
  const values = days.value.map(d => d.value)
  const high = Math.max(...values)
  const low = Math.min(...values)
  const pad = Math.max(0.0002, (high - low) / 8)
  const limit = Math.max(0.1, ...days.value.map(d => Math.abs(d.daily ?? 0)))
  return bars.value ? { top: limit, span: 2 * limit } : { top: high + pad, span: high - low + 2 * pad }
})
function y(value: number) {
  return 100 * (scale.value.top - value) / scale.value.span
}
const line = computed(() => days.value.map(d => d.x + ',' + y(d.value)).join(' '))
function selectPoint(e: PointerEvent) {
  const rect = (e.currentTarget as HTMLElement).getBoundingClientRect()
  focus.value = Math.round((e.clientX - rect.left) / rect.width * (days.value.length - 1))
}
</script>

<template>
  <ElDialog v-model="open" append-to-body width="720px" top="4vh" :title="fund.name + ' · ' + fund.code"
            class="fund-dialog" @closed="$emit('closed')">
    <div class="detail">
      <div class="meta">{{ fund.category }} · {{ fund.risk_level }}　教学模拟净值</div>
      <div class="periods">
        <button v-for="p in periods" :key="p" :aria-pressed="period === p" @click="period = p">{{ p }}</button>
        <span v-if="period !== '自定义'">{{ start }} 至 {{ end }}</span>
        <div v-else class="custom">
          <input type="date" aria-label="开始日期" v-model="customStart" min="1000-01-01" max="9999-12-31">
          至
          <input type="date" aria-label="结束日期" v-model="customEnd" min="1000-01-01" max="9999-12-31">
        </div>
      </div>
      <p v-if="loading" role="status">正在加载净值…</p>
      <p v-else-if="error" role="alert">{{ error }} <button v-if="error === '净值查询失败'" @click="retry++">重试</button></p>
      <p v-else-if="!latest || !active" role="status">该区间暂无净值，请调整日期范围。</p>
      <template v-else>
      <div class="stats">
        <div>单位净值（元）<b>{{ latest.value.toFixed(4) }}</b></div>
        <div>日涨跌幅<b :class="tone(latest.daily)">{{ pct(latest.daily) }}</b></div>
        <div>区间涨跌幅<b :class="tone(latest.total)">{{ days.length > 1 ? pct(latest.total) : '—' }}</b></div>
      </div>
      <template v-if="days.length > 1">
        <div class="tools-nav">
          <button :aria-pressed="!bars" @click="bars = false">净值走势</button>
          <button :aria-pressed="bars" @click="bars = true">日涨跌幅</button>
          <span>{{ days.length }} 个净值日</span>
        </div>
        <div class="readout">
          {{ active.date }}　净值 {{ active.value.toFixed(4) }}　
          <strong :class="tone(active.daily)">{{ pct(active.daily) }}</strong>
        </div>
        <div class="plot" :style="{'--count':days.length}" aria-hidden="true" @pointermove="selectPoint" @pointerdown="selectPoint">
          <div v-for="t in [0,25,50,75,100]" :key="t" class="gridline" :style="{top:t+'%'}">
            <span>{{ (scale.top - t * scale.span / 100).toFixed(bars ? 2 : 4) }}{{ bars ? '%' : '' }}</span>
          </div>
          <svg v-if="!bars" viewBox="0 0 100 100" preserveAspectRatio="none">
            <defs><linearGradient id="navShade" x2="0" y2="1">
              <stop stop-color="#2563eb" stop-opacity=".22"/><stop offset="1" stop-color="#2563eb" stop-opacity=".01"/>
            </linearGradient></defs>
            <polygon :points="'0,100 '+line+' 100,100'" fill="url(#navShade)"/>
            <polyline :points="line" stroke="var(--blue)" stroke-width="2.5" fill="none" vector-effect="non-scaling-stroke"/>
          </svg>
          <div v-for="d in days" :key="d.date" class="nav-point" :class="{current:d.i === active.i}" :style="{left:d.x+'%'}">
            <i v-if="!bars && (days.length <= 31 || d.i === active.i)" class="dot" :style="{top:y(d.value)+'%'}"/>
            <i v-else-if="bars && d.daily != null" class="column" :class="tone(d.daily)"
               :style="{top:Math.min(50,y(d.daily))+'%',height:Math.abs(y(d.daily)-50)+'%'}"/>
            <span v-if="ticks.includes(d.i)" :class="{minor:ticks.indexOf(d.i) % 2 && d.i !== days.length - 1}">{{ d.date.slice(5) }}</span>
          </div>
        </div>
      </template>
      <p v-else>区间内仅有一个净值日，无法绘制走势。</p>
      <small>区间涨跌幅以 {{ days[0].date }} 的净值为基准。日涨跌幅与前一净值日比较。</small>
      <div class="records">
        <table aria-label="基金净值明细">
          <thead><tr><th>净值日期</th><th>单位净值</th><th>日涨跌幅</th><th>区间涨跌幅</th></tr></thead>
          <tbody>
            <tr v-for="d in [...days].reverse()" :key="d.date" :class="{highlight:d.i === active.i}" @click="focus = d.i">
              <td><button @focus="focus = d.i">{{ d.date }}</button></td>
              <td>{{ d.value.toFixed(4) }}</td>
              <td :class="tone(d.daily)">{{ pct(d.daily) }}</td>
              <td :class="tone(d.total)">{{ pct(d.total) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      </template>
    </div>
  </ElDialog>
</template>

<style scoped>
.periods, .custom { display:flex; align-items:center; gap:6px; color:var(--muted); font-size:13px }
.periods { margin-top:14px; flex-wrap:wrap }
.periods span, .custom { margin-left:auto }
.periods button { color:var(--muted); padding:7px 12px; border-radius:6px; background:#f3f6fa }
.periods button[aria-pressed=true] { background:var(--blue); color:white }
.custom input { padding:5px; font:inherit; border:1px solid #d5e0ed; color:var(--ink); border-radius:6px; min-width:0 }
.records { max-height:clamp(145px,26vh,310px); overflow:auto; margin-top:10px }
.records th { position:sticky; top:0 }
p { padding:18px 0; color:var(--muted); text-align:center }
p button { color:var(--blue) }
.detail { color:var(--ink); font-variant-numeric:tabular-nums }
.meta, .stats, .tools-nav span, small, .plot { color:var(--muted); font-size:13px }
.stats { display:grid; grid-template-columns:repeat(3,1fr); background:#f3f7ff; border-radius:10px; padding:14px 0; margin:14px 0; text-align:center }
.stats div + div { border-left:1px solid var(--line) }
b { display:block; margin-top:5px; font-size:23px; color:var(--ink) }
.rise { color:#c82e3f }
.fall { color:#08795e }
.unchanged { color:var(--muted) }
.tools-nav { display:flex; align-items:center }
.tools-nav span { margin-left:auto }
.tools-nav button { padding:8px 13px; border-radius:6px; color:var(--muted) }
.tools-nav [aria-pressed=true] { background:#ebf2ff; color:var(--blue); font-weight:600 }
.readout { margin:14px 0 22px }
.plot { position:relative; height:clamp(120px,17vh,180px); margin:0 22px 40px 66px; container-type:inline-size; cursor:crosshair; font-size:12px; touch-action:pan-y }
.gridline, svg { position:absolute; width:100%; left:0 }
.gridline { border-top:1px dashed #dae3ef }
.gridline span { position:absolute; right:calc(100% + 12px); transform:translateY(-55%) }
svg { height:100%; overflow:visible }
.nav-point { position:absolute; height:100% }
.current { border-left:1px dashed #759deb; color:var(--blue) }
.nav-point span, i { position:absolute; white-space:nowrap; transform:translateX(-50%) }
.nav-point span { top:calc(100% + 8px) }
.dot { width:clamp(5px, 50cqw / var(--count), 9px); aspect-ratio:1; border-radius:50%; background:white; border:2px solid var(--blue); transform:translate(-50%,-50%) }
.current .dot { background:var(--blue); box-shadow:0 0 0 5px #2563eb22 }
.column { background:currentColor; width:clamp(1px, 60cqw / var(--count), 32px); min-height:2px; border-radius:3px }
th, td { padding:6px 12px; text-align:right }
th:first-child, td:first-child { text-align:left }
td button { padding:0; font:inherit; color:inherit }
tbody tr { cursor:pointer }
.highlight, tbody tr:hover { background:#eff5ff }
small { display:block; margin-top:12px }
@media(max-width:560px) {
  :global(.el-dialog.fund-dialog) { padding:14px 10px }
  b { font-size:17px }
  .stats, .meta, .tools-nav span, .readout, small, table, th { font-size:12px }
  .tools-nav button { padding:9px 7px }
  .plot { margin-left:53px; margin-right:17px; font-size:10px }
  .nav-point .minor { display:none }
  .periods span, .custom { width:100%; margin-top:4px }
  .custom input { flex:1; width:0; padding:5px 1px; min-height:36px; font-size:12px }
  .periods button { flex:1; padding:10px 3px }
  td, th { padding:10px 2px }
}
</style>
