import axios from 'axios'
import { ref } from 'vue'

interface Session { token:string; role:'advisor'|'trader'; username:string }
export const session = ref<Session | null>(null)
export type ApiErrorKind = 'http' | 'timeout' | 'network'
export class ApiError extends Error {
  status?: number
  code?: number
  kind: ApiErrorKind
  constructor(message:string, status?:number, code?:number, kind:ApiErrorKind = 'http') {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.kind = kind
  }
}
export interface Leg {
  source:string|null
  target:string
  amount:number
  referenceNetValue?:number|null
  quantity?:number|null
}
export interface FundQuote {
  code: string
  name: string
  category: string
  net_value?: number | null
  net_value_date?: string | null
  navHistory?: { date: string; value: number }[]
  dailyChangePct?: number | null
  risk_level?: string
  status?: string
  subscription_status?: string
  redemption_status?: string
}
export interface Account {
  id:number; name:string; portfolio_id:number; matches:boolean; preview:Leg[]
  snapshot:{ cash:number; holdings:Record<string,number>; weights:Record<string,number> }
}
export interface Item {
  id:number; order_id:number; source_code:string|null; target_code:string; amount:number
  settlement_id:number|null; outcome:string; reason:string; executed:number; settled_at:string; new_order_id:number|null
}
export interface Workspace {
  demoResetAvailable: boolean
  accounts:Account[]
  funds:FundQuote[]
  portfolios:{id:number; name:string}[]
  orders:{id:number; account_id:number; kind:string; scope:string; status:string; rejection:string; created_at:string}[]
  items:Item[]
  logs:{id:number; order_id:number; action:string; actor:string; created_at:string}[]
}

export async function api<T>(path:string, body?:unknown):Promise<T> {
  try {
    const { data } = await axios.request({
      url:'/api/'+path, method:body?'POST':'GET', data:body, timeout:10000,
      headers:session.value ? { Authorization:'Bearer '+session.value.token } : {}
    })
    return data.data
  } catch (e) {
    if (axios.isAxiosError(e)) {
      if (e.response?.status===401) session.value=null
      if (!e.response) {
        const timeout = e.code === 'ECONNABORTED' || e.code === 'ETIMEDOUT'
        throw new ApiError(timeout ? '请求超时，结果未知，请先核对当前交易单' : '网络异常，结果未知，请先核对当前交易单',
          undefined, undefined, timeout ? 'timeout' : 'network')
      }
      throw new ApiError(e.response.data?.message || '请求失败，请刷新核对结果', e.response.status, e.response.data?.code, 'http')
    }
    throw e
  }
}

export async function login(username:string,password:string) {
  session.value=await api<Session>('login',{username,password})
}
