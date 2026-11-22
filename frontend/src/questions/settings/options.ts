import type { Choice } from '@/protocol/survey'

/** 选项和矩阵行列的纯函数编辑，都返回新数组。 */

/** 比现有数字值都大的下一个数字字符串。 */
export function nextNumericValue(options: Choice[]): string {
  const numbers = options.map((option) => Number(option.value)).filter(Number.isInteger)
  return String(Math.max(0, ...numbers) + 1)
}

/** 矩阵行的值：a 到 z，用完后是 r27、r28…… */
export function nextRowValue(options: Choice[]): string {
  const taken = new Set(options.map((option) => option.value))
  for (let code = 97; code <= 122; code++) {
    const letter = String.fromCharCode(code)
    if (!taken.has(letter)) return letter
  }
  for (let n = 27; ; n++) {
    if (!taken.has(`r${n}`)) return `r${n}`
  }
}

/** 分值要么全有要么全无，否则后端会把整题当作没有分值。 */
export function hasScores(options: Choice[]): boolean {
  return options.length > 0 && options.every((option) => typeof option.score === 'number')
}

/** 打开时只给没有分值的选项补上序号，关闭时全部去掉。 */
export function withScores(options: Choice[], on: boolean): Choice[] {
  return options.map((option, index) => {
    if (on) return { ...option, score: option.score ?? index + 1 }
    const { score: _removed, ...rest } = option
    return rest
  })
}

function nextScore(options: Choice[]): number {
  return Math.max(0, ...options.map((option) => option.score ?? 0)) + 1
}

/** 追加一项；已有分值时新项也带分值，保持全有。 */
export function appendOption(options: Choice[], value: string, label: string): Choice[] {
  const added: Choice = { value, label }
  if (hasScores(options)) added.score = nextScore(options)
  return [...options, added]
}

export function moveOption(options: Choice[], index: number, delta: -1 | 1): Choice[] {
  const target = index + delta
  if (target < 0 || target >= options.length) return options
  const next = [...options]
  const moved = next[index]!
  next[index] = next[target]!
  next[target] = moved
  return next
}

export function splitLines(text: string): string[] {
  return text
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter((line) => line !== '')
}

/**
 * EDT-05 批量粘贴，一行一个，结果替换当前选项。
 * 文案相同的行沿用原选项的 value、分值等属性，已回收的数据不会因此对不上；
 * 新行的 value 也避开这次被删掉的选项。
 */
export function applyBatch(options: Choice[], text: string): Choice[] {
  const scored = hasScores(options)
  const pool = [...options]
  const seen = [...options]
  const result: Choice[] = []
  for (const label of splitLines(text)) {
    const index = pool.findIndex((option) => option.label === label)
    if (index >= 0) {
      result.push(pool.splice(index, 1)[0]!)
      continue
    }
    const added: Choice = { value: nextNumericValue(seen), label }
    if (scored) added.score = nextScore(seen)
    seen.push(added)
    result.push(added)
  }
  return result
}
