import { session } from '../api/trade'
import { createRouter, createWebHistory } from 'vue-router'
import { Switch, Wallet, Tickets, DocumentChecked, RefreshLeft } from '@element-plus/icons-vue'

export const entries = [
  { path: '/portfolio-rebalance', title: '组合调仓', desc: '按标准组合调整策略，为符合条件的账户生成计划和指令。', icon: Switch },
  { path: '/account-rebalance', title: '账户调仓', desc: '对比指定账户的实际持仓和目标配置，单独制定计划。', icon: Wallet },
  { path: '/trade-order', title: '交易单管理', desc: '查看建仓、调仓和差错处理指令，供交易员下单或驳回。', icon: Tickets },
  { path: '/settlement', title: '交割单管理', desc: '按财富账户查询逐笔执行结果，关联原始指令。', icon: DocumentChecked },
  { path: '/correction', title: '差错处理', desc: '从失败交割单发起同类基金替换并追踪重发结果。', icon: RefreshLeft },
]

const router = createRouter({
  history: createWebHistory(),
  scrollBehavior(to, from, savedPosition) {
    if (savedPosition) return savedPosition
    if (to.path !== from.path || to.query.portfolio !== from.query.portfolio) return { top: 0 }
  },
  routes: [
    { path: '/', component: () => import('../views/dashboard/Home.vue'), meta: { title: '工作台' } },
    { path: '/trade-order', meta: { title: '交易单管理', desc: '分页查询交易单并进入详情，查看来源、状态与基金明细。' },
      component: () => import('../views/trade-order/TradeOrderList.vue') },
    { path: '/trade-order/:id(\\d+)', meta: { title: '交易单详情' },
      component: () => import('../views/trade-order/TradeOrderDetail.vue') },
    { path: '/account-rebalance', meta: { title: '账户调仓', desc: '对比指定账户的实际持仓和目标配置，单独制定计划。' },
      component: () => import('../views/account/AccountRebalance.vue') },
    ...entries.filter(entry => entry.path !== '/trade-order' && entry.path !== '/account-rebalance').map(({ path, title, desc }) => ({
      path, meta: { title, desc },
      component: path === '/settlement'
        ? () => import('../views/Settlement.vue')
        : path === '/correction'
          ? () => import('../views/Correction.vue')
          : () => import('../views/Trading.vue')
    })),
    { path: '/login/:role(advisor|trader)', redirect: '/login' },
    { path: '/login', component: () => import('../views/auth/Login.vue'), meta: { title: '登录' } },
    { path: '/:pathMatch(.*)*', redirect: '/' }
  ]
})

router.beforeEach(to => {
  if (to.path === '/login') return session.value ? '/' : true
  return session.value ? true : '/login'
})
export default router
