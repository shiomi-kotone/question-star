import type { CompareResult, CorrelationPair, CorrelationResult, CrosstabResult, MatrixRowStat, SummaryResult } from '@/api/analysis'

export const CROSSTAB_ANCHOR = 'crosstab-panel'
export const COMPARE_ANCHOR = 'compare-panel'
export const CORRELATION_ANCHOR = 'correlation-panel'

/** 解读依据对应的页面元素。矩阵的行没有单独的卡片，定位到所在的题。 */
export function evidenceAnchor(id: string, results: SummaryResult[]): string {
  if (id.startsWith('crosstab:')) return CROSSTAB_ANCHOR
  if (id.startsWith('compare:')) return COMPARE_ANCHOR
  if (id.startsWith('correlation:')) return CORRELATION_ANCHOR
  return results.find((result) => result.rows?.some((row) => row.id === id))?.id ?? id
}

/**
 * 一条依据在页面数据里对应的统计结果（AI-25）。
 * 只查当前页面已经拿到的分题统计、交叉表、组间比较和相关矩阵，不另外请求。查不到时是 missing，
 * 例如解读生成后换了交叉分析的题。
 */
export type ResolvedEvidence =
  | { kind: 'question'; id: string; anchor: string; result: SummaryResult }
  | { kind: 'matrix-row'; id: string; anchor: string; question: SummaryResult; row: MatrixRowStat }
  | { kind: 'crosstab'; id: string; anchor: string; table: CrosstabResult }
  | { kind: 'compare'; id: string; anchor: string; comparison: CompareResult }
  | { kind: 'correlation'; id: string; anchor: string; pair: CorrelationPair; correlation: CorrelationResult }
  | { kind: 'missing'; id: string }

export function resolveEvidence(
  id: string,
  results: SummaryResult[],
  crosstab: CrosstabResult | null,
  comparison: CompareResult | null = null,
  correlation: CorrelationResult | null = null,
): ResolvedEvidence {
  if (id.startsWith('correlation:')) {
    const pair = correlation?.pairs.find((entry) => entry.id === id)
    return pair && correlation ? { kind: 'correlation', id, anchor: CORRELATION_ANCHOR, pair, correlation } : { kind: 'missing', id }
  }
  if (id.startsWith('compare:')) {
    return comparison && comparison.id === id ? { kind: 'compare', id, anchor: COMPARE_ANCHOR, comparison } : { kind: 'missing', id }
  }
  if (id.startsWith('crosstab:')) {
    return crosstab && crosstab.id === id ? { kind: 'crosstab', id, anchor: CROSSTAB_ANCHOR, table: crosstab } : { kind: 'missing', id }
  }
  for (const result of results) {
    if (result.id === id) return { kind: 'question', id, anchor: result.id, result }
    const row = result.rows?.find((entry) => entry.id === id)
    if (row) return { kind: 'matrix-row', id, anchor: result.id, question: result, row }
  }
  return { kind: 'missing', id }
}
