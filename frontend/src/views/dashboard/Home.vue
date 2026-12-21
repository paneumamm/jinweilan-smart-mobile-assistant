<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { api, session, type Workspace } from '../../api/trade'
import { entries } from '../../router'
import { useHealth } from '../../stores/health'
const health=useHealth()
const data=ref<Workspace>()
const error=ref('')
async function load(){
  void health.refresh()
  error.value=''
  try { data.value=await api<Workspace>('workspace') }
  catch(e){ error.value=(e as Error).message }
}
onMounted(load)
</script>
<template>
  <div class="bar"><h2>{{ session?.role==='advisor'?'投顾':'交易员' }}工作台</h2><button @click="load">刷新数据</button></div>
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
