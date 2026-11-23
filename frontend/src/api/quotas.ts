import { http } from './http'

/** 配额（DST-10）。status：open 还能收，full 已满（启用时会拦人），inactive 已停用。 */
export interface Quota {
  id: number
  name: string
  /** 表达式，例如 {性别} = "女"。 */
  condition: string
  limit: number
  active: boolean
  /** 落进配额的已提交和可疑答卷，和回收上限同一口径。 */
  filled: number
  /** 因这个配额结束作答的人数。 */
  screened: number
  status: 'open' | 'full' | 'inactive'
  variables: string[]
  createdAt: string
}

export type QuotaPatch = Partial<Pick<Quota, 'name' | 'condition' | 'limit' | 'active'>>

export async function listQuotas(surveyId: string) {
  return (await http.get<Quota[]>(`/surveys/${surveyId}/quotas`)).data
}

export async function createQuota(surveyId: string, body: { name: string; condition: string; limit: number }) {
  return (await http.post<Quota>(`/surveys/${surveyId}/quotas`, body)).data
}

export async function updateQuota(id: number, patch: QuotaPatch) {
  return (await http.patch<Quota>(`/quotas/${id}`, patch)).data
}

/** 筛掉过人的配额删不掉（409 QUOTA_IN_USE），只能停用。 */
export async function deleteQuota(id: number) {
  await http.delete(`/quotas/${id}`)
}
