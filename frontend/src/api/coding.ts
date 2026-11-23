import { http } from './http'

/** 开放题编码（RSP-07、AI-15）。手动编码不依赖 AI；AI 只给建议，研究者复核后才算数。 */

/** 一个编码的频数：只数研究者复核过的回答，percent 是占已复核回答的百分比。 */
export interface CodeCount {
  codeId: number
  label: string
  count: number
  percent: number | null
}

export interface CodableItem {
  code: string
  title: string
  type: string
  answered: number
  reviewed: number
  /** 按频数从高到低。 */
  codes: CodeCount[]
  /** 复核过但没归入任何编码的条数。 */
  uncoded: number
}

export interface CodingCode {
  id: number
  label: string
  description: string | null
  /** human 研究者添加，ai 采纳的 AI 建议。 */
  source: 'human' | 'ai'
  /** 研究者和 AI 各给了多少条回答打上这个编码。 */
  human: number
  ai: number
}

export interface CodingAnswer {
  responseId: number
  text: string
  human: number[]
  ai: number[]
  reviewed: boolean
  aiCoded: boolean
}

export interface CodeAgreement {
  codeId: number
  both: number
  aiOnly: number
  humanOnly: number
  neither: number
  kappa: number | null
}

export interface CodingAgreement {
  /** 两边都看过的回答数。 */
  answers: number
  codes: CodeAgreement[]
  kappa: number | null
  /** 观察一致率，百分比。 */
  percent: number | null
}

export interface CodingView {
  code: string
  title: string
  total: number
  reviewed: number
  aiCoded: number
  codebook: CodingCode[]
  answers: CodingAnswer[]
  page: number
  size: number
  agreement: CodingAgreement
}

export async function listCodableItems(surveyId: number | string) {
  return (await http.get<CodableItem[]>(`/surveys/${surveyId}/coding`)).data
}

export async function getCoding(surveyId: number | string, item: string, page = 1, size = 20) {
  return (await http.get<CodingView>(`/surveys/${surveyId}/coding/${encodeURIComponent(item)}`, { params: { page, size } })).data
}

export async function addCode(surveyId: number | string, item: string, body: { label: string; description?: string; source?: 'human' | 'ai' }) {
  return (await http.post<CodingCode>(`/surveys/${surveyId}/coding/${encodeURIComponent(item)}/codes`, body)).data
}

export async function deleteCode(surveyId: number | string, codeId: number) {
  await http.delete(`/surveys/${surveyId}/coding/codes/${codeId}`)
}

export async function saveAnswerCodes(surveyId: number | string, item: string, responseId: number, codeIds: number[]) {
  await http.put(`/surveys/${surveyId}/coding/${encodeURIComponent(item)}/answers/${responseId}`, { codeIds })
}

export interface CodebookSuggestion {
  themes: Array<{ label: string; description: string }>
  model: string
}

export interface CodingRun {
  sent: number
  coded: number
  remaining: number
  model: string | null
}

/** AI 调用比普通接口慢。 */
const AI_TIMEOUT = 180000

export async function suggestCodebook(surveyId: number | string, item: string) {
  return (await http.post<CodebookSuggestion>(`/ai/surveys/${surveyId}/coding/${encodeURIComponent(item)}/codebook`, null, { timeout: AI_TIMEOUT })).data
}

export async function suggestCodes(surveyId: number | string, item: string) {
  return (await http.post<CodingRun>(`/ai/surveys/${surveyId}/coding/${encodeURIComponent(item)}/suggest`, null, { timeout: AI_TIMEOUT })).data
}
