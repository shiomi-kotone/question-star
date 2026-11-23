import { http } from './http'

/** 填写者此刻看到的状态（不考虑密码），由后端按 DST-04～06 的规则算出。 */
export type DistributionStatus = 'open' | 'paused' | 'not_started' | 'ended' | 'full' | 'not_published'

/** 投放（DST-01～08）。不含密码哈希，只有 hasPassword。时间是 UTC 的 ISO 8601。 */
export interface Distribution {
  id: number
  name: string
  /** link 公开链接；roster 名单链接，只接受名单里的个人码（DST-12）。 */
  channel: 'link' | 'roster'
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
  /** 名单链接的名单人数（不含停用的），公开链接为 null。 */
  invited: number | null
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

export async function createDistribution(surveyId: string, name: string, channel: 'link' | 'roster' = 'link') {
  return (await http.post<Distribution>(`/surveys/${surveyId}/distributions`, { name, channel })).data
}

/** 回收概览的同一套口径（MGT-09），每个链接一份。 */
export interface ChannelOverview {
  started: number
  submitted: number
  flagged: number
  declined: number
  screened: number
  dropped: number
  active: number
  invalid: number
  withdrawn: number
  completionRate: number | null
  medianDurationMs: number | null
}

/** 渠道分析（DST-16）：各链接的回收情况和完成率差异的卡方检验。 */
export interface ChannelComparison {
  channels: Array<{
    id: number
    name: string
    roster: boolean
    invited: number | null
    opened: number | null
    overview: ChannelOverview
    /** 名单链接：完成 / 名单人数的百分数。 */
    responseRate: number | null
    /** 进了完成率的卡方检验（有人完成或离开）。 */
    inTest: boolean
    /** 检验口径的完成率：完成 / (完成 + 没完成)，不算填写中和配额已满。 */
    testRate: number | null
  }>
  completion: { chiSquare: number; df: number; pValue: number; significant: boolean; lowExpected: boolean; cramersV: number; n: number } | null
  /** 不做检验的原因。 */
  skipped: string | null
}

export async function compareChannels(surveyId: string) {
  return (await http.get<ChannelComparison>(`/surveys/${surveyId}/distributions/compare`)).data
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
