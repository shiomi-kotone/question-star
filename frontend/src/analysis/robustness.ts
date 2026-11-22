import type { RobustnessDigest } from '@/api/ai'
import type { RobustnessFinding, RobustnessReport, RobustnessResult, RobustnessScenario, RobustnessVerdict } from '@/api/analysis'
import { formatCount, formatDecimal, formatPercent, formatPValue, MISSING } from './format'

/**
 * 结论体检（ANA-19）的文案、排序和汇总。判定由后端统计引擎给出，这里只负责怎么说。
 */

export const VERDICT_LABELS: Record<RobustnessVerdict, string> = {
  stable: '稳定',
  shifted: '有变化',
  changed: '变化较大',
  weakened: '不再显著',
  reversed: '方向相反',
  emerged: '新出现显著',
  insufficient: '样本不足',
  not_applicable: '不适用',
}

/** 判定标签用的语义色，对应 tokens.css 的 --success、--warning、--danger，其余用中性色。 */
export type VerdictTone = 'success' | 'warning' | 'danger' | 'muted'

export function verdictTone(verdict: RobustnessVerdict): VerdictTone {
  switch (severity(verdict)) {
    case 3:
      return 'danger'
    case 2:
      return 'warning'
    case 1:
      return 'success'
    default:
      return 'muted'
  }
}

/** 和后端一致：3 最坏，2 有变化，1 稳定，0 不参与（样本不足、不适用）。 */
export function severity(verdict: RobustnessVerdict): number {
  switch (verdict) {
    case 'reversed':
    case 'changed':
      return 3
    case 'weakened':
    case 'emerged':
    case 'shifted':
      return 2
    case 'stable':
      return 1
    default:
      return 0
  }
}

export function isSensitive(verdict: RobustnessVerdict): boolean {
  return severity(verdict) >= 2
}

/** 变化大的在前，然后是有变化的、样本不足的，稳定的最后；同一档保持原来的顺序。 */
function rank(verdict: RobustnessVerdict): number {
  const level = severity(verdict)
  return level === 3 ? 0 : level === 2 ? 1 : level === 1 ? 3 : 2
}

export function sortFindings(findings: RobustnessFinding[]): RobustnessFinding[] {
  return findings
    .map((finding, index) => ({ finding, index }))
    .sort((a, b) => rank(a.finding.overall) - rank(b.finding.overall) || a.index - b.index)
    .map((entry) => entry.finding)
}

/** 页面上先列出要注意的（不稳定和样本不足），稳定的折叠起来。 */
export function splitFindings(findings: RobustnessFinding[]): { attention: RobustnessFinding[]; stable: RobustnessFinding[] } {
  const sorted = sortFindings(findings)
  return {
    attention: sorted.filter((finding) => finding.overall !== 'stable'),
    stable: sorted.filter((finding) => finding.overall === 'stable'),
  }
}

/** 条件归到哪一类，汇总句按类说：排除可疑答卷、排除答题过快、渠道。 */
export function scenarioGroup(id: string): string {
  if (id === 'exclude_flagged') return '排除可疑答卷'
  if (id === 'exclude_speeding') return '排除答题过快'
  if (id.startsWith('channel:')) return '渠道'
  return id
}

/** 这项结果在哪些条件下有变化，按条件顺序、去重。 */
export function sensitiveGroups(finding: RobustnessFinding): string[] {
  const groups: string[] = []
  for (const result of finding.results) {
    const group = scenarioGroup(result.scenario)
    if (isSensitive(result.verdict) && !groups.includes(group)) groups.push(group)
  }
  return groups
}

/**
 * 一句话总结，例如“12 项结果中，9 项在各种条件下都稳定，2 项对排除可疑答卷敏感，1 项样本不足。”
 * 不稳定的结果分属不同条件时，括号里按条件分别计数（一项可以同时对几种条件敏感）。
 */
export function summarySentence(report: RobustnessReport): string {
  if (report.scenarios.every((scenario) => scenario.status === 'not_applicable')) {
    return '没有可排除的答卷，也没有可比较的渠道，暂时无法体检。'
  }
  const main = conclusionSentence(report)
  const background = report.composition?.length ?? 0
  return background > 0 ? `${main}另有 ${background} 项背景题单独列在“样本构成”。` : main
}

function conclusionSentence(report: RobustnessReport): string {
  const { total, stable, sensitive, insufficient } = report.summary
  if (total === 0) return '没有可体检的结果。'
  if (stable === total) return `${total} 项结果在各种条件下都稳定。`
  const parts: string[] = []
  if (stable > 0) parts.push(`${stable} 项在各种条件下都稳定`)
  if (sensitive > 0) parts.push(sensitivePart(report.findings, sensitive))
  if (insufficient > 0) parts.push(`${insufficient} 项样本不足`)
  return `${total} 项结果中，${parts.join('，')}。`
}

function sensitivePart(findings: RobustnessFinding[], sensitive: number): string {
  const counts = new Map<string, number>()
  const keys = new Set<string>()
  for (const finding of findings) {
    if (!isSensitive(finding.overall)) continue
    const groups = sensitiveGroups(finding)
    keys.add(groups.join('、'))
    for (const group of groups) counts.set(group, (counts.get(group) ?? 0) + 1)
  }
  if (keys.size === 1 && counts.size === 1) return `${sensitive} 项对${[...counts.keys()][0]}敏感`
  const order = ['排除可疑答卷', '排除答题过快', '渠道']
  const detail = [...counts]
    .sort(([a], [b]) => order.indexOf(a) - order.indexOf(b))
    .map(([group, count]) => `${group} ${count} 项`)
    .join('、')
  return `${sensitive} 项对换条件敏感（${detail}）`
}

/** 条件条：基线 62 份 · 排除可疑 49 份 · 排除过快 58 份 · 各渠道。 */
export interface StripEntry {
  id: string
  label: string
  text: string
  applicable: boolean
}

const SHORT_LABELS: Record<string, string> = { exclude_flagged: '排除可疑', exclude_speeding: '排除过快' }

export function scenarioStrip(report: RobustnessReport): StripEntry[] {
  const entries: StripEntry[] = [{ id: 'baseline', label: '基线', text: `${formatCount(report.baseline.n)} 份`, applicable: true }]
  for (const scenario of report.scenarios) {
    const applicable = scenario.status === 'ok'
    entries.push({
      id: scenario.id,
      label: SHORT_LABELS[scenario.id] ?? scenario.label,
      text: applicable ? `${formatCount(scenario.n)} 份` : '无可排除',
      applicable,
    })
  }
  return entries
}

export function scenarioLabel(report: RobustnessReport, id: string): string {
  return report.scenarios.find((scenario: RobustnessScenario) => scenario.id === id)?.label ?? id
}

export const METRIC_LABELS: Record<RobustnessFinding['kind'], string> = {
  numeric: '均值',
  options: '首选项和比例',
  crosstab: '卡方检验',
  compare: '组间比较',
  correlation: '相关系数',
}

function signed(value: number | null | undefined, digits: number): string {
  if (typeof value !== 'number' || !Number.isFinite(value)) return MISSING
  const text = formatDecimal(Math.abs(value), digits)
  return value > 0 ? `+${text}` : value < 0 ? `−${text}` : text
}

function topText(top: string[] | undefined): string {
  return top && top.length ? top.join('、') : MISSING
}

function significance(significant: boolean | null | undefined): string {
  return significant ? '显著' : '不显著'
}

/** 相关的一对：r 带符号，p 是 Holm 校正后的；少于 10 份时没有 p。 */
function correlationText(r: number | null | undefined, pAdjusted: number | null | undefined, significant: boolean | null | undefined): string {
  const head = `r ${signed(r, 2)}`
  if (pAdjusted === null || pAdjusted === undefined) return `${head}，不到 10 份，不报 p`
  return `${head}，校正后 p ${formatPValue(pAdjusted)}，${significance(significant)}`
}

/** 基线的数字，一行写完。 */
export function baselineText(finding: RobustnessFinding): string {
  const base = finding.baseline
  const n = `n ${formatCount(base.n)}`
  if (finding.kind === 'numeric') return `均值 ${formatDecimal(base.mean)}，标准差 ${formatDecimal(base.sd)}，${n}`
  if (finding.kind === 'options') {
    const top = (base.options ?? []).filter((option) => base.top?.includes(option.label))
    const percent = top.length ? `（${formatPercent(top[0]!.percent)}）` : ''
    return `首选 ${topText(base.top)}${percent}，${n}`
  }
  if (finding.kind === 'correlation') return `${correlationText(base.r, base.pAdjusted, base.significant)}，${n}`
  if (base.pValue === null || base.pValue === undefined) return `无法检验，${n}`
  if (finding.kind === 'compare') {
    const contrast = base.contrast ? `；${base.contrast.toLabel} − ${base.contrast.fromLabel} = ${formatDecimal(base.contrast.difference)}` : ''
    return `p ${formatPValue(base.pValue)}，${significance(base.significant)}${contrast}，${n}`
  }
  const cell = base.cell ? `；主要差异格 ${base.cell.rowLabel} × ${base.cell.columnLabel}（残差 ${signed(base.cell.residual, 2)}）` : ''
  return `p ${formatPValue(base.pValue)}，${significance(base.significant)}，V ${formatDecimal(base.cramersV, 3)}${cell}，${n}`
}

/** 一个条件下的数字。不适用时只说不适用。 */
export function resultText(finding: RobustnessFinding, result: RobustnessResult): string {
  if (result.verdict === 'not_applicable') return '没有可排除的答卷'
  const n = `n ${formatCount(result.n)}`
  if (finding.kind === 'numeric') return `均值 ${formatDecimal(result.mean)}（d ${signed(result.d, 2)}），${n}`
  if (finding.kind === 'options') {
    const shift = result.option ? `；变化最大：${result.option} ${signed(result.delta, 1)} 个百分点` : ''
    return `首选 ${topText(result.top)}${shift}，${n}`
  }
  if (finding.kind === 'correlation') return `${correlationText(result.r, result.pAdjusted, result.significant)}，${n}`
  if (result.pValue === null || result.pValue === undefined) return `无法检验，${n}`
  if (finding.kind === 'compare') {
    return `p ${formatPValue(result.pValue)}，${significance(result.significant)}，均值差 ${signed(result.difference, 2)}，${n}`
  }
  return `p ${formatPValue(result.pValue)}，${significance(result.significant)}，残差 ${signed(result.residual, 2)}，${n}`
}

/**
 * 样本构成（背景题）的判定说法。背景题的分布变了说明换条件后答卷来自不同的人，不是结论变了，
 * 所以不用“变化较大”这类警示说法，也不用警告色。
 */
export const COMPOSITION_LABELS: Record<RobustnessVerdict, string> = {
  stable: '构成一致',
  shifted: '构成略有不同',
  changed: '构成差异较大',
  weakened: '构成略有不同',
  reversed: '构成差异较大',
  emerged: '构成略有不同',
  insufficient: '样本不足',
  not_applicable: '不适用',
}

/** 构成有差异时用信息色，一致时用中性色。 */
export function compositionTone(verdict: RobustnessVerdict): 'info' | 'muted' {
  return isSensitive(verdict) ? 'info' : 'muted'
}

/** 变化最大的条件：严重程度最高的第一个，没有变化时为 undefined。 */
export function worstResult(finding: RobustnessFinding): RobustnessResult | undefined {
  let worst: RobustnessResult | undefined
  for (const result of finding.results) {
    if (isSensitive(result.verdict) && (!worst || severity(result.verdict) > severity(worst.verdict))) worst = result
  }
  return worst
}

/**
 * 背景题的说明：base 写基线的构成（选项题列出各选项比例，背景题没有“首选”可说），
 * change 写差异最大的条件和数字，没有差异时为 null。
 */
export function compositionText(report: RobustnessReport, finding: RobustnessFinding): { base: string; change: string | null } {
  const base =
    finding.kind === 'options'
      ? `${(finding.baseline.options ?? []).map((option) => `${option.label} ${formatPercent(option.percent)}`).join('、')}，n ${formatCount(finding.baseline.n)}`
      : baselineText(finding)
  const worst = worstResult(finding)
  if (!worst) return { base, change: null }
  const detail =
    finding.kind === 'options' && worst.option
      ? `${worst.option} ${signed(worst.delta, 1)} 个百分点，n ${formatCount(worst.n)}`
      : resultText(finding, worst)
  return { base, change: `${scenarioLabel(report, worst.scenario)}，${detail}` }
}

/** 解读证据的体检摘要是否不稳定：overall 不是 stable，也不是样本不足。 */
export function isUnstable(digest: RobustnessDigest | undefined): boolean {
  return !!digest && isSensitive(digest.overall)
}

/** 一条结论引用的证据里有没有不稳定的结果。 */
export function claimIsUnstable(evidence: string[], robustness: Record<string, RobustnessDigest> | undefined): boolean {
  return !!robustness && evidence.some((id) => isUnstable(robustness[id]))
}

/** 结论引用的不稳定结果在哪些条件下变化，用于标签的说明。 */
export function unstableScenarios(evidence: string[], robustness: Record<string, RobustnessDigest> | undefined): string[] {
  const labels: string[] = []
  for (const id of evidence) {
    for (const scenario of robustness?.[id]?.scenarios ?? []) {
      if (isSensitive(scenario.verdict) && !labels.includes(scenario.label)) labels.push(scenario.label)
    }
  }
  return labels
}
