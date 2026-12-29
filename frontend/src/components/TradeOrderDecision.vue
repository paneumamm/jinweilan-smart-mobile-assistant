<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElButton, ElDialog, ElInput } from 'element-plus'
import DuplicateWarning from './DuplicateWarning.vue'
import { duplicateOrders, type Duplicate } from '../views/trade-order/orderInsights'
import { ApiError, api, session, type Workspace } from '../api/trade'
import {
  decideTradeOrder, sourceLabels, statusLabels,
  type OrderScenario, type TradeOrderListVO,
} from '../api/tradeOrder'

type NoticeType = 'success' | 'warning' | 'error' | 'info'
interface Notice { type: NoticeType; text: string }

const props = defineProps<{ order: TradeOrderListVO }>()
const emit = defineEmits<{ changed: []; notify: [notice: Notice] }>()

const submitting = ref<'order' | 'reject' | null>(null)
const confirmVisible = ref(false)
const rejectVisible = ref(false)
const scenario = ref<OrderScenario>('SUCCESS')
const reason = ref('')
const reasonTouched = ref(false)
const trader = computed(() => session.value?.role === 'trader')
const operable = computed(() => trader.value && props.order.status === 'PENDING')
const itemCount = computed(() => props.order.itemCount ?? 0)
const trimmedReason = computed(() => reason.value.trim())
const reasonError = computed(() => {
  if (!reasonTouched.value) return ''
  if (!trimmedReason.value) return '驳回原因去除首尾空白后不能为空'
  if (trimmedReason.value.length > 200) return '驳回原因最长 200 字'
  return ''
})
const reasonValid = computed(() => trimmedReason.value.length > 0 && trimmedReason.value.length <= 200)
const busy = computed(() => submitting.value !== null)

const money = (value: number) => Number(value).toLocaleString('zh-CN', {
  minimumFractionDigits: 2, maximumFractionDigits: 2,
})

watch(() => [props.order.id, props.order.status, itemCount.value] as const, () => {
  if (itemCount.value < 2 && scenario.value === 'PARTIAL') scenario.value = 'SUCCESS'
  if (props.order.status !== 'PENDING') {
    confirmVisible.value = false
    rejectVisible.value = false
  }
})

const checking = ref(false)
const matches = ref<Duplicate[]>([])
const checkFailed = ref(false)
const acknowledged = ref(false)
const needsReview = computed(() => checking.value || ((matches.value.length > 0 || checkFailed.value) && !acknowledged.value))
let checkId = 0
async function openConfirm() {
  if (busy.value || !operable.value) return
  scenario.value = 'SUCCESS'
  const seq = ++checkId
  const id = props.order.id
  matches.value = []
  checkFailed.value = acknowledged.value = false
  checking.value = true
  confirmVisible.value = true
  try {
    const data = await api<Workspace>('workspace')
    if (seq !== checkId) return
    if (data.orders.find(o => o.id === id)?.status !== 'PENDING') {
      confirmVisible.value = false
      emit('notify', { type:'warning', text:'交易单状态已变化，请重新核对。' })
      emit('changed')
      return
    }
    matches.value = duplicateOrders(data).get(id) ?? []
  } catch {
    if (seq === checkId) checkFailed.value = true
  } finally {
    if (seq === checkId) checking.value = false
  }
}

function openReject() {
  if (busy.value || !operable.value) return
  reason.value = ''
  reasonTouched.value = false
  rejectVisible.value = true
}

function failed(e: unknown) {
  confirmVisible.value = false
  rejectVisible.value = false
  if (e instanceof ApiError) {
    if (e.status === 409) {
      emit('notify', {
        type: 'warning',
        text: '交易单状态冲突：' + e.message + '。已重新查询当前交易单，请核对最新结果。',
      })
      emit('changed')
      return
    }
    if (e.status !== undefined) {
      emit('notify', { type: 'error', text: '操作未成功：' + e.message })
      if (e.status >= 500) emit('changed')
      return
    }
    if (e.kind === 'timeout') {
      emit('notify', {
        type: 'warning',
        text: '提交超时，结果未知。已重新查询当前交易单，请先核对状态，再决定是否重试；系统未自动重复提交。',
      })
      emit('changed')
      return
    }
    if (e.kind === 'network') {
      emit('notify', {
        type: 'warning',
        text: '网络异常，结果未知。已重新查询当前交易单，请先核对状态，再决定是否重试；系统未自动重复提交。',
      })
      emit('changed')
      return
    }
  }
  emit('notify', {
    type: 'warning',
    text: '提交结果未知，已重新查询当前交易单，请核对状态后再操作；系统未自动重复提交。',
  })
  emit('changed')
}

async function submitOrder() {
  if (needsReview.value || busy.value || !operable.value) return
  if (scenario.value === 'PARTIAL' && itemCount.value < 2) {
    emit('notify', { type: 'error', text: '单明细交易单不能选择部分成功，请在调用网关前调整场景。' })
    return
  }
  submitting.value = 'order'
  const target = props.order
  try {
    const result = await decideTradeOrder(target.id, { scenario: scenario.value })
    confirmVisible.value = false
    emit('notify', {
      type: 'success',
      text: '交易单 ' + target.orderNo + ' 已处理：' + (statusLabels[result] || result),
    })
    emit('changed')
  } catch (e) {
    failed(e)
  } finally {
    submitting.value = null
  }
}

async function submitReject() {
  reasonTouched.value = true
  if (busy.value || !operable.value || !reasonValid.value) return
  submitting.value = 'reject'
  const target = props.order
  try {
    const result = await decideTradeOrder(target.id, { rejection: trimmedReason.value })
    rejectVisible.value = false
    emit('notify', {
      type: 'success',
      text: '交易单 ' + target.orderNo + ' 已处理：' + (statusLabels[result] || result),
    })
    emit('changed')
  } catch (e) {
    failed(e)
  } finally {
    submitting.value = null
  }
}
</script>

<template>
  <span v-if="operable" class="order-decision">
    <ElButton link type="primary" :loading="submitting === 'order'" :disabled="busy" @click="openConfirm">一键下单</ElButton>
    <ElButton link type="danger" :loading="submitting === 'reject'" :disabled="busy" @click="openReject">驳回</ElButton>

    <ElDialog
      v-model="confirmVisible" title="确认模拟下单" width="580px" append-to-body
      :close-on-click-modal="!busy" :close-on-press-escape="!busy" :show-close="!busy">
      <div class="confirm-facts">
        <div><span>交易单号</span><b>{{ order.orderNo }}</b></div>
        <div><span>交易来源</span><b>{{ sourceLabels[order.sourceType] || order.sourceType || '未知' }}</b></div>
        <div><span>财富账户</span><b>{{ order.accountId }} · {{ order.accountName }}</b></div>
        <div><span>申请总金额（元）</span><b>{{ money(order.totalAmount) }}</b></div>
        <div><span>明细数量</span><b>{{ itemCount }} 笔</b></div>
        <div><span>模拟场景</span><b>{{ scenario }}</b></div>
      </div>
      <p v-if="checking">正在检查重复交易…</p>
      <DuplicateWarning v-if="matches.length" :matches="matches"/>
      <p v-if="checkFailed" role="alert">重复交易检查暂不可用，请手动核对同一账户的交易记录。</p>
      <label v-if="matches.length || checkFailed" class="review">
        <input type="checkbox" v-model="acknowledged" :disabled="busy"> 已核对交易记录，确认继续模拟下单
      </label>
      <label class="scenario-field">模拟结果
        <select v-model="scenario" aria-label="模拟场景" :disabled="busy">
          <option value="SUCCESS">SUCCESS · 全部成功</option>
          <option value="FAIL">FAIL · 全部失败（有效终态，保留失败原因）</option>
          <option value="PARTIAL" :disabled="itemCount < 2">PARTIAL · 部分成功（首笔成功，其余失败；需至少 2 笔明细）</option>
          <option value="TIMEOUT">TIMEOUT · 受理前超时（返回冲突并保留待处理）</option>
        </select>
      </label>
      <p class="dialog-hint">本操作提交模拟下单指令，以服务端返回及刷新后的主单、明细、操作历史为准。重复提交或与他人的操作竞争时只会有一次有效决策；如网络中断或超时，请先核对当前交易单，不要自动重复提交。</p>
      <template #footer>
        <ElButton :disabled="busy" @click="confirmVisible = false">取消</ElButton>
        <ElButton type="primary" :loading="submitting === 'order'" :disabled="busy || needsReview" @click="submitOrder">确认下单</ElButton>
      </template>
    </ElDialog>

    <ElDialog
      v-model="rejectVisible" title="驳回交易单" width="560px" append-to-body
      :close-on-click-modal="!busy" :close-on-press-escape="!busy" :show-close="!busy">
      <div class="confirm-facts">
        <div><span>交易单号</span><b>{{ order.orderNo }}</b></div>
        <div><span>财富账户</span><b>{{ order.accountId }} · {{ order.accountName }}</b></div>
        <div><span>申请总金额（元）</span><b>{{ money(order.totalAmount) }}</b></div>
        <div><span>明细数量</span><b>{{ itemCount }} 笔</b></div>
      </div>
      <label class="reason-field">驳回原因
        <ElInput
          v-model="reason" type="textarea" :rows="4" maxlength="200" show-word-limit resize="none"
          aria-label="驳回原因" placeholder="请填写驳回原因（去除首尾空白后 1–200 字），将整单驳回并保留原有备注。"
          :disabled="busy" @blur="reasonTouched = true"/>
      </label>
      <div class="reason-meta">
        <span class="reason-count">去除首尾空白后 {{ trimmedReason.length }} / 200 字</span>
        <span v-if="reasonError" class="reason-error">{{ reasonError }}</span>
      </div>
      <p class="dialog-hint">驳回仅对当前账户的这张交易单生效，不调用模拟网关、不产生交割、不改变资金与持仓；原备注保持不变，驳回原因单独保存。取消不会发送任何请求。</p>
      <template #footer>
        <ElButton :disabled="busy" @click="rejectVisible = false">取消</ElButton>
        <ElButton type="danger" :loading="submitting === 'reject'" :disabled="busy || !reasonValid" @click="submitReject">确认驳回</ElButton>
      </template>
    </ElDialog>
  </span>
</template>

<style scoped>
.review { display:block; margin:12px 0; color:#89430c }
.order-decision{display:inline-flex;align-items:center;gap:2px;margin-left:8px;vertical-align:middle}
.order-decision :deep(.el-button+.el-button){margin-left:4px}
.confirm-facts{display:grid;grid-template-columns:1fr 1fr;gap:10px 18px;border:1px solid #e3eaf0;background:#f8fbfd;padding:14px 16px;margin-bottom:14px}
.confirm-facts>div{display:flex;flex-direction:column;gap:3px;min-width:0}
.confirm-facts span{font-size:12px;color:#7a899c}
.confirm-facts b{font-weight:500;color:#253b56;overflow-wrap:anywhere}
.scenario-field,.reason-field{display:flex;flex-direction:column;gap:7px;color:#3a4d63;font-size:13px}
.scenario-field select{height:36px;border:1px solid #d4dee8;border-radius:4px;padding:0 9px;background:#fff;color:#263b58}
.reason-meta{display:flex;justify-content:space-between;gap:10px;margin-top:6px;font-size:12px;min-height:18px}
.reason-count{color:#7a899c}
.reason-error{color:#d3453b}
.dialog-hint{font-size:12px;line-height:1.75;color:#78889b;margin-top:12px}
</style>
