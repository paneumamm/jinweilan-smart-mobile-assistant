<script setup lang="ts">
import AllocationChart from '../../components/AllocationChart.vue'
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
</script>
<template>
  <div class="overview">
    <div class="allocation">
      <h2>标准组合配置</h2>
      <AllocationChart :weights="accounts[0]?.snapshot.weights" :funds="funds"/>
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
