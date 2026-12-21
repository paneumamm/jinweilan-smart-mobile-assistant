<script setup lang="ts">
import { computed } from 'vue'
import type { Account, Workspace } from '../../api/trade'

type AccountFilter = 'all' | 'adjust' | 'balanced' | 'excluded'

const props = defineProps<{
  accounts: Account[]
  funds: Workspace['funds']
  modelValue: AccountFilter
}>()

const emit = defineEmits<{
  'update:modelValue': [value: AccountFilter]
}>()

const counts = computed(() => {
  const matched = props.accounts.filter(account => account.matches)
  const adjust = matched.filter(account => account.preview.length > 0).length
  return [
    { key: 'all' as const, label: '全部账户', count: props.accounts.length },
    { key: 'adjust' as const, label: '待调整', count: adjust },
    { key: 'balanced' as const, label: '已达标', count: matched.length - adjust },
    { key: 'excluded' as const, label: '不匹配', count: props.accounts.length - matched.length },
  ]
})

const targets = computed(() => Object.entries(props.accounts[0]?.snapshot.weights ?? {})
  .map(([code, weight]) => ({
    code,
    name: props.funds.find(fund => fund.code === code)?.name ?? code,
    weight,
  })))

const percent = (value: number) => value.toLocaleString('zh-CN', {
  style: 'percent',
  maximumFractionDigits: 6,
})

const colors=['#ff932c','#ffda32','#b7dc42','#37c6b1','#5595ed','#ac8ce8']
const gradient=computed(()=>{
  let end=0
  const spans=targets.value.map((t,i)=>{
    const start=end
    end+=t.weight*100
    return colors[i%colors.length]+' '+start+'% '+end+'%'
  })
  return 'conic-gradient('+spans.join(',')+')'
})
</script>
<template>
  <div class="overview">
    <div class="allocation">
      <h2>标准组合配置</h2>
      <div v-if="targets.length" class="chart">
        <div class="ring" :style="{background:gradient}"><b>{{targets.length}} 只</b></div>
        <div>
          <div v-for="(t,i) of targets" :key="t.code" class="legend">
            <i :style="{background:colors[i%colors.length]}"></i>{{t.name}} <small>{{t.code}}</small><b>{{percent(t.weight)}}</b>
          </div>
        </div>
      </div>
      <p v-else>当前组合暂无账户快照，暂无法展示目标权重。</p>
    </div>
    <div class="distribution">
      <h2>财富账户分布</h2>
      <div class="metrics">
        <button v-for="m in counts" :key="m.key" :aria-pressed="modelValue===m.key"
          class="status-card" @click="emit('update:modelValue',m.key)">
          {{m.label}}<strong>{{m.count}} <small>户</small></strong>
        </button>
      </div>
      <small>点选状态筛选列表，制单范围仍为组合中全部符合条件的账户。</small>
    </div>
  </div>
</template>
