import type { Compiled, Value } from '@/engine/types'
import type { SurveyDefinition } from '@/protocol/survey'
import { http } from './http'

/** 问卷本身的状态优先，其次是投放（DST-04～07）：暂停、未开始、已截止、已满，然后是名单链接的个人码（DST-12），最后要密码。 */
export type FormStatus =
  | 'open'
  | 'paused'
  | 'ended'
  | 'not_published'
  | 'not_started'
  | 'full'
  | 'invite_required'
  | 'invite_used'
  | 'password_required'

/** 配额检查点（DST-10）：页上有 codes 里的题时翻页前问一次；everyPage 为真时每页都问。 */
export interface QuotaCheckpoint {
  codes: string[]
  everyPage: boolean
}

/** 访问密码通过后的通行令牌放在这个请求头里，不进 URL。 */
export const PASS_HEADER = 'X-Pass-Token'

export interface PublicForm {
  status: FormStatus
  title: string
  versionId: number | null
  definition: SurveyDefinition | null
  compiled: Compiled | null
  /** 投放的起止时间（UTC），没设时为空。 */
  opensAt: string | null
  closesAt: string | null
  /** AI 访谈追问可用（全局开启、模型可用、问卷没关 AI）。为 false 时访谈题就是普通多行文本题（AI-11）。 */
  interviewEnabled?: boolean
  /** 有启用的配额时才有。 */
  quota?: QuotaCheckpoint | null
  /** 名单链接（DST-12）：anonymous 名单只记是否填完，linked 答卷和名单对应；公开链接为空。 */
  roster?: 'anonymous' | 'linked' | null
}

/** AI 访谈题的当前对话（AI-11）。turns 里带着服务端发出追问时的签名。 */
export interface InterviewRequest {
  itemId: string
  text: string
  turns: Array<{ question: string; answer: string; model: string; promptVersion: string; sig?: string | null }>
}

/** done 为真或 followUp 为空时不再追问；turn 是这次发出的追问，预览里 sig 为空。 */
export interface InterviewReply {
  followUp: string | null
  done: boolean
  turn?: { question: string; model: string; promptVersion: string; sig: string | null } | null
}

/** 模型最慢要等服务端的总时限（wenqu.ai.interview-timeout-seconds，默认 40 秒），这里多留一点。 */
export const INTERVIEW_TIMEOUT = 50000

export interface FillSession {
  sessionId: string
  assignments: Record<string, Value>
  answers: Record<string, Value>
  state: string
  /** 服务端定下的隐藏字段（链接参数、名单列、链接名称），填写端按它走流程。 */
  hidden?: Record<string, Value>
  /** 答卷绑定的版本，和页面手上的问卷不同时要按会话重新取。 */
  versionId: number
}

export interface SubmitResult {
  ending: string
  state: string
  /** 这次新发的回执码，只返回这一次。 */
  receipt: string | null
  /** 这份答卷有回执码；receipt 为空时用本机保存的码显示。 */
  receiptIssued: boolean
  /** 结果页（PKG-06），只有测评之类打开了结果反馈的问卷才有。 */
  result?: AssessmentResult | null
  /** 回声（FIL-16），开启了才有。 */
  echo?: Echo | null
  /** 名额已满（DST-10），这次作答没有收下。 */
  screened?: boolean
}

/** 回声：同辈的汇总。waiting 表示答卷还不够门槛，只有 n 和 threshold。 */
export interface Echo {
  status: 'ready' | 'waiting'
  n: number
  threshold: number
  items: EchoItem[]
  notes: string[]
}

export interface EchoItem {
  code: string
  title: string
  type: string
  answered: number
  /** 多选：各项比例的分母是作答人数，加起来可以超过 100%。 */
  multiple: boolean
  options: Array<{ value: string; label: string; count: number | null; percent: number | null; suppressed: boolean; mine: boolean }>
}

/** 服务端按答卷算出的结果页。每个数字都带着来源：表达式里的引用，或量表每道题的计分。 */
export interface AssessmentResult {
  scores: ResultScore[]
  scales: ResultScale[]
  notes: string[]
}

export interface ResultScore {
  name: string
  label: string
  /** 有题没答、算不出时为空。 */
  value: number | null
  /** 编译器推不出范围时为空。 */
  min: number | null
  max: number | null
  expr: string
  terms: Array<{ name: string; label: string; value: Value | null }>
}

export interface ResultScale {
  scaleId: string
  name: string
  abbreviation: string | null
  scores: ResultScaleScore[]
}

export interface ResultScaleScore {
  id: string
  label: string
  status: 'ok' | 'insufficient'
  value: number | null
  min: number
  max: number
  midpoint: number
  relativeToMidpoint: 'above' | 'below' | 'equal' | null
  /** 只在量表带常模时有值。 */
  percentile: number | null
  population: string | null
  answered: number
  total: number
  items: Array<{ code: string | null; title: string; answer: number | null; answerLabel: string | null; score: number | null; reverse: boolean }>
}

export interface ReceiptLookup {
  surveyTitle: string
  status: 'in_progress' | 'received' | 'withdrawn' | 'closed'
  submittedAt: string | null
  canResume: boolean
  formCode: string | null
  canWithdraw: boolean
  withdrawDeadline: string | null
  /** 测评的结果页，凭回执码可以再看；撤回后没有。 */
  result?: AssessmentResult | null
  /** 回声，凭回执码回来时按最新的答卷重新算。 */
  echo?: Echo | null
}

function passHeaders(pass?: string | null) {
  return pass ? { [PASS_HEADER]: pass } : {}
}

/** 设了密码的链接，没带有效令牌时只返回标题，status 为 password_required。 */
/** session 是本机已有的会话：还在作答中时按续答的规则判断，不再看上限、个人码和密码。 */
export async function getForm(code: string, pass?: string | null, invite?: string | null, session?: string | null) {
  const params: Record<string, string> = {}
  if (invite) params.invite = invite
  if (session) params.session = session
  return (await http.get<PublicForm>(`/public/f/${code}`, { headers: passHeaders(pass), params })).data
}

/** DST-07：密码正确时返回短期通行令牌；错误时是 401 PASSWORD_WRONG，错太多次是 429 RATE_LIMITED。 */
export async function verifyPassword(code: string, password: string) {
  return (await http.post<{ token: string; expiresAt: string }>(`/public/f/${code}/verify`, { password })).data
}

/** clientToken 由前端生成并保存，同一个 token 再次请求时返回原来的会话，用于断点续答。 */
export async function startSession(
  code: string,
  clientToken: string,
  hidden: Record<string, Value>,
  deviceId?: string,
  pass?: string | null,
  invite?: string | null,
) {
  return (await http.post<FillSession>(`/public/f/${code}/sessions`, { clientToken, hidden, deviceId, invite: invite ?? undefined }, { headers: passHeaders(pass) }))
    .data
}

/** 配额（DST-10）：翻过有配额题的页之前问一次；screened 为真时这次作答已经结束。answers 只用来判断，不保存。 */
export async function checkQuota(sessionId: string, answers: Record<string, Value>) {
  return (await http.post<{ screened: boolean; message: string | null }>(`/public/sessions/${sessionId}/quota`, { answers })).data
}

export async function autosaveSession(sessionId: string, answers: Record<string, Value>) {
  await http.put(`/public/sessions/${sessionId}`, { answers })
}

/** 走到随机分组时请服务端分配（LOG-15），返回这份答卷的全部分配结果。answers 只用来判断走到了哪里，不保存。 */
export async function assignSession(sessionId: string, answers: Record<string, Value>) {
  return (await http.post<{ assignments: Record<string, Value> }>(`/public/sessions/${sessionId}/assign`, { answers })).data.assignments
}

export async function submitSession(
  sessionId: string,
  body: { answers: Record<string, Value>; path: string[]; durationMs: number; humanCheck?: { challenge: string; nonce: string } },
) {
  return (await http.post<SubmitResult>(`/public/sessions/${sessionId}/submit`, body)).data
}

/** 人机验证（SEC-02）：领一道工作量证明题；问卷没开时 required 为 false。 */
export async function getChallenge(sessionId: string) {
  return (await http.get<{ required: boolean; challenge: string | null; difficulty: number }>(`/public/sessions/${sessionId}/challenge`)).data
}

/**
 * AI 访谈追问（AI-11）。和自动暂存一样凭会话编号调用，不需要通行令牌。
 * AI 关闭、模型不可用或超时时服务端返回 done，不报错。
 */
export async function askInterview(sessionId: string, body: InterviewRequest) {
  return (await http.post<InterviewReply>(`/public/sessions/${sessionId}/interview`, body, { timeout: INTERVIEW_TIMEOUT })).data
}

/** 回执码（FIL-14、FIL-15）一律放在请求体里，不进 URL。 */
export async function issueReceipt(sessionId: string) {
  return (await http.post<{ code: string }>(`/public/sessions/${sessionId}/receipt`)).data
}

export async function lookupReceipt(code: string) {
  return (await http.post<ReceiptLookup>('/public/receipts/lookup', { code })).data
}

export async function withdrawReceipt(code: string) {
  return (await http.post<ReceiptLookup>('/public/receipts/withdraw', { code })).data
}

export async function resumeByReceipt(code: string) {
  return (await http.post<{ formCode: string; sessionId: string }>('/public/sessions/resume', { code })).data
}

export async function getPreview(surveyId: string) {
  return (await http.get<{ definition: SurveyDefinition; compiled: Compiled }>(`/surveys/${surveyId}/preview`)).data
}
