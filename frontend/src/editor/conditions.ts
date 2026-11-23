import type { Item, SurveyDefinition } from '@/protocol/survey'
import { allItems } from './operations'

/** 可视化条件构建器（LOG-02）和表达式文本之间的转换。 */

export type ConditionOperator = '=' | '!=' | '>' | '>=' | '<' | '<=' | 'in' | 'contains' | 'isEmpty' | 'notEmpty'

export interface ConditionRow {
  code: string
  operator: ConditionOperator
  /** 字符串保存，生成表达式时按题型决定要不要加引号。 */
  value: string
}

export interface ConditionGroup {
  join: 'and' | 'or'
  rows: ConditionRow[]
}

export const operatorLabels: Record<ConditionOperator, string> = {
  '=': '等于',
  '!=': '不等于',
  '>': '大于',
  '>=': '不小于',
  '<': '小于',
  '<=': '不大于',
  in: '是其中之一',
  contains: '包含',
  isEmpty: '没有回答',
  notEmpty: '已回答',
}

export type ValueKind = 'string' | 'number' | 'boolean' | 'list'

export function valueKind(item: Item | undefined): ValueKind {
  if (!item) return 'string'
  switch (item.type) {
    case 'number':
    case 'rating':
    case 'nps':
    case 'likert':
    case 'slider':
      return 'number'
    case 'yes_no':
    case 'consent':
      return 'boolean'
    case 'multiple_choice':
    case 'ranking':
      return 'list'
    default:
      return 'string'
  }
}

/** 这道题能选的比较方式。 */
export function operatorsFor(item: Item | undefined): ConditionOperator[] {
  switch (valueKind(item)) {
    case 'number':
      return ['=', '!=', '>', '>=', '<', '<=', 'isEmpty', 'notEmpty']
    case 'boolean':
      return ['=', 'isEmpty', 'notEmpty']
    case 'list':
      return ['contains', 'isEmpty', 'notEmpty']
    default:
      return ['=', '!=', 'in', 'isEmpty', 'notEmpty']
  }
}

function quote(text: string): string {
  return `"${text.replace(/\\/g, '\\\\').replace(/"/g, '\\"')}"`
}

function literal(value: string, kind: ValueKind): string {
  if (kind === 'number') return value.trim() === '' ? '0' : value.trim()
  if (kind === 'boolean') return value === 'false' ? 'false' : 'true'
  return quote(value)
}

function rowToExpression(row: ConditionRow, definition: SurveyDefinition): string {
  const item = allItems(definition).find((candidate) => candidate.code === row.code)
  const variable = `{${row.code}}`
  const kind = valueKind(item)
  switch (row.operator) {
    case 'isEmpty':
      return `isEmpty(${variable})`
    case 'notEmpty':
      return `not isEmpty(${variable})`
    case 'contains':
      return `contains(${variable}, ${quote(row.value)})`
    case 'in': {
      const values = row.value.split(/[,，、]/).map((part) => part.trim()).filter(Boolean)
      return `${variable} in [${values.map((value) => literal(value, kind)).join(', ')}]`
    }
    default:
      return `${variable} ${row.operator} ${literal(row.value, kind)}`
  }
}

export function toExpression(group: ConditionGroup, definition: SurveyDefinition): string {
  return group.rows.filter((row) => row.code).map((row) => rowToExpression(row, definition)).join(` ${group.join} `)
}

const ROW = /^(?:(not )?isEmpty\(\{([^{}]+)\}\)|contains\(\{([^{}]+)\},\s*"((?:[^"\\]|\\.)*)"\)|\{([^{}]+)\}\s*(=|!=|>=|<=|>|<|in)\s*(.+))$/

function unquote(text: string): string {
  return text.replace(/^"|"$/g, '').replace(/\\"/g, '"').replace(/\\\\/g, '\\')
}

function parseRow(text: string): ConditionRow | null {
  const match = ROW.exec(text.trim())
  if (!match) return null
  if (match[2]) return { code: match[2], operator: match[1] ? 'notEmpty' : 'isEmpty', value: '' }
  if (match[3]) return { code: match[3], operator: 'contains', value: unquote(`"${match[4]}"`) }
  const operator = match[6] as ConditionOperator
  const raw = match[7].trim()
  if (operator === 'in') {
    const inner = /^\[(.*)\]$/.exec(raw)
    if (!inner) return null
    return { code: match[5], operator, value: inner[1].split(',').map((part) => unquote(part.trim())).join(', ') }
  }
  if (!/^("(?:[^"\\]|\\.)*"|true|false|-?\d+(\.\d+)?)$/.test(raw)) return null
  return { code: match[5], operator, value: unquote(raw) }
}

/** 按顶层的 and 或 or 拆分，引号和括号内的不算。 */
function splitTopLevel(expression: string, word: 'and' | 'or'): string[] {
  const parts: string[] = []
  let depth = 0
  let inString = false
  let start = 0
  for (let i = 0; i < expression.length; i++) {
    const char = expression[i]
    if (inString) {
      if (char === '\\') i++
      else if (char === '"') inString = false
      continue
    }
    if (char === '"') inString = true
    else if ('([{'.includes(char)) depth++
    else if (')]}'.includes(char)) depth--
    else if (depth === 0 && expression.startsWith(` ${word} `, i)) {
      parts.push(expression.slice(start, i))
      i += word.length + 1
      start = i + 1
    }
  }
  parts.push(expression.slice(start))
  return parts
}

/** 把条件翻译成中文短句（LOG-20），翻译不了时返回原文。 */
export function describeCondition(expression: string, definition: SurveyDefinition): string {
  const group = parseExpression(expression)
  if (!group || group.rows.length === 0) return expression
  return group.rows.map((row) => describeRow(row, definition)).join(group.join === 'and' ? '，并且' : '，或者')
}

function describeRow(row: ConditionRow, definition: SurveyDefinition): string {
  const item = allItems(definition).find((candidate) => candidate.code === row.code)
  if (row.operator === 'isEmpty' || row.operator === 'notEmpty') return `${row.code}${operatorLabels[row.operator]}`
  const choices = (item?.props?.choices as Array<{ value: string; label: string }> | undefined) ?? []
  const label = (value: string) => {
    if (value === 'true') return '是'
    if (value === 'false') return '否'
    return choices.find((choice) => choice.value === value)?.label ?? value
  }
  const value = row.value.split(', ').map(label).join('、')
  return `${row.code}${operatorLabels[row.operator]}${value}`
}

/** 能表示成简单条件时返回条件组，否则返回 null，界面退回文本编辑。 */
export function parseExpression(expression: string): ConditionGroup | null {
  const trimmed = expression.trim()
  if (!trimmed) return { join: 'and', rows: [] }
  const ors = splitTopLevel(trimmed, 'or')
  const ands = splitTopLevel(trimmed, 'and')
  if (ors.length > 1 && ands.length > 1) return null
  const join = ors.length > 1 ? 'or' : 'and'
  const parts = ors.length > 1 ? ors : ands
  const rows = parts.map(parseRow)
  return rows.every((row) => row !== null) ? { join, rows: rows as ConditionRow[] } : null
}
