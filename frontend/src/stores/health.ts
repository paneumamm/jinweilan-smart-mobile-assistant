import { defineStore } from 'pinia'
import { checkHealth } from '../api/health'

export const useHealth = defineStore('health', {
  state: () => ({ busy: false, api: '待检测', database: '待检测', time: '' }),
  actions: {
    async refresh() {
      if (this.busy) return
      this.busy = true
      try {
        const result = await checkHealth()
        this.api = '可访问'
        this.database = result.database === 'UP' ? '已连接' : '不可用'
      } catch {
        this.api = '请求失败'
        this.database = '未知'
      } finally {
        this.time = new Date().toLocaleTimeString('zh-CN')
        this.busy = false
      }
    }
  }
})
