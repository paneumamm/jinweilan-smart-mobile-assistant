<script setup lang="ts">
import { RefreshLeft } from '@element-plus/icons-vue'
import { ElMessageBox } from 'element-plus'
import { api, session, type Workspace } from '../api/trade'

const props = defineProps<{ workspace?: Workspace; disabled?: boolean }>()
const resetting = defineModel<boolean>({ required: true })
const emit = defineEmits<{ reset: [message: string]; error: [message: string] }>()

async function resetDemo() {
  if (!props.workspace || props.disabled || resetting.value) return
  const latestOrderId = props.workspace.orders[0]?.id ?? 0
  const confirmed = await ElMessageBox.confirm(
    '将清空导入的基金净值、全部调仓计划、交易单、交割、差错重发、快照和操作记录，恢复初始基金、组合及账户 101～104 的现金和持仓。登录账号和角色保留。此操作无法撤销。',
    '重置教学数据',
    { type: 'warning', confirmButtonText: '确认重置', cancelButtonText: '取消',
      confirmButtonClass: 'el-button--danger', closeOnClickModal: false },
  ).catch(() => false)
  if (!confirmed) return
  resetting.value = true
  try {
    const message = await api<string>('demo/reset', { confirmation: 'RESET_DEMO', latestOrderId })
    emit('reset', message)
  } catch (e) {
    emit('error', (e as Error).message)
  } finally {
    resetting.value = false
  }
}
</script>

<template>
  <button v-if="session?.role === 'advisor' && workspace?.demoResetAvailable"
          class="reset" :disabled="disabled || resetting" @click="resetDemo">
    <RefreshLeft aria-hidden="true"/>{{ resetting ? '重置中…' : '重置教学数据' }}
  </button>
</template>
