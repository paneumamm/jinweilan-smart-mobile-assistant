<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElInput, ElButton } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import { login, session } from '../../api/trade'

const router=useRouter()
const route=useRoute()
const trader=computed(()=>route.path==='/login/trader')
const local=import.meta.env.DEV && ['localhost','127.0.0.1'].includes(location.hostname)
const username=ref('')
const password=ref('')
const error=ref('')
const busy=ref(false)
watch(trader,()=>{
  username.value=local?(trader.value?'jy':'tg'):''
  password.value=local?'123456':''
  error.value=''
},{immediate:true})

async function submit() {
  if (busy.value) return
  const role=trader.value?'trader':'advisor'
  busy.value=true
  try {
    await login(username.value.trim(),password.value)
    if(session.value?.role!==role){
      session.value=null
      throw Error('账号与当前登录身份不符，请切换登录入口')
    }
    await router.replace(role==='advisor'?'/portfolio-rebalance':'/trade-order')
  } catch(e) { error.value=(e as Error).message }
  finally { busy.value=false }
}
</script>
<template>
  <div class="login-page">
    <div class="brand"><i class="mark"></i>金微蓝 <span>基金投顾管理平台</span></div>
    <div class="login-body">
      <div class="art">
        <small>JINWEILAN　 /　 FUND ADVISORY</small>
        <h1>交易管理系统</h1>
        <p>{{ trader?'交易单审核　 /　 模拟下单　 /　 交割查询':'组合调仓　 /　 账户调仓　 /　 差错处理' }}</p>
        <svg viewBox="0 0 600 290" aria-hidden="true">
          <defs>
            <linearGradient id="fill" x2="0" y2="1"><stop stop-color="#47ffd1" stop-opacity=".36"/><stop offset="1" stop-color="#47ffd1" stop-opacity="0"/></linearGradient>
            <pattern id="grid" width="48" height="40" patternUnits="userSpaceOnUse"><path d="M0 40V0H48" fill="none" stroke="#fff" opacity=".2"/></pattern>
          </defs>
          <rect width="600" height="290" fill="url(#grid)"/>
          <g v-for="(h,i) in [33,54,73,49,60,99,83,108,126,112,121,147,165,184,165,194,216,243]" :key="i">
            <rect :x="i*34" :y="290-h" width="18" :height="h" fill="url(#fill)" opacity=".55"/>
          </g>
          <path d="M0 225L76 185 138 207 231 131 288 151 395 72 460 99 556 23 600 34V290H0Z" fill="url(#fill)"/>
          <path d="M0 225L76 185 138 207 231 131 288 151 395 72 460 99 556 23 600 34" fill="none" stroke="#66f2d4" stroke-width="3"/>
          <path d="M0 253Q90 224 139 232T290 191 450 154 600 82" fill="none" stroke="#ffcb65" stroke-width="2"/>
          <circle cx="556" cy="23" r="12" fill="#fff" opacity=".2"/><circle cx="556" cy="23" r="5" fill="white"/>
        </svg>
      </div>
      <form class="login" @submit.prevent="submit">
        <h2>账号登录</h2>
        <div class="roles">
          <RouterLink to="/login/advisor">投顾登录</RouterLink>
          <RouterLink to="/login/trader">交易员登录</RouterLink>
        </div>
        <label>账号<ElInput v-model="username" :prefix-icon="User" autocomplete="username" placeholder="请输入账号"/></label>
        <label>密码<ElInput v-model="password" :prefix-icon="Lock" type="password" show-password autocomplete="current-password" placeholder="请输入密码"/></label>
        <div v-if="error" role="alert">{{ error }}</div>
        <ElButton native-type="submit" type="primary" :disabled="!username||!password" :loading="busy">登录系统</ElButton>
        <small v-if="local">本机测试　账号 {{ trader?'jy':'tg' }}　密码 123456</small>
      </form>
    </div>
    <footer>东北大学软件学院　 ·　 教学模拟环境　 ·　 不涉及真实交易</footer>
  </div>
</template>
