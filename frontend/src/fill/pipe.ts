import type { Value } from '@/engine/types'
import type { Item, SurveyDefinition } from '@/protocol/survey'
import { optionEntries, optionText, optionValue } from '@/questions/model'

/**
 * 答案引用（LOG-11）：题干、说明和选项文字里的 {变量名} 换成前面题目的答案，矩阵题用 {变量名.行}。
 * 写两个大括号 {{ }} 表示字面的大括号。编译器检查引用的题存在、在前面一定答过（LOG-11、CHK-04）。
 */
export const PIPE_PATTERN = /(?<!\{)\{([\p{L}_][\p{L}\p{N}_]*)(?:\.([\p{L}\p{N}_]+))?\}(?!\})/gu

/** 还没答（比如选答题跳过了）时显示的占位。 */
export const UNANSWERED = '____'

type Choice = { value: string; label: string }

function choices(item: Item, key = 'choices'): Choice[] {
  return (item.props?.[key] as Choice[] | undefined) ?? []
}

function labelOf(item: Item, value: string, key = 'choices'): string {
  return choices(item, key).find((choice) => choice.value === value)?.label ?? value
}

/** 一道题答案的显示文字。 */
export function answerText(item: Item, value: Value | undefined, row?: string): string {
  if (value === undefined || value === null || value === '') return UNANSWERED
  switch (item.type) {
    case 'single_choice':
    case 'dropdown': {
      const picked = optionValue(value)
      if (picked === undefined) return UNANSWERED
      const extra = optionText(value)
      return extra ? `${labelOf(item, picked)}（${extra}）` : labelOf(item, picked)
    }
    case 'multiple_choice': {
      const entries = optionEntries(value)
      return entries.length ? entries.map((entry) => labelOf(item, optionValue(entry) as string)).join('、') : UNANSWERED
    }
    case 'yes_no':
      return value === true ? String(item.props?.yesLabel ?? '是') : value === false ? String(item.props?.noLabel ?? '否') : UNANSWERED
    case 'ranking':
      return Array.isArray(value) && value.length ? value.map((entry) => labelOf(item, String(entry))).join(' > ') : UNANSWERED
    case 'matrix_multiple': {
      if (!row || typeof value !== 'object' || Array.isArray(value)) return UNANSWERED
      const picks = (value as Record<string, Value>)[row]
      return Array.isArray(picks) && picks.length ? picks.map((pick) => labelOf(item, String(pick), 'columns')).join('、') : UNANSWERED
    }
    case 'multi_blank': {
      if (!row || typeof value !== 'object' || Array.isArray(value)) return UNANSWERED
      const cell = (value as Record<string, Value>)[row]
      return typeof cell === 'string' && cell.trim() ? cell : UNANSWERED
    }
    case 'matrix_single': {
      if (!row || typeof value !== 'object' || Array.isArray(value)) return UNANSWERED
      const cell = (value as Record<string, Value>)[row]
      return typeof cell === 'string' ? labelOf(item, cell, 'columns') : UNANSWERED
    }
    default:
      if (typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean') return String(value)
      return UNANSWERED
  }
}

/** 一次扫完模板：{{ 和 }} 是字面的大括号，{变量名} 是引用。和 PIPE_PATTERN 的规则相同。 */
const TOKENS = /\{\{|\}\}|\{([\p{L}_][\p{L}\p{N}_]*)(?:\.([\p{L}\p{N}_]+))?\}/gu

/**
 * 把文字里的引用换成答案；{{ }} 还原成字面的大括号。只扫一遍模板，换进去的答案原样保留，
 * 填写者答了 {{小王}} 也不会被当成转义（外审第 22 条）。
 */
export function pipeText(text: string, byCode: Map<string, Item>, answers: Record<string, Value>): string {
  if (!text.includes('{') && !text.includes('}')) return text
  return text.replace(TOKENS, (whole, code?: string, row?: string) => {
    if (whole === '{{') return '{'
    if (whole === '}}') return '}'
    const item = code ? byCode.get(code) : undefined
    return item ? answerText(item, answers[code as string], row) : whole
  })
}

export function itemsByCode(definition: SurveyDefinition): Map<string, Item> {
  return new Map(definition.blocks.flatMap((block) => block.items).flatMap((item) => (item.code ? [[item.code, item] as const] : [])))
}

/** 选项、矩阵的行和列、多项填空的各个空：和编译器 checkPipes 检查的字段一致（外审第 19 条）。 */
const OPTION_KEYS = ['choices', 'rows', 'columns'] as const

/** 换好引用的题目副本，只在文字里有大括号时复制。 */
export function pipeItem(item: Item, byCode: Map<string, Item>, answers: Record<string, Value>): Item {
  const lists = OPTION_KEYS.flatMap((key) => {
    const list = item.props?.[key] as Choice[] | undefined
    return Array.isArray(list) ? [[key, list] as const] : []
  })
  const texts = [item.title, item.description, ...lists.flatMap(([, list]) => list.map((option) => option.label))]
  if (!texts.some((text) => typeof text === 'string' && text.includes('{'))) return item
  const props = { ...item.props }
  for (const [key, list] of lists) {
    props[key] = list.map((option) => ({ ...option, label: pipeText(option.label, byCode, answers) }))
  }
  return {
    ...item,
    title: pipeText(item.title ?? '', byCode, answers),
    ...(item.description ? { description: pipeText(item.description, byCode, answers) } : {}),
    ...(lists.length ? { props } : {}),
  }
}
