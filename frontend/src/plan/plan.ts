import type { CompareResult, CorrelationResult, CrosstabResult, PlannedEntry, PlannedOrigin } from '@/api/analysis'
import { compareVerdict, dfText, effectText, methodLabel, statisticLabel } from '@/analysis/compare'
import { METHOD_LABELS } from '@/analysis/correlation'
import { formatDecimal, formatPValue } from '@/analysis/format'
import type { PlannedAnalysis } from '@/protocol/survey'

/**
 * 研究问题的计划分析（RES-06）。变量能不能用由后端判断（编译器 RES-06、报告执行时），这里只负责表单和文字。
 * 文字和后端 AnalysisPlan.describe 一致。
 */

export type PlanType = PlannedAnalysis['type']

export const PLAN_TYPE_LABELS: Record<PlanType, string> = {
  crosstab: '交叉分析',
  compare: '组间比较',
  correlation: '相关分析',
}

export const MAX_CORRELATION_VARIABLES = 12

/** “交叉分析：年级 × 专注”“组间比较：按年级比较专注”“相关分析：专注、坚持”。 */
export function describePlan(analysis: PlannedAnalysis, labelOf: (code: string) => string): string {
  switch (analysis.type) {
    case 'crosstab':
      return `交叉分析：${labelOf(analysis.row)} × ${labelOf(analysis.column)}`
    case 'compare':
      return `组间比较：按${labelOf(analysis.group)}比较${labelOf(analysis.outcome)}`
    case 'correlation':
      return `相关分析：${analysis.variables.map(labelOf).join('、')}`
  }
}

/** 同一项分析的标识，和后端 AnalysisPlan.key 一致，用来查重。 */
export function planKey(analysis: PlannedAnalysis): string {
  switch (analysis.type) {
    case 'crosstab':
      return `crosstab:${analysis.row}:${analysis.column}`
    case 'compare':
      return `compare:${analysis.group}:${analysis.outcome}`
    case 'correlation':
      return `correlation:${analysis.variables.join(',')}|${analysis.method ?? 'auto'}`
  }
}

export interface PlanForm {
  type: PlanType
  row: string
  column: string
  group: string
  outcome: string
  variables: string[]
  method: 'auto' | 'pearson' | 'spearman'
}

export function emptyForm(type: PlanType = 'crosstab'): PlanForm {
  return { type, row: '', column: '', group: '', outcome: '', variables: [], method: 'auto' }
}

/** 表单还缺什么；可以加入时为 null。 */
export function formProblem(form: PlanForm, existing: PlannedAnalysis[]): string | null {
  if (form.type === 'crosstab') {
    if (!form.row || !form.column) return '选好行和列两个变量'
    if (form.row === form.column) return '行和列不能是同一个变量'
  } else if (form.type === 'compare') {
    if (!form.group || !form.outcome) return '选好分组变量和数值结果'
    if (form.group === form.outcome) return '分组变量和数值结果不能是同一道题'
  } else if (form.variables.length < 2) {
    return '至少选两个数值结果'
  } else if (form.variables.length > MAX_CORRELATION_VARIABLES) {
    return `最多 ${MAX_CORRELATION_VARIABLES} 个`
  }
  const key = planKey(toAnalysis(form))
  return existing.some((analysis) => planKey(analysis) === key) ? '这项分析已经在计划里了' : null
}

export function toAnalysis(form: PlanForm): PlannedAnalysis {
  switch (form.type) {
    case 'crosstab':
      return { type: 'crosstab', row: form.row, column: form.column }
    case 'compare':
      return { type: 'compare', group: form.group, outcome: form.outcome }
    case 'correlation':
      return form.method === 'auto' ? { type: 'correlation', variables: [...form.variables] } : { type: 'correlation', variables: [...form.variables], method: form.method }
  }
}

/** 报告里这项分析是什么时候写下的。 */
export function originText(origin: PlannedOrigin | null): string {
  if (!origin) return '没查到写下的版本'
  if (origin.preregistered) {
    return origin.declaredIn === 1 ? '发布前写下，属于预先计划的分析' : `第 ${origin.declaredIn} 版写下，那时还没有答卷，属于预先计划的分析`
  }
  return `第 ${origin.declaredIn} 版才写下，那时已有 ${origin.responsesBefore} 份答卷，属于探索性分析，引用时要说明`
}

/** 归档 AI 结论用：证据编号 → 研究问题。相关分析每一对两种写法都登记。 */
export function plannedEvidence(planned: PlannedEntry[]): Map<string, string> {
  const map = new Map<string, string>()
  for (const entry of planned) {
    if (entry.error) continue
    if (entry.type === 'correlation') {
      const variables = entry.spec.variables
      variables.forEach((a, i) =>
        variables.slice(i + 1).forEach((b) => {
          if (!map.has(`correlation:${a}~${b}`)) map.set(`correlation:${a}~${b}`, entry.rq)
          if (!map.has(`correlation:${b}~${a}`)) map.set(`correlation:${b}~${a}`, entry.rq)
        }),
      )
    } else if (!map.has(entry.resultId)) {
      map.set(entry.resultId, entry.rq)
    }
  }
  return map
}

/** 体检里这项分析的编号：交叉和组间是结果编号，相关是每一对。 */
export function plannedRobustnessIds(entry: PlannedEntry): string[] {
  if (entry.type !== 'correlation') return [entry.resultId]
  const result = entry.result as CorrelationResult | null
  return result ? result.pairs.map((pair) => pair.id) : []
}

/** 一句话结果，数字和分析页相同。 */
export function plannedSummary(entry: PlannedEntry): string {
  if (!entry.result) return entry.error ?? '没有结果'
  if (entry.type === 'crosstab') {
    const result = entry.result as CrosstabResult
    if (result.chiSquare === null || result.df === null) return `n = ${result.n}，无法计算卡方检验，通常是因为某个变量只有一个取值。`
    const v = result.cramersV === null || result.cramersV === undefined ? '' : `，Cramér's V = ${formatDecimal(result.cramersV)}`
    return `n = ${result.n}，χ²(${result.df}) = ${formatDecimal(result.chiSquare)}，p = ${formatPValue(result.pValue)}${v}；${result.significant ? '在 0.05 水平上显著' : '不显著'}。`
  }
  if (entry.type === 'compare') {
    const result = entry.result as CompareResult
    // 无法检验的原因由后端写在 notes 里（组太少、组内回答完全相同等），取最后一条，通常是直接原因
    if (!result.method) return `n = ${result.n}，无法做检验：${result.notes?.at(-1) ?? '参与检验的组少于 2 个。'}`
    return `${methodLabel(result.method)}，n = ${result.n}：${statisticLabel(result.method)}(${dfText(result)}) = ${formatDecimal(result.statistic, 3)}，p = ${formatPValue(result.pValue)}，${effectText(result.effect)}。${compareVerdict(result)}`
  }
  const result = entry.result as CorrelationResult
  const tested = result.pairs.filter((pair) => pair.partWhole === null && typeof pair.pAdjusted === 'number')
  const significant = tested.filter((pair) => (pair.pAdjusted as number) < 0.05).length
  if (tested.length === 0) return `${METHOD_LABELS[result.method]}，共 ${result.pairs.length} 对，都没有做显著性检验（少于 10 份答卷或是包含关系），只看相关系数。`
  return `${METHOD_LABELS[result.method]}，共 ${result.pairs.length} 对，Holm 校正后显著 ${significant} 对（参与检验 ${tested.length} 对）。`
}
