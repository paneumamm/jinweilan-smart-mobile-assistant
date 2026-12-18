<script setup lang="ts">
import { onMounted } from 'vue'
import { ElButton } from 'element-plus'
import { Refresh, Right } from '@element-plus/icons-vue'
import { entries } from '../../router'
import { useHealth } from '../../stores/health'

const health = useHealth()
onMounted(() => health.refresh())
</script>

<template>
  <h1>交易工作台</h1>
  <p>教学模拟环境 · 投顾生成计划，交易员审核下单。</p>
  <section class="health" aria-live="polite">
    <div>后端 API<b :class="{ ok: health.api === '可访问' }">{{ health.api }}</b></div>
    <div>MySQL 数据库<b :class="{ ok: health.database === '已连接' }">{{ health.database }}</b></div>
    <div>最近检测<b>{{ health.time || '—' }}</b></div>
    <ElButton :loading="health.busy" :icon="Refresh" @click="health.refresh">重新检测</ElButton>
  </section>
  <h2>业务模块</h2>
  <section class="list">
    <RouterLink v-for="item in entries" :key="item.path" :to="item.path">
      <component :is="item.icon" /><strong>{{ item.title }}</strong>
      <span>{{ item.desc }}</span><small>进入</small><Right />
    </RouterLink>
  </section>
</template>

