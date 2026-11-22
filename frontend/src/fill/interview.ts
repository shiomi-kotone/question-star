import type { InjectionKey } from 'vue'
import type { InterviewReply, InterviewRequest } from '@/api/fill'
import type { Item } from '@/protocol/survey'

/**
 * AI 访谈题（AI-11、AI-13）的答案和对话状态。都是纯函数，组件只负责显示。
 *
 * 答案是 {text, turns: [{question, answer, model, promptVersion, sig}]}，旧数据是纯字符串。
 * 发出追问后先加一轮空回复（answer 为空串），填写者回复后填上；跳过或没回复就提交时空串表示跳过。
 * done 只在本机记“已经结束”，刷新后不会又出现发送按钮；服务端保存时去掉它和 sig。
 */

export interface InterviewTurn {
  question: string
  answer: string
  model: string
  promptVersion: string
  /** 服务端签名，提交时核对；预览里没有。 */
  sig?: string | null
}

export interface InterviewValue {
  text: string
  turns: InterviewTurn[]
  done?: boolean
}

/**
 * compose：写回答，可以发送；waiting：等服务端判断；reply：等填写者回复追问；finished：结束了。
 */
export type InterviewStage = 'compose' | 'waiting' | 'reply' | 'finished'

/** 填写页和预览页 provide 的上下文。编辑画布里没有，访谈题就是普通多行文本框。 */
export interface InterviewContext {
  /** 全局开启、模型可用、问卷没关 AI。 */
  enabled(): boolean
  ask(body: InterviewRequest): Promise<InterviewReply>
}

export const interviewContextKey: InjectionKey<InterviewContext> = Symbol('wenqu.interview')

export const MAX_TEXT = 2000
export const MAX_REPLY = 1000

export function maxFollowUps(item: Item): number {
  const value = item.props?.maxFollowUps
  return typeof value === 'number' && Number.isFinite(value) ? Math.max(0, Math.min(3, Math.trunc(value))) : 2
}

function isTurn(value: unknown): value is InterviewTurn {
  if (typeof value !== 'object' || value === null) return false
  const turn = value as Record<string, unknown>
  return typeof turn.question === 'string' && typeof turn.answer === 'string' && typeof turn.model === 'string' && typeof turn.promptVersion === 'string'
}

/** 认不出的格式当作空答案。 */
export function parseInterview(value: unknown): InterviewValue {
  if (typeof value === 'string') return { text: value, turns: [] }
  if (typeof value !== 'object' || value === null || Array.isArray(value)) return { text: '', turns: [] }
  const raw = value as Record<string, unknown>
  const text = typeof raw.text === 'string' ? raw.text : ''
  const turns = Array.isArray(raw.turns) ? raw.turns.filter(isTurn).map((turn) => ({ ...turn })) : []
  return raw.done === true ? { text, turns, done: true } : { text, turns }
}

export function hasInterviewText(value: unknown): boolean {
  return parseInterview(value).text.trim() !== ''
}

export function interviewStage(value: InterviewValue, max: number, asking: boolean): InterviewStage {
  if (asking) return 'waiting'
  if (value.done) return 'finished'
  const last = value.turns.at(-1)
  if (!last) return max > 0 ? 'compose' : 'finished'
  if (last.answer === '') return 'reply'
  // 回复过最后一轮但没有新的追问：轮数用完，或者刷新时请求还没回来，都按结束处理。
  return 'finished'
}

export function withText(value: InterviewValue, text: string): InterviewValue {
  return { ...value, text }
}

export function withTurn(value: InterviewValue, turn: Omit<InterviewTurn, 'answer'>): InterviewValue {
  return { ...value, turns: [...value.turns, { question: turn.question, answer: '', model: turn.model, promptVersion: turn.promptVersion, sig: turn.sig ?? null }] }
}

/** 给最后一轮写上回复。 */
export function withReply(value: InterviewValue, answer: string): InterviewValue {
  if (value.turns.length === 0) return value
  const turns = value.turns.slice()
  turns[turns.length - 1] = { ...turns[turns.length - 1]!, answer }
  return { ...value, turns }
}

export function finished(value: InterviewValue): InterviewValue {
  return { ...value, done: true }
}

/** 回复之后要不要再问服务端：还有轮数，且这次回复不是空的。 */
export function shouldAskAgain(value: InterviewValue, max: number): boolean {
  const last = value.turns.at(-1)
  return value.turns.length < max && last !== undefined && last.answer.trim() !== ''
}

/** 发给接口的当前对话，不带本机的 done。 */
export function requestBody(itemId: string, value: InterviewValue): InterviewRequest {
  return { itemId, text: value.text, turns: value.turns.map((turn) => ({ ...turn })) }
}

/** 服务端回复以后的下一个答案：有追问就加一轮，否则结束。 */
export function applyReply(value: InterviewValue, reply: InterviewReply): InterviewValue {
  if (reply.done || !reply.turn || !reply.followUp) return finished(value)
  return withTurn(value, reply.turn)
}
