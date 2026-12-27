<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import DemoResetButton from '../../components/DemoResetButton.vue'
import { api, session, type Workspace } from '../../api/trade'
import { entries } from '../../router'
import { useHealth } from '../../stores/health'
const health=useHealth()
const data=ref<Workspace>()
const error=ref('')
const resetting = ref(false)
const notice = ref('')
let loadSequence = 0
async function load(){
  const sequence = ++loadSequence
  void health.refresh()
  error.value=''
  try {
    const workspace = await api<Workspace>('workspace')
    if (sequence === loadSequence) data.value = workspace
  } catch (e) {
    if (sequence === loadSequence) error.value = (e as Error).message
  }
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
    <h2>{{ session?.role==='advisor'?'投顾':'交易员' }}工作台</h2>
    <button :disabled="resetting" @click="load"><Refresh aria-hidden="true"/>刷新数据</button>
    <DemoResetButton v-model="resetting" :workspace="data" @reset="afterReset" @error="error = $event; notice = ''"/>
  </div>
  <p v-if="notice" role="status">{{ notice }}</p>
  <p role="alert" v-if="error">{{error}}</p>
  <div class="metrics" v-if="data">
    <RouterLink to="/portfolio-rebalance">标准组合<strong>{{data.portfolios.length}}</strong></RouterLink>
    <RouterLink to="/account-rebalance">财富账户<strong>{{data.accounts.length}}</strong></RouterLink>
    <RouterLink to="/trade-order">待处理交易单<strong>{{data.orders.filter(o=>o.status==='PENDING').length}}</strong></RouterLink>
    <RouterLink to="/correction">未重发失败交割<strong>{{data.items.filter(i=>i.outcome==='FAIL'&&!i.new_order_id).length}}</strong></RouterLink>
  </div>
  <h2>业务导航</h2>
  <RouterLink class="entry" v-for="e in entries" :key="e.path" :to="e.path">
    <component :is="e.icon"/><b>{{e.title}}</b><span>{{e.desc}}</span><u>进入 →</u>
  </RouterLink>
  <p class="muted">API {{ health.api }}　数据库 {{ health.database }}　最近检测 {{ health.time }}</p>
</template>

<style scoped>
.bar { flex-wrap: wrap; gap: 8px 12px; }
[role="status"] { color: #08765f; }
</style>
