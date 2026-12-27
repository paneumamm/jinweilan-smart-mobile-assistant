<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElConfigProvider } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { Fold, Grid, SwitchButton, UserFilled } from '@element-plus/icons-vue'
import { session } from './api/trade'
import { entries } from './router'

const route = useRoute()
const router = useRouter()
const compact = ref(false)
const tabStrip = ref<HTMLElement>()
const tabs = ref<string[]>([])
const activeTab = computed(() => route.path.startsWith('/trade-order/') ? '/trade-order' : route.path)
watch(() => route.path, path => {
  const tab = path.startsWith('/trade-order/') ? '/trade-order' : path
  if (entries.some(e=>e.path===tab) && !tabs.value.includes(tab)) tabs.value.push(tab)
  nextTick(() => {
    const active = tabStrip.value?.querySelector<HTMLElement>('.current, a.router-link-exact-active')
    if (active && tabStrip.value) tabStrip.value.scrollLeft = active.offsetLeft - 12
  })
},{immediate:true})
watch(session, user=>{
  if (!user) {
    tabs.value=[]
    router.replace('/login')
  }
})
function close(path:string) {
  tabs.value=tabs.value.filter(t=>t!==path)
  if (activeTab.value===path) router.push(tabs.value.at(-1) || '/')
}
</script>
<template>
  <ElConfigProvider :locale="zhCn">
  <RouterView v-if="route.path.startsWith('/login')" />
  <div v-else-if="session" class="shell" :class="{compact}">
    <aside>
      <RouterLink class="brand" to="/"><i class="mark"></i><b>金微蓝</b></RouterLink>
      <nav>
        <RouterLink to="/" title="工作台"><Grid/><span>工作台</span></RouterLink>
        <small>交易管理</small>
        <RouterLink v-for="item in entries" :key="item.path" :to="item.path" :title="item.title" :class="{ selected: activeTab === item.path }">
          <component :is="item.icon"/><span>{{ item.title }}</span>
        </RouterLink>
      </nav>
    </aside>
    <main>
      <header>
        <button aria-label="展开或收起菜单" @click="compact=!compact"><Fold/></button>
        <span class="crumb">首页　/　交易管理　/　{{ route.meta.title }}</span>
        <RouterLink class="mobile-brand" to="/"><i class="mark"></i>金微蓝</RouterLink>
        <em>教学模拟</em>
        <UserFilled/>{{ session.role==='advisor'?'投顾':'交易员' }}
        <button class="logout" @click="session=null"><SwitchButton/>退出</button>
      </header>
      <div ref="tabStrip" class="tabs">
        <RouterLink to="/">首页</RouterLink>
        <span v-for="tab in tabs" :key="tab" :class="{current:activeTab===tab}">
          <RouterLink :to="tab">{{ entries.find(e=>e.path===tab)?.title }}</RouterLink>
          <button aria-label="关闭标签" @click="close(tab)">×</button>
        </span>
      </div>
      <article><RouterView/></article>
    </main>
  </div>
  </ElConfigProvider>
</template>
