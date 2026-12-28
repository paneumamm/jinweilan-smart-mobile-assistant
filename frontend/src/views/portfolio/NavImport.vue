<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElButton, ElDialog, ElMessage } from 'element-plus'
import { Upload } from '@element-plus/icons-vue'
import { api, ApiError, type FundQuote } from '../../api/trade'

const props = defineProps<{ funds: FundQuote[] }>()
const emit = defineEmits<{ imported: [] }>()
const open = ref(false)
const busy = ref(false)
const source = ref('')
const overwrite = ref(false)
const error = ref('')
const fileInput = ref<HTMLInputElement>()
const header = '日期,基金代码,单位净值'
const template = 'data:text/csv;charset=utf-8,' + encodeURIComponent(
  '\uFEFF' + header + '\r\n2026-12-21,F01,1.2400\r\n2026-12-21,F02,1.0830\r\n2026-12-22,F01,1.2470\r\n')
function clear() {
  source.value = ''
  overwrite.value = false
  error.value = ''
}
async function readFile() {
  const input = fileInput.value!
  const file = input.files?.[0]
  if (!file) return
  input.value = ''
  clear()
  if (file.size > 512 * 1024) {
    error.value = '文件超过 512 KB，请拆分导入'
    return
  }
  busy.value = true
  try {
    source.value = await file.text()
    if (!source.value.trim()) error.value = '文件为空'
  } catch { error.value = '文件读取失败，请选择 UTF-8 CSV 文件' }
  finally { busy.value = false }
}
const preview = computed(() => {
  const rows: { date:string; code:string; value:string }[] = []
  const seen = new Set<string>()
  const names = new Map(props.funds.map(f => [f.code, f.name]))
  const errors: string[] = []
  const lines = source.value.split(/\r?\n/)
  for (const [i, line] of lines.entries()) {
    if (!line.trim()) continue
    const cells = line.split(/[,，\t]/).map(v => v.trim().replace(/^"(.*)"$/, '$1').trim())
    if (!rows.length && !errors.length && cells.join(',') === header) continue
    const [raw, id, value] = cells
    const date = raw.replaceAll('/', '-').split('-').map(v => v.padStart(2,'0')).join('-')
    const code = id?.toUpperCase()
    const key = date + ':' + code
    let reason = ''
    if (cells.length !== 3) reason = '需要日期、基金代码、单位净值三列'
    else if (!/^[1-9]\d{3}-\d{2}-\d{2}$/.test(date) || !Number.isFinite(Date.parse(date)) ||
             new Date(date).toISOString().slice(0,10) !== date) reason = '日期无效，请使用 YYYY-MM-DD'
    else if (!names.has(code)) reason = '基金池中没有该代码'
    else if (!/^\d{1,8}(\.\d{1,4})?$/.test(value) || Number(value) <= 0) reason = '净值须为正数，最多 8 位整数、4 位小数'
    else if (seen.has(key)) reason = '同一基金在同一天重复出现'
    if (reason) errors.push('第 ' + (i + 1) + ' 行 · ' + reason)
    else {
      seen.add(key)
      rows.push({date, code, value})
    }
    if (rows.length > 2000 || errors.length >= 10) break
  }
  if (rows.length > 2000) errors.push('每批最多 2000 条，请拆分导入')
  if (source.value.trim() && !rows.length && !errors.length) errors.push('请在表头下添加数据')
  return { rows, names, errors, dates: new Set(rows.map(r => r.date)).size, count: new Set(rows.map(r => r.code)).size }
})
async function submit() {
  const { rows, errors } = preview.value
  if (busy.value || !rows.length || errors.length) return
  busy.value = true
  error.value = ''
  try {
    const result = await api<{ added:number; changed:number; unchanged:number }>('fund-nav/import',
      { rows, overwrite: overwrite.value })
    ElMessage.success('导入完成，新增 ' + result.added + ' 条，更新 ' + result.changed + ' 条，未变化 ' + result.unchanged + ' 条')
    open.value = false
    emit('imported')
  } catch (e) {
    error.value = e instanceof ApiError && e.kind !== 'http' ? '连接异常，请刷新并核对净值后重试' : (e as Error).message
  } finally { busy.value = false }
}
</script>

<template>
  <ElButton type="primary" plain :icon="Upload" @click="open = true">导入净值</ElButton>
  <ElDialog v-model="open" title="导入基金净值" width="660px" top="6vh" append-to-body
            :close-on-click-modal="false" :close-on-press-escape="!busy" :show-close="!busy" @closed="clear">
    <div class="import-body">
      <div class="actions">
        <input ref="fileInput" type="file" hidden accept=".csv,.tsv,.txt" @change="readFile">
        <ElButton :disabled="busy" @click="fileInput?.click()">选择 CSV 文件</ElButton>
        <a :href="template" download="基金净值导入模板.csv">下载示例模板</a>
      </div>
      <label>按日期、基金代码、单位净值排列。支持 UTF-8 CSV 或从 Excel 粘贴，每批最多 2000 条。
        <textarea v-model="source" :disabled="busy" maxlength="524288" rows="5"
          :placeholder="header + '\n2026-12-21,F01,1.2400\n2026-12-21,F02,1.0830'"
          @input="error = ''; overwrite = false"/>
      </label>
      <div v-if="preview.errors.length" role="alert" class="problems">
        <div v-for="msg in preview.errors" :key="msg">{{ msg }}</div>
      </div>
      <template v-else-if="preview.rows.length">
        <strong>预览 · {{ preview.dates }} 个日期，{{ preview.count }} 只基金，共 {{ preview.rows.length }} 条</strong>
        <div class="sample">
          <table>
            <thead><tr><th>日期</th><th>基金</th><th>单位净值</th></tr></thead>
            <tbody><tr v-for="r in preview.rows" :key="r.date+r.code">
              <td>{{ r.date }}</td><td>{{ r.code }} {{ preview.names.get(r.code) }}</td><td>{{ Number(r.value).toFixed(4) }}</td>
            </tr></tbody>
          </table>
        </div>
      </template>
      <label><input v-model="overwrite" type="checkbox" :disabled="busy"> 覆盖同一基金同一日期已有的不同净值</label>
      <small>新日期会更新对应基金的最新净值和调仓预估。补录早期日期只更新历史。未勾选覆盖时，遇到冲突整批取消。</small>
      <div v-if="error" role="alert" class="problems">{{ error }}</div>
    </div>
    <template #footer>
      <ElButton :disabled="busy" @click="open = false">取消</ElButton>
      <ElButton type="primary" :loading="busy" :disabled="!!preview.errors.length || !preview.rows.length" @click="submit">确认导入</ElButton>
    </template>
  </ElDialog>
</template>

<style scoped>
.import-body { display:grid; gap:12px; grid-template-columns:minmax(0,1fr); line-height:1.6 }
.actions { display:flex; align-items:center; flex-wrap:wrap; gap:14px }
a { color:var(--blue) }
textarea { display:block; width:100%; padding:10px; margin-top:8px; border:1px solid #bbcbe0; border-radius:7px; font:14px/1.5 monospace; resize:vertical }
.sample, .problems { max-height:200px; overflow:auto }
.problems { color:#b42335; background:#fff2f2; border-radius:6px; padding:8px }
th { position:sticky; top:0 }
td, th { padding:6px; text-align:left }
td:last-child, th:last-child { text-align:right }
small { color:var(--muted); font-size:13px }
@media(max-width:480px) {
  table, th { font-size:12px; white-space:normal }
  td, th { padding:5px 2px }
}
</style>
