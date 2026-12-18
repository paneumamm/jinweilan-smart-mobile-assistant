import axios from 'axios'
import { ref } from 'vue'

interface Session { token:string; role:'advisor'|'trader'; username:string }
export const session = ref<Session | null>(null)
export interface Leg { source:string|null; target:string; amount:number }
export interface Account {
  id:number; name:string; portfolio_id:number; matches:boolean; preview:Leg[]
  snapshot:{ cash:number; holdings:Record<string,number>; weights:Record<string,number> }
}
export interface Item {
  id:number; order_id:number; source_code:string|null; target_code:string; amount:number
  settlement_id:number|null; outcome:string; reason:string; executed:number; settled_at:string; new_order_id:number|null
}
export interface Workspace {
  accounts:Account[]
  funds:{code:string; name:string; category:string}[]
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
      throw Error(e.response?.data?.message || '连接失败，请刷新核对结果')
    }
    throw e
  }
}

export async function login(username:string,password:string) {
  session.value=await api<Session>('login',{username,password})
}
