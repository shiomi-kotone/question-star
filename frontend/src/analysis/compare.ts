import type {
  CompareContrast,
  CompareEffect,
  CompareGroup,
  CompareGroupVariable,
  CompareMethod,
  CompareOutcomeVariable,
  CompareResult,
} from '@/api/analysis'
import { formatDecimal, MISSING } from './format'

/**
 * 组间比较（ANA-06、ANA-08）的文案和图表刻度。检验由后端统计引擎完成，这里只负责怎么说、怎么画。
 */

export const METHOD_LABELS: Record<CompareMethod, string> = {
  welch_t: 'Welch t 检验',
  welch_anova: 'Welch 方差分析',
  anova: '单因素方差分析（假设各组方差相等）',
}

export function methodLabel(method: CompareMethod | null): string {
  return method ? METHOD_LABELS[method] : MISSING
}

/** t 检验的统计量是 t，方差分析是 F。 */
export function statisticLabel(method: CompareMethod | null): string {
  return method === 'welch_t' ? 't' : 'F'
}

export const EFFECT_LABELS: Record<CompareEffect['kind'], string> = {
  d: "Cohen's d",
  eta_squared: 'η²',
}

export const MAGNITUDE_LABELS: Record<CompareEffect['magnitude'], string> = {
  negligible: '可忽略',
  small: '小',
  medium: '中等',
  large: '大',
}

/** d 保留两位，η² 是比例，保留三位。 */
function effectDigits(kind: CompareEffect['kind']): number {
  return kind === 'd' ? 2 : 3
}

export function effectValue(kind: CompareEffect['kind'], value: number | null | undefined): string {
  return formatDecimal(value, effectDigits(kind))
}

/** 例如“Cohen's d = 0.38（小）”。 */
export function effectText(effect: CompareEffect | null): string {
  if (!effect) return MISSING
  return `${EFFECT_LABELS[effect.kind]} = ${effectValue(effect.kind, effect.value)}（${MAGNITUDE_LABELS[effect.magnitude]}）`
}

/** 自由度：整数照写，Welch 法的小数自由度保留两位。 */
export function formatDf(value: number | null | undefined): string {
  if (typeof value !== 'number' || !Number.isFinite(value)) return MISSING
  return Number.isInteger(value) ? String(value) : value.toFixed(2)
}

/** t 检验写 df，方差分析写“df1, df2”。 */
export function dfText(result: Pick<CompareResult, 'method' | 'df' | 'df1' | 'df2'>): string {
  if (!result.method) return MISSING
  if (result.method === 'welch_t') return formatDf(result.df)
  return `${formatDf(result.df1)}, ${formatDf(result.df2)}`
}

/** 例如“负向表述 − 正向表述 = 0.35，95% CI [-0.18, 0.88]”。 */
export function contrastText(contrast: CompareContrast | null): string {
  if (!contrast) return MISSING
  const head = `${contrast.toLabel} − ${contrast.fromLabel} = ${formatDecimal(contrast.difference)}`
  if (contrast.ciLow === null || contrast.ciHigh === null) return head
  return `${head}，95% CI [${formatDecimal(contrast.ciLow)}, ${formatDecimal(contrast.ciHigh)}]`
}

/**
 * 结论句。只有随机分组才能把差异归因于分组条件；其他分组只说统计上的差异。
 * 不写“证明”“导致”。
 */
export function compareVerdict(result: Pick<CompareResult, 'method' | 'significant' | 'randomized'>): string {
  // 无法检验的原因（组太少、组内回答完全相同）由后端写在 notes 里，和结论句一起显示。
  if (!result.method) return '无法做检验，原因见下方说明。'
  if (!result.significant) return '差异在 0.05 水平上不显著。现有数据不足以说明各组的平均值存在差异。'
  return result.randomized
    ? '差异在 0.05 水平上显著。分组是随机分配的，这个差异可以归因于分组条件。'
    : '差异在 0.05 水平上显著。这只说明各组的平均值存在统计上的差异，不代表因果。'
}

/** 不参与检验的组为什么不参与。 */
export function untestedReason(group: Pick<CompareGroup, 'n' | 'tested'>): string {
  if (group.tested) return ''
  return group.n === 0 ? '没有答卷' : '不足 2 份，不参与检验'
}

/** 分组变量排序：随机分组在前，其余保持接口顺序。 */
export function sortGroupVariables(groups: CompareGroupVariable[]): CompareGroupVariable[] {
  return [...groups.filter((entry) => entry.kind === 'random'), ...groups.filter((entry) => entry.kind !== 'random')]
}

/** 下拉框里的写法：随机分组和隐藏字段加后缀，题目前面带变量名。 */
export function groupOptionLabel(variable: CompareGroupVariable): string {
  if (variable.kind === 'random') return `${variable.label}（随机分组）`
  if (variable.kind === 'hidden') return `${variable.label}（隐藏字段）`
  return variable.label && variable.label !== variable.code ? `${variable.code} · ${variable.label}` : variable.code
}

export const OUTCOME_GROUP_LABELS: Record<CompareOutcomeVariable['kind'], string> = {
  item: '题目',
  matrix_row: '矩阵行',
  variable: '计算变量',
  scale: '量表分数',
}

const OUTCOME_ORDER: CompareOutcomeVariable['kind'][] = ['item', 'matrix_row', 'variable', 'scale']

/** 按题目、矩阵行、计算变量、量表分数分组，空组不列出。 */
export function groupOutcomes(outcomes: CompareOutcomeVariable[]): Array<{ kind: CompareOutcomeVariable['kind']; label: string; entries: CompareOutcomeVariable[] }> {
  return OUTCOME_ORDER.map((kind) => ({ kind, label: OUTCOME_GROUP_LABELS[kind], entries: outcomes.filter((entry) => entry.kind === kind) })).filter(
    (group) => group.entries.length > 0,
  )
}

/** 量表分数的编号是内部写法，只显示名称；其他带上变量名。 */
export function outcomeOptionLabel(variable: CompareOutcomeVariable): string {
  if (variable.kind === 'scale' || !variable.label || variable.label === variable.id) return variable.label || variable.id
  return `${variable.id} · ${variable.label}`
}

export interface ChartDomain {
  min: number
  max: number
}

function finite(value: number | null | undefined): value is number {
  return typeof value === 'number' && Number.isFinite(value)
}

/** 全部值相同时，两边各留出的宽度。 */
const FLAT_PADDING = 0.5
/** 两边各留出跨度的比例。 */
const PADDING = 0.05

/**
 * 均值图的横轴范围：从最小的置信下限（没有区间时用均值）到最大的置信上限，两边各留一点。
 * 没有任何数值时为 null。
 */
export function chartDomain(groups: Array<Pick<CompareGroup, 'mean' | 'ciLow' | 'ciHigh'>>): ChartDomain | null {
  const lows: number[] = []
  const highs: number[] = []
  for (const group of groups) {
    const low = finite(group.ciLow) ? group.ciLow : group.mean
    const high = finite(group.ciHigh) ? group.ciHigh : group.mean
    if (finite(low)) lows.push(low)
    if (finite(high)) highs.push(high)
  }
  if (!lows.length || !highs.length) return null
  const min = Math.min(...lows)
  const max = Math.max(...highs)
  const span = max - min
  if (span === 0) return { min: min - FLAT_PADDING, max: max + FLAT_PADDING }
  return { min: min - span * PADDING, max: max + span * PADDING }
}

/** 绘图区左右各留的百分比，避免端点的圆点被裁掉。 */
const INSET = 4

/** 值在绘图区里的横向位置，单位是百分比，落在 [INSET, 100 − INSET]。 */
export function chartPosition(value: number, domain: ChartDomain): number {
  const ratio = (value - domain.min) / (domain.max - domain.min)
  return INSET + (100 - 2 * INSET) * Math.min(1, Math.max(0, ratio))
}

export interface ChartTick {
  value: number
  label: string
  position: number
}

/** 横轴刻度：步长取 1、2、5 乘 10 的整数次幂，大约 count 个。 */
export function chartTicks(domain: ChartDomain, count = 4): ChartTick[] {
  const span = domain.max - domain.min
  if (!(span > 0)) return []
  const raw = span / count
  const magnitude = 10 ** Math.floor(Math.log10(raw))
  const normalized = raw / magnitude
  const step = (normalized < 1.5 ? 1 : normalized < 3 ? 2 : normalized < 7 ? 5 : 10) * magnitude
  const digits = Math.max(0, -Math.floor(Math.log10(step) + 1e-9))
  const ticks: ChartTick[] = []
  for (let value = Math.ceil(domain.min / step) * step; value <= domain.max + step * 1e-9; value += step) {
    const rounded = Number(value.toFixed(digits))
    ticks.push({ value: rounded, label: rounded.toFixed(digits), position: chartPosition(rounded, domain) })
  }
  return ticks
}

/** 图的文字说明，给读屏软件；具体数字在表里。 */
export function chartDescription(result: Pick<CompareResult, 'outcomeLabel' | 'groupLabel' | 'groups'>): string {
  const parts = result.groups
    .filter((group) => finite(group.mean))
    .map((group) => {
      const interval = finite(group.ciLow) && finite(group.ciHigh) ? `，95% 置信区间 ${formatDecimal(group.ciLow)} 到 ${formatDecimal(group.ciHigh)}` : ''
      return `${group.label} 均值 ${formatDecimal(group.mean)}${interval}`
    })
  return `${result.outcomeLabel}按${result.groupLabel}分组的均值图。${parts.join('；')}。`
}
