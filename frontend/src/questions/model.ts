import type { Choice, Item } from '@/protocol/survey'

/** 题型组件共用的纯逻辑：读 props、算答案。答案形式见 docs/问卷协议.md 第六节。 */

/** 选项答案：选项值本身，或带补充文字的 { value, text }。 */
export type OptionAnswer = string | { value: string; text: string }

/** 协议里等级数的合法范围，和后端 QuestionTypes.Scale 一致。 */
export const MIN_LEVELS = 2
export const MAX_LEVELS = 11

export function optionsOf(item: Item, key = 'choices'): Choice[] {
  const list = item.props?.[key]
  return Array.isArray(list) ? (list as Choice[]) : []
}

export function numberProp(item: Item, key: string): number | undefined {
  const value = item.props?.[key]
  return typeof value === 'number' && Number.isFinite(value) ? value : undefined
}

export function stringProp(item: Item, key: string): string | undefined {
  const value = item.props?.[key]
  return typeof value === 'string' && value !== '' ? value : undefined
}

/** 合并修改并返回新的 props，值为 undefined 的键会被去掉。不改动 item。 */
export function mergeProps(item: Item, changes: Record<string, unknown>): Record<string, unknown> {
  const merged: Record<string, unknown> = { ...item.props, ...changes }
  for (const key of Object.keys(merged)) {
    if (merged[key] === undefined) delete merged[key]
  }
  return merged
}

/** 按父组件给的顺序取选项；order 里不存在的值会被跳过，没传时返回全部。 */
export function visibleOptions(item: Item, order?: string[]): Choice[] {
  const all = optionsOf(item)
  if (!order) return all
  const byValue = new Map(all.map((choice) => [choice.value, choice]))
  return order.flatMap((value) => {
    const choice = byValue.get(value)
    return choice ? [choice] : []
  })
}

export function levelCount(item: Item, key: string, fallback = 5): number {
  const size = Math.round(numberProp(item, key) ?? fallback)
  return Math.min(MAX_LEVELS, Math.max(MIN_LEVELS, size))
}

export function optionValue(answer: unknown): string | undefined {
  if (typeof answer === 'string') return answer === '' ? undefined : answer
  if (answer && typeof answer === 'object' && 'value' in answer) {
    const value = (answer as { value: unknown }).value
    return typeof value === 'string' && value !== '' ? value : undefined
  }
  return undefined
}

export function optionText(answer: unknown): string {
  if (answer && typeof answer === 'object' && 'text' in answer) {
    const text = (answer as { text: unknown }).text
    return typeof text === 'string' ? text : ''
  }
  return ''
}

/** 把多选答案规整成数组，并丢掉不合法的元素。 */
export function optionEntries(answer: unknown): OptionAnswer[] {
  if (!Array.isArray(answer)) return []
  return answer.filter((entry): entry is OptionAnswer => optionValue(entry) !== undefined)
}

export function findEntry(answer: unknown, value: string): OptionAnswer | undefined {
  return optionEntries(answer).find((entry) => optionValue(entry) === value)
}

/** 按 props.choices 的顺序输出，填写时的随机顺序不影响存下来的数据；已不存在的选项会被丢掉。 */
function inChoiceOrder(item: Item, entries: OptionAnswer[]): OptionAnswer[] {
  const byValue = new Map(entries.map((entry) => [optionValue(entry), entry]))
  return optionsOf(item).flatMap((choice) => {
    const entry = byValue.get(choice.value)
    return entry === undefined ? [] : [entry]
  })
}

/** 多选的点击：选中互斥项时清掉其他项，选其他项时清掉互斥项，再点一次取消。 */
export function toggleOption(item: Item, answer: unknown, choice: Choice): OptionAnswer[] {
  const entries = optionEntries(answer)
  if (findEntry(entries, choice.value) !== undefined) {
    return inChoiceOrder(item, entries.filter((entry) => optionValue(entry) !== choice.value))
  }
  const added: OptionAnswer = choice.allowText ? { value: choice.value, text: '' } : choice.value
  if (choice.exclusive) return [added]
  const exclusive = new Set(optionsOf(item).filter((option) => option.exclusive).map((option) => option.value))
  const kept = entries.filter((entry) => !exclusive.has(optionValue(entry) as string))
  return inChoiceOrder(item, [...kept, added])
}

export function setOptionText(item: Item, answer: unknown, value: string, text: string): OptionAnswer[] {
  const entries = optionEntries(answer).map((entry) => (optionValue(entry) === value ? { value, text } : entry))
  return inChoiceOrder(item, entries)
}

/**
 * 到 maxSelected 上限后禁用其他项。
 * 互斥项不算：选中它会清掉其他项，选完只有一项，不会超限。
 */
export function isOptionLimited(item: Item, answer: unknown, choice: Choice): boolean {
  const max = numberProp(item, 'maxSelected')
  if (max === undefined || choice.exclusive) return false
  const entries = optionEntries(answer)
  if (findEntry(entries, choice.value) !== undefined) return false
  const exclusive = new Set(optionsOf(item).filter((option) => option.exclusive).map((option) => option.value))
  return entries.filter((entry) => !exclusive.has(optionValue(entry) as string)).length >= max
}

export function matrixCell(answer: unknown, row: string): string | undefined {
  if (!answer || typeof answer !== 'object' || Array.isArray(answer)) return undefined
  const cell = (answer as Record<string, unknown>)[row]
  return cell === undefined || cell === null || cell === '' ? undefined : String(cell)
}

/** 写入一行的选择，输出按 props.rows 的顺序，已不存在的行会被丢掉。 */
export function setMatrixCell(item: Item, answer: unknown, row: string, column: string): Record<string, string> {
  const next: Record<string, string> = {}
  for (const { value } of optionsOf(item, 'rows')) {
    const cell = value === row ? column : matrixCell(answer, value)
    if (cell !== undefined) next[value] = cell
  }
  return next
}

export function hasOptionAnswer(value: unknown): boolean {
  return optionValue(value) !== undefined
}

export function hasText(value: unknown): boolean {
  return typeof value === 'string' && value.trim() !== ''
}

export function hasNumber(value: unknown): boolean {
  return typeof value === 'number' && Number.isFinite(value)
}

export function hasBoolean(value: unknown): boolean {
  return typeof value === 'boolean'
}

export function hasAllRows(value: unknown, item: Item): boolean {
  const rows = optionsOf(item, 'rows')
  return rows.length > 0 && rows.every((row) => matrixCell(value, row.value) !== undefined)
}

// ---------- QT-15 矩阵多选、QT-16 多项填空、QT-18 排序 ----------

/** 矩阵多选一行选中的列，按 props.columns 的顺序。 */
export function matrixPicks(answer: unknown, row: string): string[] {
  if (!answer || typeof answer !== 'object' || Array.isArray(answer)) return []
  const cell = (answer as Record<string, unknown>)[row]
  return Array.isArray(cell) ? cell.filter((value): value is string => typeof value === 'string') : []
}

/** 切换矩阵多选一格，输出按行、列的定义顺序，空行不写。 */
export function toggleMatrixPick(item: Item, answer: unknown, row: string, column: string): Record<string, string[]> {
  const columns = optionsOf(item, 'columns').map((option) => option.value)
  const next: Record<string, string[]> = {}
  for (const { value } of optionsOf(item, 'rows')) {
    let picks = matrixPicks(answer, value)
    if (value === row) picks = picks.includes(column) ? picks.filter((entry) => entry !== column) : [...picks, column]
    const ordered = columns.filter((entry) => picks.includes(entry))
    if (ordered.length) next[value] = ordered
  }
  return next
}

export function hasAllRowPicks(value: unknown, item: Item): boolean {
  const rows = optionsOf(item, 'rows')
  return rows.length > 0 && rows.every((row) => matrixPicks(value, row.value).length > 0)
}

export function blankText(answer: unknown, row: string): string {
  if (!answer || typeof answer !== 'object' || Array.isArray(answer)) return ''
  const cell = (answer as Record<string, unknown>)[row]
  return typeof cell === 'string' ? cell : ''
}

/** 写入一个空，空字符串的空不写进答案。 */
export function setBlank(item: Item, answer: unknown, row: string, text: string): Record<string, string> {
  const next: Record<string, string> = {}
  for (const { value } of optionsOf(item, 'rows')) {
    const cell = value === row ? text : blankText(answer, value)
    if (cell !== '') next[value] = cell
  }
  return next
}

export function hasAllBlanks(value: unknown, item: Item): boolean {
  const rows = optionsOf(item, 'rows')
  return rows.length > 0 && rows.every((row) => blankText(value, row.value).trim() !== '')
}

/** 排序答案：选项值的列表，第一个是第 1 名，去掉不存在和重复的。 */
export function rankedValues(answer: unknown, item: Item): string[] {
  if (!Array.isArray(answer)) return []
  const valid = new Set(optionsOf(item).map((choice) => choice.value))
  const seen = new Set<string>()
  return answer.filter((value): value is string => typeof value === 'string' && valid.has(value) && !seen.has(value) && Boolean(seen.add(value)))
}

/** 排序题算答完：要求排完全部时全部排了，否则至少排了 minRanked（缺省 1）个。 */
export function isRankingDone(value: unknown, item: Item): boolean {
  const ranked = rankedValues(value, item)
  if (item.props?.rankAll !== false) return ranked.length > 0 && ranked.length === optionsOf(item).length
  return ranked.length >= Math.max(1, numberProp(item, 'minRanked') ?? 1)
}
