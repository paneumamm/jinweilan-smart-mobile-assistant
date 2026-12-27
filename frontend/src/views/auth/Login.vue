<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElInput, ElButton } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import { login, session } from '../../api/trade'

const router=useRouter()
const local=import.meta.env.DEV && ['localhost','127.0.0.1'].includes(location.hostname)
const username=ref('')
const password=ref(local ? '123456' : '')
const error=ref('')
const busy=ref(false)

async function submit() {
  if (busy.value || !username.value.trim() || !password.value) return
  busy.value = true
  error.value = ''
  try {
    await login(username.value.trim(), password.value)
    const role = session.value?.role
    if (role !== 'advisor' && role !== 'trader') {
      session.value = null
      throw Error('无法识别账号身份，请联系管理员')
    }
    await router.replace(role === 'advisor' ? '/portfolio-rebalance' : '/trade-order')
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <div class="login-page">
    <div class="brand"><i class="mark"></i>金微蓝 <span>基金投顾管理平台</span></div>
    <div class="login-body">
      <div class="art">
        <small>JINWEILAN　 /　 FUND ADVISORY</small>
        <h1>交易管理系统</h1>
        <p>投资调仓　 /　 交易执行　 /　 交割与差错处理</p>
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
        <div class="login-heading">
          <h2>账号登录</h2>
          <p>投顾与交易员共用此入口</p>
        </div>
        <label>账号<ElInput v-model="username" :prefix-icon="User" autocomplete="username" placeholder="请输入账号"/></label>
        <label>密码<ElInput v-model="password" :prefix-icon="Lock" type="password" show-password autocomplete="current-password" placeholder="请输入密码"/></label>
        <div v-if="error" role="alert">{{ error }}</div>
        <ElButton native-type="submit" type="primary" :disabled="!username.trim() || !password" :loading="busy">登录系统</ElButton>
        <div v-if="local" class="demo">
          <small>本机测试 · 共用密码 123456</small>
          <div>
            <button type="button" :aria-pressed="username === 'tg'" @click="username = 'tg'">投顾 tg</button>
            <button type="button" :aria-pressed="username === 'jy'" @click="username = 'jy'">交易员 jy</button>
          </div>
        </div>
      </form>
    </div>
    <footer>东北大学软件学院　 ·　 教学模拟环境　 ·　 不涉及真实交易</footer>
  </div>
</template>

<style scoped>
.login-page {
  min-height:100dvh; display:grid; grid-template-columns:minmax(0,1fr); grid-template-rows:auto 1fr auto;
  background:radial-gradient(ellipse at 4% 100%, #0a5269, transparent 54%),
             linear-gradient(115deg,#0b1b36,#10305c);
}
.brand { padding:30px 6% }
.brand span { font-size:15px; color:#c2d4ec; border-left:1px solid #ffffff45; padding-left:16px; margin-left:6px; font-weight:400 }
.login-body { min-width:0; display:flex; align-items:center; justify-content:space-between; margin:auto; width:min(86%,1140px); gap:7%; padding-block:26px }
.art { width:min(53%,590px); color:white }
.art small { color:#75e6d6; letter-spacing:3px }
.art h1 { font-size:clamp(32px,4vw,56px); letter-spacing:4px; margin:10px 0 }
.art p { color:#cedef2; font-size:16px; letter-spacing:1px }
.art svg { width:100%; margin:34px 0 0 }
.login { grid-template-columns:minmax(0,1fr); background:white; width:410px; max-width:100%; display:grid; gap:20px; padding:36px 40px; border-radius:18px; box-shadow:0 24px 72px #04193944 }
.login-heading p { margin-top:6px; color:var(--muted) }
.login label { font-weight:600; color:#253f5d }
.login .el-input { font-weight:400 }
.login .el-button { font-weight:600 }
.login h2 { font-size:24px; margin:0 0 4px }
.login .el-input { height:46px; margin-top:8px }
.login .el-button { height:46px; font-size:16px }
.login .is-disabled { opacity:1; background:#e1eafd; border-color:transparent; color:#4b6182 }
.demo { border-top:1px solid var(--line); padding-top:16px }
.demo div { display:flex; gap:12px; margin-top:10px }
.demo button { flex:1; padding:8px; background:#f2f6fc; border-radius:7px; color:#405571 }
.demo button:active { opacity:.8 }
.demo button:hover,.demo button[aria-pressed=true] { color:var(--blue); background:#e9f0ff; box-shadow:inset 0 0 0 1px #b8ceff }
footer { padding:26px 10px; color:#b5c9df; text-align:center }
@media(max-width:780px) {
  .brand { padding:22px 18px; font-size:19px; gap:8px }
  .brand span { font-size:13px; padding-left:12px }
  .login-body { width:100%; flex-direction:column; padding:24px 18px; gap:24px }
  .art { width:min(100%,410px) }
  .art h1 { margin:0; font-size:28px }
  .art small,.art p,.art svg { display:none }
  .login { padding:26px 22px; gap:16px }
  .login-heading p { font-size:13px }
  .login h2 { font-size:20px }
  .demo button { min-height:44px }
  footer { font-size:12px; text-wrap:balance }
}
</style>
