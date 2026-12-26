<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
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

async function resetDemo() {
  if (!data.value || resetting.value) return
  const latestOrderId = data.value.orders[0]?.id ?? 0
  const confirmed = await ElMessageBox.confirm(
    '将清空全部调仓计划、交易单、交割、差错重发、快照和操作记录，恢复初始基金、组合及账户 101～104 的现金和持仓。登录账号和角色保留。此操作无法撤销。',
    '重置教学数据',
    { type: 'warning', confirmButtonText: '确认重置', cancelButtonText: '取消',
      confirmButtonClass: 'el-button--danger', closeOnClickModal: false },
  ).catch(() => false)
  if (!confirmed) return
  resetting.value = true
  notice.value = ''
  error.value = ''
  try {
    notice.value = await api<string>('demo/reset', { confirmation: 'RESET_DEMO', latestOrderId })
    data.value = undefined
    await load()
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    resetting.value = false
  }
}
onMounted(load)
</script>
<template>
  <div class="bar">
    <h2>{{ session?.role==='advisor'?'投顾':'交易员' }}工作台</h2>
    <button :disabled="resetting" @click="load">刷新数据</button>
    <button v-if="session?.role === 'advisor' && data?.demoResetAvailable" class="reset"
            :disabled="resetting" @click="resetDemo">{{ resetting ? '重置中…' : '重置教学数据' }}</button>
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
.bar .reset { margin-left: 0; color: #b4392b; }
[role="status"] { color: #08765f; }
</style>
