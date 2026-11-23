import type { SurveyDefinition } from '@/protocol/survey'
import { http } from './http'

/** 流程图节点上的人数（ANA-18）。entered、skipped 只对题组有意义，arrived 只对结束页有意义。 */
export interface StreamNode {
  kind: 'block' | 'branch' | 'randomizer' | 'set' | 'end'
  /** 流经人数，题组含被跳过的。 */
  passed: number
  entered: number
  skipped: number
  arrived: number
  /** 停在这里离开的人数。 */
  left: number
  /** 30 分钟内还有动作、停在这里的人数，不算流失。 */
  active: number
}

/** 每道题的到达和流失（ANA-11）。 */
export interface StreamItem {
  block: string
  shown: number
  left: number
}

export interface StreamTransition {
  from: string
  to: string
  /** flow 顺着流程，jump 是题目跳转。 */
  via: 'flow' | 'jump'
  count: number
}

export interface StreamTotals {
  started: number
  completed: number
  declined: number
  /** 因配额已满结束（DST-10），答案不保留，只画到第一个题组之前。 */
  screened: number
  dropped: number
  active: number
  /** 重放的结束页和存下的不一致的完成答卷。 */
  mismatch: number
}

export interface SurveyStream {
  versionId: number
  versionNumber: number
  /** 这个版本的问卷，用来排版流程图。 */
  definition: SurveyDefinition
  totals: StreamTotals
  /** 键是流程图节点编号，如 block:b1、ending:end_done。 */
  nodes: Record<string, StreamNode>
  /** 键是题目 id。 */
  items: Record<string, StreamItem>
  /** 键是题组 id：答完这一页没提交的人数。 */
  blockExits: Record<string, number>
  transitions: StreamTransition[]
  activeWindowMinutes: number
}

export async function getStream(surveyId: number | string, versionId?: number) {
  return (await http.get<SurveyStream>(`/surveys/${surveyId}/analysis/stream`, { params: { versionId } })).data
}
