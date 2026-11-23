import type { ResearchReport } from './analysis'
import { http } from './http'

/** 只读分享链接（RPT-05）。token 只在创建时返回一次。 */
export interface CreatedShare {
  id: number
  token: string
  excludeFlagged: boolean
  createdAt: string
}

export interface ShareLink {
  id: number
  excludeFlagged: boolean
  createdAt: string
  revokedAt: string | null
  lastViewedAt: string | null
  views: number
}

export async function createShare(surveyId: number | string, excludeFlagged: boolean) {
  return (await http.post<CreatedShare>(`/surveys/${surveyId}/shares`, { excludeFlagged })).data
}

export async function listShares(surveyId: number | string) {
  return (await http.get<ShareLink[]>(`/surveys/${surveyId}/shares`)).data
}

export async function revokeShare(surveyId: number | string, shareId: number) {
  await http.delete(`/surveys/${surveyId}/shares/${shareId}`)
}

/** 公开读取，不需要登录。 */
export async function getSharedReport(token: string) {
  return (await http.get<ResearchReport & { shared: true }>(`/public/shares/${encodeURIComponent(token)}`)).data
}

export function shareUrl(token: string): string {
  return `${window.location.origin}/share/${token}`
}
