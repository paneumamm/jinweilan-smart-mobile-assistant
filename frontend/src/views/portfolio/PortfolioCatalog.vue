<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElInput } from 'element-plus'
import { Search, ArrowRight } from '@element-plus/icons-vue'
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
    components: weights ? Object.entries(weights) : [],
    total: accounts.length,
    matched: accounts.filter(a => a.matches).length,
    adjust: accounts.filter(a => a.matches && a.preview.length).length,
  }
}))
const statusLabels: Record<string, string> = {
  OPEN: '开放', SUSPENDED: '暂停', CLOSED: '关闭', ACTIVE: '有效', INACTIVE: '停用',
}
const percentage = new Intl.NumberFormat('zh-CN', { style: 'percent', maximumFractionDigits: 8 })
</script>

<template>
  <section class="catalog">
    <h2>组合列表 <small>{{ portfolios.length }} 个组合</small></h2>
    <div class="scroll">
      <table class="record-table" aria-label="组合列表">
        <thead><tr>
          <th>组合名称</th><th>成份基金及目标权重</th><th>关联账户</th><th>匹配账户</th><th>待调整</th><th>操作</th>
        </tr></thead>
        <tbody>
          <tr v-for="p in portfolios" :key="p.id">
            <td data-label="组合名称"><RouterLink class="name" :to="{ query: { portfolio: p.id } }">{{ p.name }}</RouterLink></td>
            <td data-label="成份基金及目标权重">
              <div v-if="p.components.length" class="components">
                <span v-for="[code, weight] in p.components" :key="code">{{ code }} {{ percentage.format(weight) }}</span>
              </div>
              <small v-else>暂无配置快照</small>
            </td>
            <td data-label="关联账户">{{ p.total }} 户</td><td data-label="匹配账户">{{ p.matched }} 户</td><td data-label="待调整">{{ p.adjust }} 户</td>
            <td data-label="操作"><RouterLink class="open" :to="{ query: { portfolio: p.id } }">
              查看组合 <ArrowRight/>
            </RouterLink></td>
          </tr>
          <tr v-if="!portfolios.length"><td colspan="6" class="empty">暂无已有组合</td></tr>
        </tbody>
      </table>
    </div>
    <div class="pool-tools">
      <h2>基金池 <small>{{ funds.length }} / {{ data.funds.length }} 只</small></h2>
      <select v-model="category" aria-label="基金类型">
        <option value="">全部类型</option>
        <option v-for="type in categories" :key="type">{{ type }}</option>
      </select>
      <ElInput v-model="query" clearable :prefix-icon="Search" placeholder="搜索基金代码或名称" aria-label="搜索基金代码或名称"/>
    </div>
    <div class="scroll">
      <table class="record-table" aria-label="基金池">
        <thead><tr><th>基金代码</th><th>基金名称</th><th>基金类型</th><th>风险等级</th><th>申购 / 赎回</th><th>状态</th><th>所属组合（按可用快照）</th></tr></thead>
        <tbody>
          <tr v-for="f in funds" :key="f.code">
            <td data-label="基金代码">{{ f.code }}</td><td data-label="基金名称">{{ f.name }}</td><td data-label="基金类型">{{ f.category }}</td>
            <td data-label="风险等级">{{ f.risk_level || '—' }}</td>
            <td data-label="申购 / 赎回"><span :class="{'restricted': f.subscription_status !== 'OPEN'}">{{ statusLabels[f.subscription_status || ''] || '—' }}</span>
              / <span :class="{'restricted': f.redemption_status !== 'OPEN'}">{{ statusLabels[f.redemption_status || ''] || '—' }}</span></td>
            <td data-label="状态"><span class="tag" :class="f.status === 'ACTIVE' ? 'status-success' : 'status-fail'">{{ statusLabels[f.status || ''] || '未知' }}</span></td>
            <td data-label="所属组合（按可用快照）">
              <span v-for="p in portfolios.filter(p => p.components.some(([code]) => code === f.code))"
                :key="p.id" class="tag">{{ p.name }}</span>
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
</template>

<style scoped>
h2 small { font-weight: 400 }
.name { font-weight: 600; font-size: 15px }
.open, .components, .pool-tools { display: flex; align-items: center; gap: 10px }
.open svg { width: 13px }
.components { flex-wrap: wrap; max-width: 360px; gap: 6px }
.components span { padding: 3px 9px; color: #345a83; background: #edf5fc; border-radius: 4px }
.pool-tools { margin-top: 28px; flex-wrap: wrap }
.pool-tools h2 { margin: 0 auto 0 0 }
.pool-tools .el-input { width: 235px; max-width: 100% }
.tag { margin-right: 5px }
.tag + .unassigned { display: none }
.restricted { color: #b53b2d }
@media (max-width: 680px) {
  .pool-tools h2 { width: 100% }
  .pool-tools .el-input { flex: 1; min-width: 160px }
}
</style>
