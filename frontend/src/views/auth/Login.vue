<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElInput, ElButton } from 'element-plus'
import { login,session } from '../../api/trade'

const router=useRouter()
const username=ref('')
const password=ref('')
const error=ref('')
const busy=ref(false)
async function submit() {
  busy.value=true
  try {
    await login(username.value,password.value)
    await router.push(session.value?.role==='advisor'?'/portfolio-rebalance':'/trade-order')
  } catch(e) { error.value=(e as Error).message }
  finally { password.value=''; busy.value=false }
}
</script>
<template>
  <form class="login" @submit.prevent="submit">
    <h1>登录金微蓝</h1>
    <div>教学模拟 · 请选择本机生成的投顾或交易员账号</div>
    <ElInput v-model="username" autocomplete="username" placeholder="用户名"/>
    <ElInput v-model="password" type="password" autocomplete="current-password" placeholder="密码" show-password/>
    <div v-if="error" role="alert">{{ error }}</div>
    <ElButton native-type="submit" type="primary" :loading="busy" :disabled="!username || !password">登录</ElButton>
    <small>本机可用 scripts/show-demo.ps1 查看教学账号。</small>
  </form>
</template>
