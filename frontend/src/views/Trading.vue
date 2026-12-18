<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElButton, ElAlert, ElMessageBox } from 'element-plus'
import { api, session, type Workspace, type Item } from '../api/trade'
import PortfolioOverview from './portfolio/PortfolioOverview.vue'

const route = useRoute()
const data = ref<Workspace>()
const busy = ref(false)
const error = ref('')
const note = ref('')
const portfolio = ref(1)
const batchFilter = ref<'all' | 'adjust' | 'balanced' | 'excluded'>('all')
const account = ref(0)
const kind = ref('')
const scenario = ref('SUCCESS')
const substitute = ref<Record<number,string>>({})
const advisor = computed(()=>session.value?.role==='advisor')
const batch = computed(()=>route.path==='/portfolio-rebalance')
const correction = computed(()=>route.path==='/correction')
const planning = computed(()=>batch.value || route.path==='/account-rebalance')
const selected = computed(()=>data.value?.accounts.filter(a=>batch.value?a.portfolio_id===portfolio.value:a.id===account.value) || [])
const visibleAccounts = computed(() => {
  if (!batch.value || batchFilter.value === 'all') return selected.value
  return selected.value.filter(a => {
    if (batchFilter.value === 'excluded') return !a.matches
    if (batchFilter.value === 'balanced') return a.matches && !a.preview.length
    return a.matches && a.preview.length > 0
  })
})
watch(portfolio, () => { batchFilter.value = 'all' })
const orders = computed(()=>data.value?.orders.filter(o=>(!account.value || o.account_id===account.value)
  && (!kind.value || o.kind===kind.value)) || [])
const results = computed(()=>data.value?.items.filter(i=>i.settlement_id && (!correction.value || i.outcome==='FAIL')
  && orders.value.some(o=>o.id===i.order_id)) || [])
const label:Record<string,string> = {OPEN:'建仓',REBALANCE:'调仓',CORRECTION:'差错处理',PENDING:'待处理',
  SUCCESS:'成功',PARTIAL:'部分成功',FAIL:'失败',REJECTED:'已驳回',CREATE:'制单',ACCOUNT:'单户',PORTFOLIO:'组合'}
const money = (value:number)=>value.toLocaleString('zh-CN',{minimumFractionDigits:2,maximumFractionDigits:2})
const fund = (code:string|null)=>data.value?.funds.find(f=>f.code===code)?.name || code || '现金'
const order = (id:number)=>data.value?.orders.find(o=>o.id===id)
const alternatives = (i:Item)=>data.value?.funds.filter(f=>f.category===data.value?.funds.find(t=>t.code===i.target_code)?.category
  && f.code!==i.target_code && f.code!==i.source_code)
const time = (text:string)=>new Date(text).toLocaleString('zh-CN',{hour12:false})
async function refresh() {
  if (!session.value) return
  error.value=''
  busy.value=true
  try {
    data.value=await api<Workspace>('workspace')
    if (!portfolio.value || !data.value.portfolios.some(p=>p.id===portfolio.value)) portfolio.value=data.value.portfolios[0]?.id || 0
    if (route.path==='/account-rebalance' && !account.value) account.value=data.value.accounts[0]?.id || 0
  } catch(e) { error.value=(e as Error).message }
  finally { busy.value=false }
}
watch(()=>route.path,()=>{
  kind.value=''
  batchFilter.value='all'
  account.value=0
  note.value=''
  void refresh()
},{immediate:true})

async function send(path:string,body:object) {
  if (busy.value) return
  busy.value=true
  note.value=''
  error.value=''
  try {
    const result=await api<number[]|number|string>(path,body)
    note.value=typeof result==='string'?'交易单已处理 · '+label[result]:'已生成交易单 #'+[result].flat().join('、#')
    await refresh()
  } catch(e) { error.value=(e as Error).message }
  finally { busy.value=false }
}
function plan() {
  return send('plans',{scope:batch.value?'PORTFOLIO':'ACCOUNT',
    subject:batch.value?portfolio.value:account.value,requestId:crypto.randomUUID()})
}
async function reject(id:number) {
  const answer=await ElMessageBox.prompt('填写驳回原因（最多 200 字）','驳回交易单 #'+id,
    {inputPattern:/^.{1,200}$/,inputErrorMessage:'请填写有效原因',confirmButtonText:'确认驳回',cancelButtonText:'取消'}).catch(()=>null)
  if (answer) await send('orders/'+id+'/decision',{rejection:answer.value})
}
</script>

<template>
  <div class="trading">
    <h1>{{ route.meta.title }}</h1>
    <p>{{ route.meta.desc }} 教学模拟，不会发送真实交易。</p>
    <ElAlert v-if="error" :title="error" type="error" @close="error=''"/>
    <section v-if="!session">请先登录后查看账户和交易信息。<RouterLink to="/login">前往登录 →</RouterLink></section>
    <template v-else-if="data">
      <div class="tools">
        <label v-if="batch">标准组合
          <select v-model="portfolio"><option v-for="p in data.portfolios" :key="p.id" :value="p.id">{{ p.name }}</option></select>
        </label>
        <label v-else>财富账户
          <select v-model="account"><option v-if="!planning" :value="0">全部账户</option>
            <option v-for="a in data.accounts" :key="a.id" :value="a.id">{{ a.id }} · {{ a.name }}</option>
          </select>
        </label>
        <label v-if="!planning && !correction">类型
          <select v-model="kind"><option value="">全部</option>
            <option v-for="k in ['OPEN','REBALANCE','CORRECTION']" :key="k" :value="k">{{ label[k] }}</option>
          </select>
        </label>
        <label v-if="!advisor && route.path==='/trade-order'">模拟结果
          <select v-model="scenario"><option value="SUCCESS">全部成功</option><option value="FAIL">全部失败</option>
            <option value="PARTIAL">首笔成功，其余失败</option><option value="TIMEOUT">提交超时</option></select>
        </label>
        <ElButton :loading="busy" @click="note='';refresh()">刷新</ElButton>
        <ElButton v-if="planning && advisor" type="primary" :disabled="busy || !selected.some(a=>(!batch||a.matches)&&a.preview.length)" @click="plan">
          生成{{ batch?'组合':'单户' }}计划并制单
        </ElButton>
      </div>
      <ElAlert v-if="note" :title="note" type="success" @close="note=''"/>
      <template v-if="planning">
        <p v-if="batch">仅处理持有基金集合与标准组合相同的账户。金额按最新快照计算，单位为元。筛选仅影响账户列表，制单仍处理整个所选组合。</p>
        <PortfolioOverview v-if="batch" v-model="batchFilter" :accounts="selected" :funds="data.funds"/>
        <section v-if="!visibleAccounts.length">当前筛选下暂无账户。</section>
        <section v-for="a in visibleAccounts" :key="a.id">
          <h3>{{ a.id }} · {{ a.name }}　<small>{{ batch && !a.matches?'不匹配 · 已排除':a.preview.length?'待调整':'已达标' }}</small></h3>
          <div>现金 {{ money(a.snapshot.cash) }} 元　·　目标配置
            <span v-for="(weight,code) in a.snapshot.weights" :key="code">　{{ fund(code) }} {{ weight.toLocaleString('zh-CN',{style:'percent',maximumFractionDigits:6}) }}</span>
          </div>
          <div>实际持仓 <span v-for="(value,code) in a.snapshot.holdings" :key="code">　{{ fund(code) }} {{ money(value) }}</span></div>
          <div v-if="!batch || a.matches" class="legs">
            <span v-for="(leg,index) in a.preview" :key="index">{{ fund(leg.source) }} → {{ fund(leg.target) }}　¥ {{ money(leg.amount) }}</span>
          </div>
        </section>
      </template>
      <template v-else-if="route.path==='/trade-order'">
        <section v-if="!orders.length">当前筛选下暂无交易单。</section>
        <section v-for="o in orders" :key="o.id">
          <h3>#{{ o.id }} · {{ label[o.scope] }}{{ label[o.kind] }}　<small>{{ label[o.status] }}</small></h3>
          账户 {{ o.account_id }}　·　{{ time(o.created_at) }}　{{ o.rejection }}
          <div class="legs"><span v-for="i in data.items.filter(i=>i.order_id===o.id).reverse()" :key="i.id">#{{ i.id }}　{{ fund(i.source_code) }} → {{ fund(i.target_code) }}　¥ {{ money(i.amount) }}</span></div>
          <div v-if="!advisor && o.status==='PENDING'">
            <ElButton type="primary" :disabled="busy" @click="send('orders/'+o.id+'/decision',{scenario})">模拟下单</ElButton>
            <ElButton :disabled="busy" @click="reject(o.id)">驳回</ElButton>
          </div>
          <details><summary>操作记录</summary><div v-for="l in data.logs.filter(l=>l.order_id===o.id)" :key="l.id">{{ time(l.created_at) }} · {{ l.actor }} · {{ label[l.action] }}</div></details>
        </section>
      </template>
      <template v-else>
        <section v-if="!results.length">{{ correction?'暂无失败交割单':'暂无交割结果' }}</section>
        <section v-for="i in results" :key="i.id">
          <h3>交割 #{{ i.settlement_id }}　<small>{{ label[i.outcome] }}</small></h3>
          账户 {{ order(i.order_id)?.account_id }} · 交易单 #{{ i.order_id }} · {{ time(i.settled_at) }}
          <div class="legs">{{ fund(i.source_code) }} → {{ fund(i.target_code) }}　指令 ¥ {{ money(i.amount) }}　成交 ¥ {{ money(i.executed) }}</div>
          <div>{{ i.reason }}</div>
          <strong v-if="i.new_order_id">重发交易单 #{{ i.new_order_id }} · {{ label[order(i.new_order_id)?.status || ''] }}</strong>
          <div v-else-if="correction && advisor" class="tools">
            <select v-model="substitute[i.id]" aria-label="替代基金"><option :value="undefined" disabled>选择同类基金</option>
              <option v-for="f in alternatives(i)" :key="f.code" :value="f.code">{{ f.name }} · {{ f.category }}</option>
            </select>
            <ElButton :disabled="busy || !substitute[i.id]" type="primary" @click="send('corrections',{settlement:i.settlement_id,target:substitute[i.id]})">替换并重发</ElButton>
          </div>
        </section>
      </template>
    </template>
    <ElButton v-else :loading="busy" @click="refresh">重新加载</ElButton>
  </div>
</template>
