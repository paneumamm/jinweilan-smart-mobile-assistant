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
</script>

<template>
  <div class="portfolio-overview">
    <section class="configuration" aria-labelledby="target-heading">
      <h2 id="target-heading">标准组合配置</h2>
      <div v-if="targets.length" class="target-grid">
        <div v-for="target in targets" :key="target.code" class="target">
          <div class="target-label">
            <span>{{ target.name }}</span>
            <span class="weight">{{ percent(target.weight) }}</span>
          </div>
          <div class="fund-code">{{ target.code }}</div>
          <div class="weight-track" aria-hidden="true">
            <span :style="{ width: percent(target.weight) }"/>
          </div>
        </div>
      </div>
      <p v-else class="empty-target">当前组合暂无账户快照，暂无法展示目标权重。</p>
    </section>

    <div class="account-heading">
      <h2>财富账户</h2>
      <span>按状态筛选</span>
    </div>
    <div class="status-grid" role="group" aria-label="账户状态筛选">
      <button
        v-for="metric in counts"
        :key="metric.key"
        type="button"
        class="status-card"
        :class="['status-' + metric.key, { active: modelValue === metric.key }]"
        :aria-pressed="modelValue === metric.key"
        @click="emit('update:modelValue', metric.key)"
      >
        <span class="status-label">{{ metric.label }}</span>
        <strong>{{ metric.count }}<span> 户</span></strong>
      </button>
    </div>
  </div>
</template>

<style scoped>
.portfolio-overview {
  margin: 22px 0 16px;
}

.configuration {
  padding: 24px;
  line-height: 1.6;
}

.configuration h2,
.account-heading h2 {
  margin: 0;
  font-size: 18px;
}

.target-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 16px;
  margin-top: 18px;
}

.target {
  min-width: 0;
  padding: 14px 16px;
  border: 1px solid #dfe7f1;
  border-radius: 8px;
  background: #f8fafc;
}

.target-label {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: baseline;
  gap: 8px;
  font-weight: 600;
}

.weight {
  color: #245fc6;
  font-size: 19px;
  font-variant-numeric: tabular-nums;
}

.fund-code {
  margin: 2px 0 10px;
  color: #60748e;
  font-size: 12px;
}

.weight-track {
  height: 6px;
  overflow: hidden;
  border-radius: 6px;
  background: #e3eaf3;
}

.weight-track span {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: #3477d7;
}

.empty-target {
  margin: 12px 0 0;
}

.account-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 25px 0 12px;
}

.account-heading span {
  color: #60748e;
  font-size: 13px;
}

.status-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.status-card {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 10px;
  padding: 17px 20px;
  border: 1px solid #dfe7f1;
  border-radius: 9px;
  background: #fff;
  color: #243b5c;
  text-align: left;
  font: inherit;
  cursor: pointer;
  transition: border-color 150ms, background-color 150ms;
}

.status-card:hover,
.status-card:focus-visible {
  border-color: #3477d7;
  outline-color: #3477d7;
}

.status-card.active {
  border-color: #3477d7;
  background: #eff6ff;
  box-shadow: inset 0 0 0 1px #3477d7;
}

.status-label {
  color: #566880;
  font-size: 13px;
}

.status-card strong {
  font-size: 29px;
  line-height: 1.15;
  font-variant-numeric: tabular-nums;
}

.status-card strong span {
  font-size: 13px;
  font-weight: 400;
}

.status-adjust strong { color: #a45b00 }
.status-balanced strong { color: #087c70 }
.status-excluded strong { color: #60748e }

@media (max-width: 700px) {
  .status-grid { grid-template-columns: repeat(2, minmax(0, 1fr)) }
  .status-card { padding: 14px }
}
</style>
