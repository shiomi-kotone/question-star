import type { CorrelationPair, CorrelationResult } from '@/api/analysis'
import { formatPValue } from './format'

/** 相关分析（ANA-13）的显示规则。系数和检验都由统计引擎算好。 */

export const STRENGTH_LABELS: Record<NonNullable<CorrelationPair['strength']>, string> = {
  negligible: '几乎无关',
  weak: '弱',
  moderate: '中等',
  strong: '强',
}

export const METHOD_LABELS: Record<CorrelationResult['method'], string> = { pearson: '皮尔逊相关', spearman: '斯皮尔曼等级相关' }

export function findPair(result: CorrelationResult, a: string, b: string): CorrelationPair | undefined {
  return result.pairs.find((pair) => (pair.a === a && pair.b === b) || (pair.a === b && pair.b === a))
}

/** 格子里的数字：两位小数，算不出写“—”。 */
export function cellText(pair: CorrelationPair | undefined): string {
  if (!pair || pair.r === null) return '—'
  return pair.r.toFixed(2)
}

/** 格子的底色深浅：只按强度分四档，正负用不同色相（见组件样式），避免把颜色当成精确数字。 */
export function cellTone(pair: CorrelationPair | undefined): { sign: 'positive' | 'negative' | 'none'; level: number } {
  if (!pair || pair.r === null) return { sign: 'none', level: 0 }
  const level = { negligible: 0, weak: 1, moderate: 2, strong: 3 }[pair.strength ?? 'negligible']
  return { sign: pair.r >= 0 ? 'positive' : 'negative', level }
}

/** 是否“显著”：有校正后的 p 且小于 0.05。包含关系、样本太少的不算。 */
export function isSignificant(pair: CorrelationPair | undefined): boolean {
  return !!pair && pair.partWhole === null && pair.pAdjusted !== undefined && pair.pAdjusted < 0.05
}

/** 选中一格后的说明。 */
export function pairSentence(pair: CorrelationPair, labelOf: (code: string) => string): string {
  const names = `“${labelOf(pair.a)}”和“${labelOf(pair.b)}”`
  if (pair.r === null) return `${names}：${pair.note ?? '算不出相关'}`
  const direction = pair.r > 0 ? '正' : pair.r < 0 ? '负' : ''
  const strength = STRENGTH_LABELS[pair.strength ?? 'negligible']
  const head = `${names}：r = ${pair.r.toFixed(2)}，${strength === '几乎无关' ? '几乎无关' : `${strength}${direction}相关`}，${pair.n} 份同时作答`
  return pair.partWhole ? `${head}。注意：${pair.partWhole}，相关偏高是必然的` : `${head}。`
}

/** 包含关系的对不给 p：它不是一次有意义的检验，给出来只会被读成“显著”。 */
export function pairStats(pair: CorrelationPair): string[] {
  if (pair.partWhole) return []
  const stats: string[] = []
  if (pair.p !== undefined && pair.p !== null) stats.push(`p ${formatP(pair.p)}`)
  if (pair.pAdjusted !== undefined) stats.push(`Holm 校正后 p ${formatP(pair.pAdjusted)}`)
  if (pair.ciLow !== undefined && pair.ciHigh !== undefined) stats.push(`95% 区间 [${pair.ciLow.toFixed(2)}, ${pair.ciHigh.toFixed(2)}]`)
  if (pair.r !== null && (pair.p === null || pair.p === undefined) && pair.note) stats.push(pair.note)
  return stats
}

function formatP(value: number): string {
  const text = formatPValue(value)
  return text.startsWith('<') ? text : `= ${text}`
}
