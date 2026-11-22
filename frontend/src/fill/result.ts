import type { ResultScaleScore, ResultScore } from '@/api/fill'
import type { Value } from '@/engine/types'

/** 结果页（PKG-06）的显示规则。数字都由服务端算好，这里只负责怎么写出来。 */

/** 最多两位小数，去掉末尾的 0：12、4.33、0.5。 */
export function formatScore(value: number | null | undefined): string {
  if (value === null || value === undefined || !Number.isFinite(value)) return '—'
  return String(Number(value.toFixed(2)))
}

/** 分数在范围里的位置，0～100，用来画分数条。范围退化成一个点时放在正中。 */
export function position(value: number, min: number, max: number): number {
  if (max <= min) return 50
  return Math.min(100, Math.max(0, ((value - min) / (max - min)) * 100))
}

export function rangeText(min: number | null, max: number | null): string {
  return min === null || max === null ? '' : `范围 ${formatScore(min)}～${formatScore(max)}`
}

/** 表达式里引用取到的值：没答写“未作答”，数字按分数格式。 */
export function termValue(value: Value | null | undefined): string {
  if (value === null || value === undefined || value === '') return '未作答'
  if (typeof value === 'number') return formatScore(value)
  if (typeof value === 'boolean') return value ? '是' : '否'
  if (Array.isArray(value)) return value.join('、')
  return String(value)
}

export type WorkPart = { kind: 'text'; text: string } | { kind: 'term'; label: string; value: string }

const FUNCTION_NAMES: Record<string, string> = { sum: '求和', avg: '平均', min: '最小值', max: '最大值', round: '四舍五入' }

/** 把运算符和函数名换成填写者看得懂的写法：* → ×，/ → ÷，avg( → 平均(。 */
function readable(text: string): string {
  return text
    .replace(/\b(sum|avg|min|max|round)\s*\(/g, (_, name: string) => `${FUNCTION_NAMES[name]}(`)
    .replace(/\*/g, '×')
    .replace(/\//g, '÷')
}

/**
 * “怎么算的”：表达式按 {引用} 切开，引用换成“题目 · 取到的值”，其余部分原样（换成易读的符号）。
 * 表达式里出现了服务端没给值的引用时，保留原来的写法。
 */
export function workParts(score: ResultScore): WorkPart[] {
  const terms = new Map(score.terms.map((term) => [term.name, term]))
  const parts: WorkPart[] = []
  const pattern = /\{([^{}]+)\}/g
  let last = 0
  for (const match of score.expr.matchAll(pattern)) {
    const index = match.index ?? 0
    if (index > last) parts.push({ kind: 'text', text: readable(score.expr.slice(last, index)) })
    const term = terms.get(match[1])
    parts.push(term ? { kind: 'term', label: term.label, value: termValue(term.value) } : { kind: 'text', text: match[0] })
    last = index + match[0].length
  }
  if (last < score.expr.length) parts.push({ kind: 'text', text: readable(score.expr.slice(last)) })
  return parts
}

/**
 * 量表分数怎么解释。有常模时说明人群和百分位；没有常模只能和量表中点比，
 * 不能写“超过了 X% 的人”（项目说明“量表的硬规则”）。
 */
export function scaleRelation(score: ResultScaleScore): string {
  if (score.value === null) return `答了 ${score.answered} / ${score.total} 题，不够计分`
  if (score.percentile !== null && score.population) {
    return `按${score.population}的常模，约高于 ${formatScore(score.percentile)}% 的人`
  }
  const midpoint = formatScore(score.midpoint)
  if (score.relativeToMidpoint === 'above') return `高于量表中点（${midpoint}）`
  if (score.relativeToMidpoint === 'below') return `低于量表中点（${midpoint}）`
  return `正好在量表中点（${midpoint}）`
}
