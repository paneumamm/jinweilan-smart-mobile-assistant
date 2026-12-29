<script setup lang="ts">
import { computed } from 'vue'
import { ArrowDown, FirstAidKit } from '@element-plus/icons-vue'
import type { AccountRebalancePreview } from '../../api/account-rebalance'
import type { FundQuote } from '../../api/trade'
import { diagnoseAccount } from './accountHealth'

const props = defineProps<{
  balanced: boolean
  preview: AccountRebalancePreview
  funds: FundQuote[]
  custom: boolean
  draft: boolean
}>()
defineEmits<{ instructions: [] }>()
const health = computed(() => diagnoseAccount(props.preview, props.funds))
const pct = (v: number) => v.toLocaleString('zh-CN', { style: 'percent', maximumFractionDigits: 2 })
const points = (v: number) => Number((Math.abs(v) * 100).toFixed(2))
const band = computed(() => {
  const h = health.value
  if (h.state !== 'rated' || h.score === null) return { text:'暂不评分', color:'var(--muted)' }
  if (h.score >= 90) return { text:'接近目标', color:'var(--green)' }
  if (h.score >= 75) return { text:'轻度偏离', color:'var(--blue)' }
  return { text:'偏离较大', color:'#b45309' }
})
</script>

<template>
  <section class="health" aria-label="账户健康诊断">
    <header>
      <h3><FirstAidKit aria-hidden="true"/>账户健康诊断</h3>
      <span>{{ draft ? '标准组合参考 · 自定义方案待预览' : custom ? '对照自定义目标' : '对照标准组合' }}</span>
      <button v-if="!draft && preview.executable && preview.trades.length" class="advice" @click="$emit('instructions')">
        {{ preview.kind === 'OPEN' ? '查看建仓建议' : '查看调仓建议' }}（{{ preview.trades.length }} 笔）↓
      </button>
    </header>
    <template v-if="health.state === 'rated'">
      <div class="summary-grid">
        <div class="grade" :style="{ '--accent': band.color }">
          <div class="dial">
            <svg viewBox="0 0 100 100" aria-hidden="true">
              <circle cx="50" cy="50" r="43" stroke="#eaf0f8"/>
              <circle v-if="health.score" cx="50" cy="50" r="43" pathLength="100" stroke="var(--accent)"
                      :stroke-dasharray="health.score + ' 100'" stroke-linecap="round"/>
            </svg>
            <strong>{{ health.score ?? '—' }}</strong>
            <small>教学评分</small>
          </div>
          <div><b>{{ band.text }}</b><span>偏离度 {{ pct(health.deviation) }}</span></div>
        </div>
        <div class="dimensions">
          <div v-for="m in health.metrics" :key="m.label" class="dimension">
            <span>{{ m.label }}</span>
            <div class="track"><i :style="{ width:pct(m.ratio ?? 0) }"/></div>
            <b>{{ m.ratio == null ? '—' : pct(m.ratio) }}</b>
          </div>
        </div>
        <div class="findings">
          <b>诊断结果</b>
          <p v-if="health.largest">
            {{ health.largest.fundName }}{{ health.largest.deviationWeight < 0 ? '超配' : '低配' }}
            {{ points(health.largest.deviationWeight) }} 个百分点，当前 {{ pct(health.largest.actualWeight) }}，目标 {{ pct(health.largest.targetWeight) }}。
          </p>
          <p v-else-if="balanced || !preview.issues.length">持仓金额与目标一致，无需调仓。</p>
          <p v-if="health.opposite && !health.extra.length && !health.absent.length">
            {{ health.opposite.fundName }}{{ health.opposite.deviationWeight < 0 ? '超配' : '低配' }}
            {{ points(health.opposite.deviationWeight) }} 个百分点。
          </p>
          <p v-if="health.extra.length">非目标持仓：{{ health.extra.join('、') }}。</p>
          <p v-if="health.absent.length">尚未持有：{{ health.absent.join('、') }}。</p>
          <p v-if="health.missing.length">{{ health.missing.join('、') }} 缺少风险等级，暂不计算总分。</p>
        </div>
      </div>
      <details>
        <summary>评分依据与扣分明细 <ArrowDown aria-hidden="true"/></summary>
        <div class="rules">
          <div v-for="m in health.metrics" :key="m.label">
            <b>{{ m.label }} · {{ m.weight }} 分</b>
            <span>{{ m.ratio === null ? '数据不足' : '扣 ' + ((1 - m.ratio) * m.weight).toFixed(2) + ' 分' }}</span>
          </div>
          <p>配置匹配度为 100% 减去偏离度。各基金和现金的实际占比与目标占比之差取绝对值，加总后除以 2 得到偏离度。</p>
          <p>分散度从 100% 起算，按单只基金最高占比超出目标的部分扣减。持仓中最高为 {{ pct(health.maxActual) }}，目标中最高为 {{ pct(health.maxTarget) }}。</p>
          <p>风险匹配度将 R1～R5 记作 1～5，按基金权重加权。100% 减去两组均值的绝对差除以 4。
            <template v-if="!health.missing.length">持仓均值 {{ health.actualRisk.toFixed(2) }}，目标均值 {{ health.targetRisk.toFixed(2) }}。</template>
            分散度和风险匹配度均不计现金。</p>
          <p>资金利用率为 100% 减去现金占比 {{ pct(preview.cashWeight) }}。总分按各项满分乘对应比率，加总后四舍五入。90 分起接近目标，75～89 分轻度偏离，低于 75 分偏离较大。</p>
          <p>仅供教学演示，反映账户与所选目标的匹配情况，不评估客户风险承受能力或未来收益。</p>
        </div>
      </details>
    </template>
    <p v-else-if="health.state === 'cash'" class="notice"><b>待建仓</b>　资金全部为现金，建仓后可查看健康评分。</p>
    <p v-else-if="health.state === 'empty'" class="notice">账户暂无资产，暂不评分。</p>
    <p v-else class="notice">持仓或目标权重不完整，暂不评分。</p>
    <footer v-if="draft || preview.hasPendingOrder || (preview.issues.length && !balanced)">
      <span v-if="draft">预览自定义方案后，将按新目标重新诊断。</span>
      <span v-else-if="preview.hasPendingOrder">请等待已有交易单处理完毕，再核对持仓。</span>
      <span v-else-if="preview.issues.length">请先核对下方校验提示，再调整方案。</span>
    </footer>
  </section>
</template>

<style scoped>
.health { border:1px solid #dce5f2; border-radius:12px; padding:16px 20px; margin:16px 0; color:var(--ink); container-type:inline-size }
header, h3, .grade, summary, .rules div { display:flex; align-items:center; gap:8px }
header { flex-wrap:wrap; gap:6px 14px }
h3 { margin:0; font-size:17px }
h3 svg { width:20px; color:var(--blue) }
header span, .grade span, small, summary, .rules, footer { color:var(--muted); font-size:13px }
.summary-grid { display:grid; grid-template-columns:auto 1fr 1.15fr; align-items:center; gap:clamp(20px,3cqw,42px); margin:14px 0 }
.grade { gap:14px }
.grade b { display:block; color:var(--accent); font-size:16px }
.dial { position:relative; width:94px; aspect-ratio:1; display:grid; align-content:center; text-align:center }
.dial svg { position:absolute; inset:0; width:100%; height:100%; fill:none; stroke-width:7; transform:rotate(-90deg) }
.dial strong { font:600 29px/1.15 Arial }
.dial small { font-size:12px }
.dimensions { display:grid; gap:6px }
.dimension { display:grid; grid-template-columns:auto 1fr 60px; align-items:center; gap:10px; font-size:13px }
.dimension b { text-align:right }
.track, .track i { height:6px; border-radius:4px; background:#eaf0f8 }
.track i { display:block; background:var(--blue) }
.dimension:nth-child(even) i { background:#0c9a8b }
.findings { border-left:1px solid var(--line); padding-left:22px; overflow-wrap:anywhere }
p { margin:4px 0 0; color:#435974 }
.notice { margin:14px 0 }
summary { cursor:pointer; width:fit-content; padding:4px 0 }
summary svg { width:13px }
details[open] svg { transform:rotate(180deg) }
.rules { padding:12px 14px; border-radius:8px; background:var(--canvas); margin-top:6px }
.rules div { justify-content:space-between; gap:2px 10px; flex-wrap:wrap }
.rules b { color:var(--ink) }
footer { border-top:1px solid var(--line); margin-top:10px; padding-top:10px }
.advice { margin-left:auto; padding:0; color:var(--blue); font-weight:600 }
.advice:hover { text-decoration:underline }
@container (max-width:780px) {
  .summary-grid { grid-template-columns:auto 1fr; gap:12px 24px }
  .findings { grid-column:1/-1; padding:0; border:0 }
}
@container (max-width:520px) {
  .summary-grid { grid-template-columns:1fr }
  .grade { justify-content:center }
  .dial { width:80px }
  .advice { margin-left:0 }
  summary, .advice { min-height:38px }
}
@media(max-width:560px) { .health { padding:12px } }
</style>
