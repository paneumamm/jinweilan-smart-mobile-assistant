import axios from 'axios'

export const http = axios.create({ baseURL: '/api', timeout: 6000 })
interface Response<T> { code: number; message: string; data: T }
interface Health { status: 'UP' | 'DOWN'; database: 'UP' | 'DOWN' | 'SKIPPED' }

export async function checkHealth() {
  const { data } = await http.get<Response<Health>>('/health', {
    validateStatus: status => status === 200 || status === 503
  })
  if (![0, 50300].includes(data.code) || !data.data?.database) throw Error('响应异常')
  return data.data
}
