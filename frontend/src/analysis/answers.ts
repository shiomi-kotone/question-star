import { blocksInFlowOrder } from '@/editor/operations'
import type { Value } from '@/engine/types'
import type { FlowNode, Item, SurveyDefinition } from '@/protocol/survey'
import { parseInterview } from '@/fill/interview'
import { blankText, levelCount, matrixCell, matrixPicks, numberProp, optionsOf, optionText, optionValue, stringProp } from '@/questions/model'

/** 把存下来的答案还原成人能读的内容（RSP-02）。 */

export type AnswerView =
  | { kind: 'empty' }
  | { kind: 'text'; text: string }
  | { kind: 'rows'; rows: Array<{ label: string; value: string }> }
  /** AI 访谈题（AI-13）：回答正文和每轮追问，answer 为 null 表示跳过。 */
  | { kind: 'interview'; text: string; turns: Array<{ question: string; answer: string | null; model: string }> }

export interface AnswerEntry {
  key: string
  code: string
  title: string
  view: AnswerView
  /** 定义里已经找不到这道题，比如草稿里删掉了。 */
  orphan: boolean
}

function isBlank(value: Value | undefined): boolean {
  if (value === undefined || value === null || value === '') return true
  if (Array.isArray(value)) return value.length === 0
  return typeof value === 'object' && Object.keys(value).length === 0
}

function rawText(value: Value): string {
  return typeof value === 'object' ? JSON.stringify(value) : String(value)
}

function choiceText(item: Item, answer: unknown): string {
  const value = optionValue(answer)
  if (value === undefined) return rawText(answer as Value)
  const label = optionsOf(item).find((choice) => choice.value === value)?.label ?? value
  const extra = optionText(answer)
  return extra ? `${label}（${extra}）` : label
}

function booleanText(value: Value, yes: string, no: string): string {
  if (typeof value !== 'boolean') return rawText(value)
  return value ? yes : no
}

export function formatAnswer(item: Item, value: Value | undefined): AnswerView {
  if (value === undefined || isBlank(value)) return { kind: 'empty' }
  const text = (content: string): AnswerView => ({ kind: 'text', text: content })
  switch (item.type) {
    case 'single_choice':
    case 'dropdown':
      return text(choiceText(item, value))
    case 'multiple_choice':
      return text(Array.isArray(value) ? value.map((entry) => choiceText(item, entry)).join('、') : rawText(value))
    case 'yes_no':
      return text(booleanText(value, stringProp(item, 'yesLabel') ?? '是', stringProp(item, 'noLabel') ?? '否'))
    case 'consent':
      return text(booleanText(value, stringProp(item, 'agreeLabel') ?? '同意', stringProp(item, 'declineLabel') ?? '不同意'))
    case 'rating':
      return text(`${rawText(value)} / ${numberProp(item, 'max') ?? 5}`)
    case 'nps':
      return text(`${rawText(value)} / 10`)
    case 'likert':
      return text(`${rawText(value)} / ${levelCount(item, 'levels')}`)
    case 'ai.interview': {
      const parsed = parseInterview(value)
      if (parsed.turns.length === 0) return text(parsed.text || rawText(value))
      return {
        kind: 'interview',
        text: parsed.text,
        turns: parsed.turns.map((turn) => ({ question: turn.question, answer: turn.answer.trim() === '' ? null : turn.answer, model: turn.model })),
      }
    }
    case 'slider':
      return text(rawText(value))
    case 'ranking': {
      const labels = Array.isArray(value) ? value.map((entry, index) => `${index + 1}. ${choiceText(item, entry)}`) : []
      return text(labels.length ? labels.join('  ') : rawText(value))
    }
    case 'matrix_multiple': {
      const columns = optionsOf(item, 'columns')
      return {
        kind: 'rows',
        rows: optionsOf(item, 'rows').map((row) => {
          const picks = matrixPicks(value, row.value)
          return { label: row.label, value: picks.length ? picks.map((pick) => columns.find((column) => column.value === pick)?.label ?? pick).join('、') : '未作答' }
        }),
      }
    }
    case 'multi_blank':
      return {
        kind: 'rows',
        rows: optionsOf(item, 'rows').map((row) => ({ label: row.label, value: blankText(value, row.value) || '未填写' })),
      }
    case 'matrix_single': {
      const columns = optionsOf(item, 'columns')
      return {
        kind: 'rows',
        rows: optionsOf(item, 'rows').map((row) => {
          const cell = matrixCell(value, row.value)
          return { label: row.label, value: cell === undefined ? '未作答' : (columns.find((column) => column.value === cell)?.label ?? cell) }
        }),
      }
    }
    default:
      return text(rawText(value))
  }
}

/**
 * 按问卷流程的顺序列出答案。走过的题组里没答的题显示未作答，没走过的题组不显示；
 * 答案里有但定义里找不到的题放在最后，数据不会因为题目被删而看不见。
 */
export function buildAnswerList(definition: SurveyDefinition, answers: Record<string, Value>, path: string[]): AnswerEntry[] {
  const visited = new Set(path)
  const known = new Set<string>()
  const entries: AnswerEntry[] = []
  for (const block of blocksInFlowOrder(definition)) {
    for (const item of block.items) {
      if (!item.code) continue
      known.add(item.code)
      const value = Object.hasOwn(answers, item.code) ? answers[item.code] : undefined
      if (isBlank(value) && !visited.has(block.id)) continue
      entries.push({ key: item.id, code: item.code, title: item.title, view: formatAnswer(item, value), orphan: false })
    }
  }
  return [...entries, ...orphanEntries(answers, known)]
}

function orphanEntries(answers: Record<string, Value>, known: Set<string>): AnswerEntry[] {
  return Object.entries(answers)
    .filter(([code, value]) => !known.has(code) && !isBlank(value))
    .map(([code, value]) => ({ key: `orphan:${code}`, code, title: code, view: { kind: 'text', text: rawText(value) }, orphan: true }))
}

/** 问卷定义取不到时的退路：只列变量名和原始值。 */
export function rawAnswerList(answers: Record<string, Value>): AnswerEntry[] {
  return orphanEntries(answers, new Set())
}

type Randomizer = Extract<FlowNode, { type: 'randomizer' }>

function findRandomizers(flow: FlowNode[]): Randomizer[] {
  return flow.flatMap((node) => {
    if (node.type === 'randomizer') return [node, ...node.arms.flatMap((arm) => findRandomizers(arm.flow))]
    if (node.type === 'branch') return [...findRandomizers(node.then), ...findRandomizers(node.else ?? [])]
    return []
  })
}

/** 随机分组：把分组 value 换成名称，定义里找不到时显示原值。 */
export function describeAssignments(definition: SurveyDefinition | null, assignments: Record<string, Value>): Array<{ key: string; name: string; value: string }> {
  const randomizers = definition ? findRandomizers(definition.flow) : []
  return Object.entries(assignments).map(([key, value]) => {
    const node = randomizers.find((candidate) => candidate.id === key)
    const label = (entry: Value) => node?.arms.find((arm) => arm.value === entry)?.label ?? rawText(entry)
    return { key, name: node?.saveAs ?? key, value: Array.isArray(value) ? value.map(label).join(' → ') : label(value) }
  })
}

export function blockLabel(definition: SurveyDefinition | null, blockId: string): string {
  return definition?.blocks.find((block) => block.id === blockId)?.title || blockId
}

export function endingLabel(definition: SurveyDefinition | null, endingId: string | null): string | null {
  if (!endingId) return null
  return definition?.endings.find((ending) => ending.id === endingId)?.title || endingId
}
