<script setup lang="ts">
import { windowMinutes, type Duplicate } from '../views/trade-order/orderInsights'
defineProps<{ matches:Duplicate[] }>()
</script>

<template>
  <div class="duplicate-warning" role="alert">
    <strong>疑似重复交易 · {{ matches.length }} 笔明细</strong>
    <div>同一账户在 {{ windowMinutes }} 分钟内出现相同的转出、转入和金额，请核对前单。</div>
    <div v-for="m in matches" :key="m.item.id">
      <RouterLink :to="'/trade-order/' + m.priorId">前单 #{{ m.priorId }}</RouterLink>
      （{{ m.settled ? '该笔已成交' : '待处理' }}）· 相隔{{ m.seconds ? m.seconds + ' 秒' : '不足 1 秒' }} ·
      {{ m.item.source_code || '现金' }} → {{ m.item.target_code }} · {{ m.item.amount.toFixed(2) }} 元
    </div>
  </div>
</template>

<style scoped>
.duplicate-warning { margin:12px 0; background:#fff7e8; border:1px solid #ffdfa5; border-radius:9px; padding:12px 16px; color:#89430c; line-height:1.8; white-space:normal; overflow-wrap:anywhere }
.duplicate-warning a { color:var(--blue); text-decoration:underline }
</style>
