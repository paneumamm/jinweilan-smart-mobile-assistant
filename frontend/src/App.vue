<script setup lang="ts">
import { Grid, User, Histogram } from '@element-plus/icons-vue'
import { session } from './api/trade'
import { entries } from './router'
</script>

<template>
  <aside>
    <strong><Histogram />金微蓝</strong>
    <nav>
      <RouterLink to="/"><Grid />工作台</RouterLink>
      <small>交易管理</small>
      <RouterLink v-for="item in entries" :key="item.path" :to="item.path">
        <component :is="item.icon" />{{ item.title }}
      </RouterLink>
    </nav>
    <small>PHASE 1　/　教学模拟</small>
  </aside>
  <main>
    <header>交易管理子系统　 /　 {{ $route.meta.title }}
      <div v-if="session">{{ session.role === 'advisor' ? '投顾' : '交易员' }}　<button @click="session=null; $router.push('/login')">退出登录</button></div>
      <RouterLink v-else to="/login"><User />登录</RouterLink>
    </header>
    <article><RouterView /></article>
  </main>
</template>

