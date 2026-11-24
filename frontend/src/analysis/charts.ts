import type { MatrixRowStat, NpsStat, OptionStat } from '@/api/analysis'

/** 图表的几何计算。不依赖组件，便于单独测试。 */

export const MAX_CATEGORIES = 6
export const OTHER_VALUE = '__other__'

export function chartColor(index: number): string {
  return `var(--chart-${Math.min(index, MAX_CATEGORIES - 1) + 1})`
}

/** 设计规范：超过六类时把小类并入“其他”。保留的选项维持原来的顺序，序数选项不会被打乱。 */
export function mergeSmallOptions(options: OptionStat[], max = MAX_CATEGORIES): OptionStat[] {
  if (options.length <= max) return [...options]
  const ranked = options.map((option, index) => ({ option, index })).sort((a, b) => b.option.count - a.option.count || a.index - b.index)
  const kept = new Set(ranked.slice(0, max - 1).map((entry) => entry.index))
  const merged = options.filter((_, index) => !kept.has(index))
  const percents = merged.map((option) => option.percent)
  return [
    ...options.filter((_, index) => kept.has(index)),
    {
      value: OTHER_VALUE,
      label: `其他（${merged.length} 项）`,
      count: merged.reduce((sum, option) => sum + option.count, 0),
      percent: percents.every((percent) => percent !== null) ? percents.reduce<number>((sum, percent) => sum + (percent ?? 0), 0) : null,
    },
  ]
}

export interface PieSlice {
  value: string
  label: string
  count: number
  /** 扇形和图例上的序号，色觉障碍或打印时靠它对应，不能只靠颜色。 */
  order: number
  startAngle: number
  endAngle: number
  color: string
}

/** 角度以 12 点方向为 0，顺时针增加。没有作答的选项不画扇形，但序号和颜色照算，图例和扇形对得上。 */
export function pieSlices(options: OptionStat[]): PieSlice[] {
  const total = options.reduce((sum, option) => sum + option.count, 0)
  if (total <= 0) return []
  let angle = 0
  return options.flatMap((option, index) => {
    if (option.count <= 0) return []
    const startAngle = angle
    angle += (option.count / total) * 360
    return [{ value: option.value, label: option.label, count: option.count, order: index + 1, startAngle, endAngle: angle, color: chartColor(index) }]
  })
}

/** 序号的位置：放得下时在扇形内，太窄时放到圆外。 */
export function sliceLabelPoint(cx: number, cy: number, r: number, startAngle: number, endAngle: number): { x: number; y: number } {
  const radius = endAngle - startAngle >= 24 ? r * 0.66 : r + 9
  const radians = (((startAngle + endAngle) / 2) * Math.PI) / 180
  return { x: round(cx + radius * Math.sin(radians)), y: round(cy - radius * Math.cos(radians)) }
}

function point(cx: number, cy: number, r: number, angle: number): string {
  const radians = (angle * Math.PI) / 180
  return `${round(cx + r * Math.sin(radians))} ${round(cy - r * Math.cos(radians))}`
}

function round(value: number): number {
  const rounded = Math.round(value * 1000) / 1000
  return Object.is(rounded, -0) ? 0 : rounded
}

/** SVG 的单段圆弧画不出整圆，只有一个选项时拆成两个半圆。 */
export function arcPath(cx: number, cy: number, r: number, startAngle: number, endAngle: number): string {
  const sweep = endAngle - startAngle
  if (sweep >= 359.999) {
    return `M ${point(cx, cy, r, 0)} A ${r} ${r} 0 1 1 ${point(cx, cy, r, 180)} A ${r} ${r} 0 1 1 ${point(cx, cy, r, 360)} Z`
  }
  const large = sweep > 180 ? 1 : 0
  return `M ${cx} ${cy} L ${point(cx, cy, r, startAngle)} A ${r} ${r} 0 ${large} 1 ${point(cx, cy, r, endAngle)} Z`
}

/** 折线图（ANA-03）的一个点：x、y 是 SVG 坐标，y 向下为正。 */
export interface LinePoint {
  value: string
  label: string
  count: number
  percent: number | null
  x: number
  y: number
}

export interface LineGeometry {
  points: LinePoint[]
  /** y 轴的上限（百分数），取 10 的整数倍，至少 10。 */
  top: number
  /** 刻度线：0、一半、上限，各自的 y 坐标。 */
  ticks: Array<{ percent: number; y: number }>
}

/**
 * 折线图的几何（ANA-03）。只给有先后顺序的选项（打分、量表）用：x 按选项顺序等距排开，y 是占比。
 * 无序的分类连成线会让人以为相邻两类之间有过渡，所以无序选项不提供折线图。
 */
export function lineGeometry(options: OptionStat[], width: number, height: number, padding: { left: number; right: number; top: number; bottom: number }): LineGeometry {
  const percents = options.map((option) => (typeof option.percent === 'number' && Number.isFinite(option.percent) ? option.percent : 0))
  const top = Math.max(10, Math.ceil(Math.max(0, ...percents) / 10) * 10)
  const plotWidth = width - padding.left - padding.right
  const plotHeight = height - padding.top - padding.bottom
  const step = options.length > 1 ? plotWidth / (options.length - 1) : 0
  const y = (percent: number) => round(padding.top + plotHeight * (1 - percent / top))
  const points = options.map((option, index) => ({
    value: option.value,
    label: option.label,
    count: option.count,
    percent: option.percent,
    x: round(options.length > 1 ? padding.left + step * index : padding.left + plotWidth / 2),
    y: y(percents[index]!),
  }))
  return { points, top, ticks: [0, top / 2, top].map((percent) => ({ percent, y: y(percent) })) }
}

/** 比例条的长度，限制在 0 到 100。 */
export function barWidth(percent: number | null | undefined): number {
  if (typeof percent !== 'number' || !Number.isFinite(percent)) return 0
  return Math.min(100, Math.max(0, percent))
}

/** 数值在最小到最大之间的位置（百分比）。所有答案相同时放在中间。 */
export function rangePosition(value: number | null | undefined, min: number | null | undefined, max: number | null | undefined): number {
  if (typeof value !== 'number' || typeof min !== 'number' || typeof max !== 'number') return 50
  if (max <= min) return 50
  return Math.min(100, Math.max(0, ((value - min) / (max - min)) * 100))
}

export interface NpsShare {
  key: 'promoters' | 'passives' | 'detractors'
  label: string
  range: string
  count: number
  percent: number
}

export function npsShares(nps: NpsStat): NpsShare[] {
  const total = nps.promoters + nps.passives + nps.detractors
  const share = (count: number) => (total > 0 ? (count / total) * 100 : 0)
  return [
    { key: 'promoters', label: '推荐者', range: '9–10 分', count: nps.promoters, percent: share(nps.promoters) },
    { key: 'passives', label: '中立者', range: '7–8 分', count: nps.passives, percent: share(nps.passives) },
    { key: 'detractors', label: '贬损者', range: '0–6 分', count: nps.detractors, percent: share(nps.detractors) },
  ]
}

/** 矩阵各行的列取并集，按第一次出现的顺序。 */
export function matrixColumns(rows: MatrixRowStat[]): Array<{ value: string; label: string }> {
  const seen = new Map<string, string>()
  for (const row of rows) {
    for (const option of row.options) {
      if (!seen.has(option.value)) seen.set(option.value, option.label)
    }
  }
  return [...seen].map(([value, label]) => ({ value, label }))
}
