import type { CheckReport, Item, SurveyDefinition } from '@/protocol/survey'
import type { RobustnessVerdict } from './analysis'
import type { InterviewReply, InterviewRequest } from './fill'
import { http } from './http'

/** 模型调用比普通接口慢得多，只在这些请求上放宽超时。 */
const AI_TIMEOUT = 180000

export interface AiStatus {
  enabled: boolean
  available: boolean
  model: string
  /** 主模型失败时自动改用的备用模型，没有配置备用时为 null。 */
  fallbackModel: string | null
}

export interface GeneratedDraft {
  definition: SurveyDefinition
  report: CheckReport
  attempts: number
  model: string
}

export interface ReviewIssue {
  itemId: string
  code: string
  type: string
  evidence: string
  suggestion: string
  /** AI-10：可以一键采纳的改写。title 是完整的新题干；options 是完整的新选项文字，空数组表示不改选项。 */
  rewrite?: ReviewRewrite | null
  /** 采纳后写进题目的来源，服务端校验过改写才会给。 */
  origin?: AiDraftOrigin | null
}

export interface ReviewRewrite {
  title: string
  options: string[]
}

/** 用 type 而不是 interface，才能直接写进题目的 origin（Record<string, unknown>）。 */
export type AiDraftOrigin = {
  type: 'ai_draft'
  model: string
  promptVersion: string
  draftHash: string
}

/** AI-26：rq 和 hint 至少给一个。 */
export interface SuggestRequest {
  rq: string | null
  blockId: string | null
  hint: string | null
  count: number
}

export interface SuggestedItem {
  /** 还没有分配 id，插入时由前端分配。 */
  item: Omit<Item, 'id'>
  reason: string
  warnings: string[]
}

export interface ItemSuggestions {
  items: SuggestedItem[]
  /** 没通过编译检查、被服务端去掉的候选数。 */
  dropped: number
  model: string
}

export interface WritingReview {
  issues: ReviewIssue[]
  model: string
}

export interface ClassifySuggestion {
  itemId: string
  code: string
  framework: string
  dimension: string | null
  direction: 'positive' | 'reverse' | null
  confidence: number
  reason: string
  status: 'suggested' | 'unclassified'
  model: string
}

export interface InsightClaim {
  text: string
  evidence: string[]
  status: 'verified' | 'rejected'
  problems: string[]
}

/** 解读证据附带的结论体检摘要（ANA-19）。不适用的条件不列出。 */
export interface RobustnessDigest {
  overall: RobustnessVerdict
  scenarios: Array<{ label: string; verdict: RobustnessVerdict }>
}

export interface InsightResult {
  n: number
  claims: InsightClaim[]
  attempts: number
  model: string
  notice: string
  /** 证据编号 → 体检摘要。旧接口没有这个字段。 */
  robustness?: Record<string, RobustnessDigest>
}

export interface InsightRequest {
  crosstabs: Array<{ row: string; column: string }>
  /** 组间比较（ANA-06、ANA-08），作为解读证据。 */
  comparisons?: Array<{ group: string; outcome: string }>
  /** 相关分析（ANA-13），每一对一条证据，编号 correlation:甲~乙。 */
  correlation?: { variables: string[]; method?: 'auto' | 'pearson' | 'spearman' } | null
  /** 不传时和分析页一样合并可比的版本（MGT-10）。 */
  versionId?: number
  filter?: string
  excludeFlagged?: boolean
}

export const reviewTypeLabels: Record<string, string> = {
  double_barreled: '一题多问',
  leading: '诱导性',
  loaded: '预设立场',
  ambiguous: '表述含糊',
  jargon: '术语难懂',
  incomplete_options: '选项不完整或不互斥',
  other: '其他',
}

/** AI 不能用的原因，能用时返回空字符串。 */
export function aiBlockReason(status: Pick<AiStatus, 'enabled' | 'available'> | null): string {
  if (!status) return ''
  if (!status.enabled) return 'AI 功能已关闭'
  if (!status.available) return '还没有配置模型密钥'
  return ''
}

export async function getAiStatus() {
  return (await http.get<AiStatus>('/ai/status')).data
}

export async function generateDraft(goal: string, kind: string) {
  return (await http.post<GeneratedDraft>('/ai/surveys/generate', { goal, kind }, { timeout: AI_TIMEOUT })).data
}

export async function reviewSurvey(surveyId: number | string) {
  return (await http.post<WritingReview>(`/ai/surveys/${surveyId}/review`, undefined, { timeout: AI_TIMEOUT })).data
}

export async function classifySurvey(surveyId: number | string, framework: string) {
  return (await http.post<ClassifySuggestion[]>(`/ai/surveys/${surveyId}/classify`, { framework }, { timeout: AI_TIMEOUT })).data
}

export async function generateInsights(surveyId: number | string, body: InsightRequest) {
  return (await http.post<InsightResult>(`/ai/surveys/${surveyId}/insights`, body, { timeout: AI_TIMEOUT })).data
}

export async function suggestItems(surveyId: number | string, body: SuggestRequest) {
  return (await http.post<ItemSuggestions>(`/ai/surveys/${surveyId}/suggest-items`, body, { timeout: AI_TIMEOUT })).data
}

/** 预览里试 AI 访谈追问（AI-11）：读草稿，追问不签名。AI 关闭时返回 done，不报错。 */
export async function previewInterview(surveyId: number | string, body: InterviewRequest) {
  return (await http.post<InterviewReply>(`/ai/surveys/${surveyId}/interview-preview`, body, { timeout: AI_TIMEOUT })).data
}
