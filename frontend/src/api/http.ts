import axios, { AxiosError } from 'axios'

/** 后端的统一错误格式，见 docs/接口约定.md。 */
export interface ApiError {
  code: string
  message: string
  details: unknown[]
  traceId?: string
}

export const http = axios.create({
  baseURL: '/api/v1',
  timeout: 15000,
})

/** 会话失效（ACC-01）时调用，由 main.ts 注册：清掉账号并去登录页。登录接口自己的 401 不算。 */
let unauthenticated: (() => void) | null = null

export function onUnauthenticated(handler: () => void) {
  unauthenticated = handler
}

http.interceptors.response.use(
  (response) => response,
  (error: AxiosError<ApiError>) => {
    if (error.response?.data?.code) {
      if (error.response.data.code === 'UNAUTHENTICATED' && error.config?.url !== '/account') unauthenticated?.()
      return Promise.reject(error.response.data)
    }
    const apiError: ApiError =
      error.code === 'ECONNABORTED'
        ? { code: 'TIMEOUT', message: '请求超时了，请稍后再试', details: [] }
        : { code: 'NETWORK_ERROR', message: '无法连接服务器，请确认后端已经启动', details: [] }
    return Promise.reject(apiError)
  },
)
