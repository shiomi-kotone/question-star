import { http } from './http'

/** 填写者此刻看到的状态（不考虑密码），由后端按 DST-04～06 的规则算出。 */
export type DistributionStatus = 'open' | 'paused' | 'not_started' | 'ended' | 'full' | 'not_published'

/** 投放（DST-01～08）。不含密码哈希，只有 hasPassword。时间是 UTC 的 ISO 8601。 */
export interface Distribution {
  id: number
  name: string
  channel: string
  code: string
  /** 作者设置的开关。 */
  state: 'open' | 'paused' | 'closed'
  status: DistributionStatus
  opensAt: string | null
  closesAt: string | null
  maxResponses: number | null
  repeatLimit: 'none' | 'device' | 'account'
  hasPassword: boolean
  /** 当前发布版本是匿名问卷时为 false：不记录设备，不能按设备限制。 */
  deviceLimitAvailable: boolean
  /** 已提交 + 可疑，和回收上限同一口径。 */
  collected: number
  started: number
  createdAt: string
}

/** 只放要改的字段；opensAt、closesAt、maxResponses 传 null 表示清除。 */
export interface DistributionPatch {
  name?: string
  opensAt?: string | null
  closesAt?: string | null
  maxResponses?: number | null
  repeatLimit?: 'none' | 'device'
  password?: string
  clearPassword?: boolean
}

export async function listDistributions(surveyId: string) {
  return (await http.get<Distribution[]>(`/surveys/${surveyId}/distributions`)).data
}

export async function createDistribution(surveyId: string, name: string) {
  return (await http.post<Distribution>(`/surveys/${surveyId}/distributions`, { name })).data
}

export async function updateDistribution(id: number, patch: DistributionPatch) {
  return (await http.patch<Distribution>(`/distributions/${id}`, patch)).data
}

export async function pauseDistribution(id: number) {
  return (await http.post<Distribution>(`/distributions/${id}/pause`)).data
}

export async function resumeDistribution(id: number) {
  return (await http.post<Distribution>(`/distributions/${id}/resume`)).data
}
