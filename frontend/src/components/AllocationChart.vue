<script setup lang="ts">
import { computed } from 'vue'
import type { Workspace } from '../api/trade'

const props = defineProps<{ weights?: Record<string, number>; funds: Workspace['funds'] }>()
const colors = ['#3069ee', '#10b5ab', '#ffaf43', '#9274e9', '#579ccc', '#d96e91']
const percent = new Intl.NumberFormat('zh-CN', { style: 'percent', maximumFractionDigits: 8 })
const targets = computed(() => Object.entries(props.weights ?? {}).map(([code, weight], i) => ({
  code, weight, name: props.funds.find(f => f.code === code)?.name,
  color: colors[i % colors.length],
})))
const segments = computed(() => {
  let end = 0
  return targets.value.map(({ weight, color }) => {
    const start = end
    end += weight * 100
    return { color, start, length: Math.max(0, weight * 100 - (weight < 1 ? Math.min(.65, weight * 10) : 0)) }
  })
})
</script>

<template>
  <div v-if="targets.length" class="allocation-chart">
    <div class="donut" aria-hidden="true">
      <svg viewBox="0 0 100 100" fill="none">
        <circle v-for="(s,index) in segments" :key="index" cx="50" cy="50" r="43" pathLength="100"
                :stroke="s.color" stroke-width="13" :stroke-dasharray="s.length + ' 100'"
                :stroke-dashoffset="-s.start" transform="rotate(-90 50 50)"/>
      </svg>
      <strong>{{ targets.length }}</strong>只基金
    </div>
    <ul aria-label="成份基金及目标权重">
      <li v-for="t in targets" :key="t.code">
        <i :style="{ background: t.color }"></i>{{ t.name }} <small>{{ t.code }}</small>
        <b>{{ percent.format(t.weight) }}</b>
      </li>
    </ul>
  </div>
  <p v-else class="muted">暂无可用的目标配置快照</p>
</template>

<style scoped>
.allocation-chart { display:flex; align-items:center; gap:clamp(22px,3vw,52px); flex-wrap:wrap }
.donut { width:126px; aspect-ratio:1; position:relative; display:grid; justify-items:center; align-content:center; color:var(--muted); font-size:12px }
.donut svg { position:absolute; inset:0; width:100% }
.donut strong { font:600 26px/1.15 Arial,sans-serif; color:var(--ink) }
ul { list-style:none; padding:0; margin:0; flex:1; max-width:320px }
li { display:flex; align-items:center; gap:10px; padding:5px 0; white-space:nowrap }
li i { width:9px; height:9px; border-radius:3px }
li b { margin-left:auto; padding-left:12px; color:var(--ink); font-size:15px }
@media(max-width:1080px) {
  .donut { width:104px }
  .allocation-chart { gap:16px }
}
@media(max-width:480px) {
  .donut { width:88px }
  .donut strong { font-size:21px }
  li { gap:6px; font-size:13px; padding:3px 0 }
  li b { font-size:14px; padding-left:2px }
}
</style>
