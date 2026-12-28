<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElButton, ElAlert, ElMessageBox } from 'element-plus'
import { api, session, type Workspace, type Item } from '../api/trade'
import ManualRebalance from './portfolio/ManualRebalance.vue'
import PortfolioCatalog from './portfolio/PortfolioCatalog.vue'
import PortfolioOverview from './portfolio/PortfolioOverview.vue'
import { Refresh } from '@element-plus/icons-vue'
import DemoResetButton from '../components/DemoResetButton.vue'

const route = useRoute()
const data = ref<Workspace>()
const busy = ref(false)
const resetting = ref(false)
const error = ref('')
const note = ref('')
const portfolio = computed(() => data.value?.portfolios.find(p => String(p.id) === route.query.portfolio))
const editing = ref(false)
const pending = computed(() => {
  const ids = new Set(data.value?.orders.filter(o => o.status === 'PENDING').map(o => o.account_id))
  return selected.value.filter(a => ids.has(a.id)).map(a => a.id)
})
async function created(ids: number[]) {
  editing.value = false
  batchFilter.value = 'all'
  note.value = '标准配置已更新，已生成交易单 #' + ids.join('、#')
  await refresh()
}
const batchFilter = ref<'all' | 'adjust' | 'balanced' | 'excluded'>('all')
const account = ref(0)
const kind = ref('')
const scenario = ref('SUCCESS')
const substitute = ref<Record<number,string>>({})
const advisor = computed(()=>session.value?.role==='advisor')
const batch = computed(()=>route.path==='/portfolio-rebalance')
const correction = computed(()=>route.path==='/correction')
const planning = computed(()=>batch.value || route.path==='/account-rebalance')
const selected = computed(()=>data.value?.accounts.filter(a=>batch.value?a.portfolio_id===portfolio.value?.id:a.id===account.value) || [])
const visibleAccounts = computed(() => {
  if (!batch.value || batchFilter.value === 'all') return selected.value
  return selected.value.filter(a => {
    if (batchFilter.value === 'excluded') return !a.matches
    if (batchFilter.value === 'balanced') return a.matches && !a.preview.length
    return a.matches && a.preview.length > 0
  })
})
watch(() => route.fullPath, () => {
  editing.value = false
  batchFilter.value = 'all'
  note.value = ''
  error.value = ''
})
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
function afterReset(message: string) {
  note.value = message
  data.value = undefined
  void refresh()
}

async function refresh() {
  if (!session.value) return
  error.value=''
  busy.value=true
  try {
    data.value=await api<Workspace>('workspace')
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
const date=ref('')
const itemsFor=(id:number)=>data.value?.items.filter(i=>i.order_id===id).reverse() || []
const eligible=computed(()=>selected.value.filter(a=>(!batch.value||a.matches)&&a.preview.length))
const dated=computed(()=>results.value.filter(i=>!date.value || new Date(i.settled_at).toLocaleDateString('sv-SE')===date.value))
watch(()=>route.path,()=>{date.value='';scenario.value='SUCCESS'})
async function plan() {
  const scope = batch.value ? 'PORTFOLIO' : 'ACCOUNT'
  const subject = batch.value ? portfolio.value?.id : account.value
  if (!subject || !eligible.value.length || busy.value) return
  const location = route.fullPath
  const ids=eligible.value.map(a=>a.id).join('、')
  const ok=await ElMessageBox.confirm('将为账户 '+ids+' 生成交易单。'+(batch.value?'列表筛选不改变制单范围。':''),'确认调仓范围',
    {confirmButtonText:'确认制单',cancelButtonText:'取消'}).catch(()=>false)
  if (!ok || route.fullPath !== location) return
  return send('plans', { scope, subject, requestId: crypto.randomUUID() })
}
async function reject(id:number) {
  const answer=await ElMessageBox.prompt('填写驳回原因（最多 200 字）','驳回交易单 #'+id,
    {inputPattern:/^.{1,200}$/,inputErrorMessage:'请填写有效原因',confirmButtonText:'确认驳回',cancelButtonText:'取消'}).catch(()=>null)
  if (answer) await send('orders/'+id+'/decision',{rejection:answer.value})
}
</script>
<template>
  <div class="trading" :inert="resetting">
    <div class="bar">
      <h2>{{ route.meta.title }}</h2>
      <span class="muted">{{ advisor?'投顾':'交易员' }}视图</span>
      <button v-if="!editing" @click="note='';refresh()" :disabled="busy || resetting"><Refresh aria-hidden="true"/>刷新</button>
      <DemoResetButton v-if="batch && !editing" v-model="resetting" :workspace="data" :disabled="busy"
                       @reset="afterReset" @error="error = $event; note = ''"/>
    </div>
    <ElAlert v-if="error" :title="error" type="error" @close="error=''"/>
    <ElAlert v-if="note" :title="note" type="success" @close="note=''">
      <RouterLink v-if="batch && advisor && portfolio && data?.orders.length" to="/trade-order">查看交易单</RouterLink>
    </ElAlert>
    <PortfolioCatalog v-if="data && batch && !portfolio" :data="data" @imported="refresh"/>
    <ManualRebalance :key="route.fullPath + JSON.stringify(selected[0]?.snapshot.weights)" v-else-if="data && batch && portfolio && advisor && editing && selected[0]"
      :portfolio="portfolio.id" :name="portfolio.name" :original="selected[0].snapshot.weights"
      :funds="data.funds" :pending="pending" :refreshing="busy" @refresh="refresh" @close="editing = false" @created="created"/>
    <template v-else-if="data">
      <div class="tools">
        <template v-if="batch">
          <RouterLink to="/portfolio-rebalance">← 返回组合列表</RouterLink>
          <strong>{{ portfolio?.name }}</strong>
        </template>
        <label v-else>财富账户
          <select v-model="account"><option v-if="!planning" :value="0">全部账户</option>
            <option v-for="a in data.accounts" :key="a.id" :value="a.id">{{a.id}} · {{a.name}}</option>
          </select>
        </label>
        <label v-if="!planning&&!correction">交易类型
          <select v-model="kind"><option value="">全部</option>
            <option v-for="k in ['OPEN','REBALANCE','CORRECTION']" :key="k" :value="k">{{label[k]}}</option>
          </select>
        </label>
        <label v-if="route.path==='/settlement'||correction">交割日期 <input type="date" v-model="date"></label>
        <label v-if="!advisor && route.path==='/trade-order'">模拟结果
          <select v-model="scenario"><option value="SUCCESS">全部成功</option><option value="FAIL">全部失败</option>
            <option value="PARTIAL">首笔成功，其余失败</option><option value="TIMEOUT">提交超时</option></select>
        </label>
        <div v-if="planning && advisor" class="action-group">
          <ElButton v-if="batch" type="primary" :disabled="busy || !selected.length"
            @click="editing = true; note = ''; error = ''">手动调仓</ElButton>
          <ElButton :type="batch ? 'default' : 'primary'"
            :disabled="busy || !eligible.length || (batch && !!pending.length)" @click="plan">
            生成{{batch?'组合':'单户'}}计划并制单（{{eligible.length}} 户）
          </ElButton>
        </div>
        <button v-if="!planning" @click="date='';account=0;kind=''">重置筛选</button>
      </div>
      <template v-if="planning">
        <ElAlert v-if="batch && pending.length" type="warning" :closable="false"
          :title="'账户 ' + pending.join('、') + ' 有待处理交易单，请处理后刷新。'">
          <RouterLink :to="{ path: '/trade-order', query: { status: 'PENDING' } }">查看待处理交易单</RouterLink>
        </ElAlert>
        <PortfolioOverview v-if="batch" v-model="batchFilter" :accounts="selected" :funds="data.funds"/>
        <template v-else-if="selected[0]">
          <h2>账户持仓与目标配置</h2>
          <p>可用现金　¥ {{money(selected[0].snapshot.cash)}}</p>
          <div class="scroll"><table>
            <thead><tr><th>基金代码</th><th>基金名称</th><th>基金类型</th><th>持仓金额（元）</th><th>目标权重</th></tr></thead>
            <tbody><tr v-for="f in data.funds.filter(f=>selected[0].snapshot.weights[f.code] || selected[0].snapshot.holdings[f.code])" :key="f.code">
              <td>{{f.code}}</td><td>{{f.name}}</td><td>{{f.category}}</td><td>{{money(selected[0].snapshot.holdings[f.code]||0)}}</td>
              <td>{{(selected[0].snapshot.weights[f.code]||0).toLocaleString('zh-CN',{style:'percent',maximumFractionDigits:6})}}</td>
            </tr></tbody>
          </table></div>
        </template>
        <h2>调仓明细预览</h2>
        <p class="muted">预计调入份额按每笔调整金额除以调入基金的参考净值计算。</p>
        <div class="scroll"><table class="record-table">
          <thead><tr><th>财富账号</th><th>账户名称</th><th>实际持仓（元）</th><th>拟调出 → 拟调入</th><th>调整金额（元）</th><th>调入净值（元）</th><th>预计调入份额</th><th>账户状态</th></tr></thead>
          <tbody>
            <tr v-for="a in visibleAccounts" :key="a.id">
              <td data-label="财富账号">{{a.id}}</td><td data-label="账户名称">{{a.name}}</td>
              <td data-label="实际持仓（元）"><div v-for="(v,k) in a.snapshot.holdings" :key="k">{{fund(k)}}　{{money(v)}}</div><div v-if="a.snapshot.cash">现金　{{money(a.snapshot.cash)}}</div></td>
              <template v-if="a.preview.length&&(!batch||a.matches)">
                <td data-label="拟调出 → 拟调入"><div v-for="(l,i) in a.preview" :key="i">{{fund(l.source)}} → {{fund(l.target)}}</div></td>
                <td data-label="调整金额（元）"><div v-for="(l,i) in a.preview" :key="i">{{money(l.amount)}}</div></td>
                <td data-label="调入净值（元）"><div v-for="(l,i) in a.preview" :key="i">{{ l.referenceNetValue?.toFixed(4) ?? '—' }}</div></td>
                <td data-label="预计调入份额"><div v-for="(l,i) in a.preview" :key="i">{{ l.quantity?.toFixed(4) ?? '—' }}</div></td>
              </template>
              <template v-else>
                <td data-label="拟调出 → 拟调入">—</td><td data-label="调整金额（元）">—</td>
                <td data-label="调入净值（元）">—</td><td data-label="预计调入份额">—</td>
              </template>
              <td data-label="账户状态"><span class="tag" :class="batch&&!a.matches ? 'neutral' : a.preview.length ? 'status-pending' : 'status-success'">{{batch&&!a.matches?'不匹配 · 已排除':a.preview.length?'待调整':'已达标'}}</span>
                <div v-if="batch && pending.includes(a.id)" class="muted"><RouterLink :to="{ path: '/trade-order', query: { status: 'PENDING', accountId: a.id } }">有待处理交易单</RouterLink></div>
              </td>
            </tr>
          </tbody>
        </table></div>
        <p v-if="!visibleAccounts.length" class="empty">当前筛选下暂无账户。</p>
      </template>
      <template v-else-if="route.path==='/trade-order'">
        <div class="scroll"><table>
          <thead><tr><th>交易单号</th><th>财富账号</th><th>交易类型</th><th>基金转换明细（元）</th><th>下发时间</th><th>执行状态</th><th>操作</th></tr></thead>
          <tbody><tr v-for="o in orders" :key="o.id">
            <td>{{o.id}}</td><td>{{o.account_id}}</td><td>{{label[o.scope]}}{{label[o.kind]}}</td>
            <td><div v-for="i in itemsFor(o.id)" :key="i.id">{{fund(i.source_code)}} → {{fund(i.target_code)}}　{{money(i.amount)}}</div></td>
            <td>{{time(o.created_at)}}</td><td>{{label[o.status]}}<div class="reason">{{o.rejection}}</div></td>
            <td><template v-if="!advisor&&o.status==='PENDING'">
              <button :disabled="busy" @click="send('orders/'+o.id+'/decision',{scenario})">一键下单</button>
              <button :disabled="busy" @click="reject(o.id)">驳回</button>
            </template>
            <details><summary>操作记录</summary><div v-for="l in data.logs.filter(l=>l.order_id===o.id)" :key="l.id">{{time(l.created_at)}} · {{l.actor}} · {{label[l.action]}}</div></details></td>
          </tr></tbody>
        </table></div>
        <p v-if="!orders.length" class="empty">当前筛选下暂无交易单。</p>
      </template>
      <template v-else>
        <h2>{{correction?'失败交割与替换指令':'逐笔交割明细'}}</h2>
        <div class="scroll"><table>
          <thead><tr><th>交割单号</th><th>财富账号</th><th>交易单号</th><th>调出 → 调入</th><th>指令金额</th><th>成交金额</th><th>交割时间</th><th>结果 / 原因</th><th v-if="correction">同类替换 / 重发结果</th></tr></thead>
          <tbody><tr v-for="i in dated" :key="i.id">
            <td>{{i.settlement_id}}</td><td>{{order(i.order_id)?.account_id}}</td><td>{{i.order_id}}</td>
            <td>{{fund(i.source_code)}} → {{fund(i.target_code)}}</td><td>{{money(i.amount)}}</td><td>{{money(i.executed)}}</td>
            <td>{{time(i.settled_at)}}</td><td>{{label[i.outcome]}}<div class="reason">{{i.reason}}</div></td>
            <td v-if="correction">
              <span v-if="i.new_order_id">重发交易单 #{{i.new_order_id}} · {{label[order(i.new_order_id)?.status||'']}}</span>
              <template v-else-if="advisor">
                <select v-model="substitute[i.id]" aria-label="替代基金"><option :value="undefined" disabled>选择同类基金</option>
                  <option v-for="f in alternatives(i)" :key="f.code" :value="f.code">{{f.name}} · {{f.category}}</option>
                </select>
                <button :disabled="busy||!substitute[i.id]" @click="send('corrections',{settlement:i.settlement_id,target:substitute[i.id]})">替换并重发</button>
              </template><span v-else>待投顾处理</span>
            </td>
          </tr></tbody>
        </table></div>
        <p v-if="!dated.length" class="empty">{{correction?'暂无失败交割单':'暂无交割结果'}}</p>
      </template>
    </template>
    <p v-else-if="busy" class="empty" role="status">正在加载组合和账户数据…</p>
    <p v-else class="empty">数据暂不可用 <button @click="refresh">重新加载</button></p>
  </div>
</template>
