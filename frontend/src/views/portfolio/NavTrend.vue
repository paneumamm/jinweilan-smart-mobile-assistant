<script setup lang="ts">
import { computed } from 'vue'
import type { FundQuote } from '../../api/trade'

const props = defineProps<{ fund: FundQuote }>()
const history = computed(() => props.fund.navHistory ?? [])
const points = computed(() => {
  const values = history.value.map(point => point.value)
  const low = Math.min(...values)
  const range = Math.max(...values) - low
  return values.map((value, index) => ({
    x: 3 + index * 90 / (values.length - 1),
    y: range ? 25 - (value - low) * 21 / range : 14,
  }))
})
</script>

<template>
  <button v-if="history.length >= 2" type="button" class="trend" aria-haspopup="dialog"
          :aria-label="fund.name + '净值明细'" title="查看净值走势和涨跌幅">
        <svg viewBox="0 0 96 29" aria-hidden="true">
          <polyline :points="points.map(p => p.x + ',' + p.y).join(' ')" stroke="currentColor"
                    stroke-width="2" stroke-linejoin="round" fill="none"/>
          <circle :cx="points.at(-1)?.x" :cy="points.at(-1)?.y" r="2.8" fill="currentColor"/>
        </svg>
  </button>
  <small v-else>历史不足</small>
</template>

<style scoped>
.trend { display:block; color:inherit; padding:0; border-radius:5px; min-height:36px }
.trend:hover, .trend:focus-visible { background:var(--canvas) }
.trend svg { width:92px; display:block }
@media(max-width:1000px) and (min-width:781px) {
  .trend svg { width:68px }
}
@media(max-width:780px) {
  .trend { min-height:44px }
}
</style>
