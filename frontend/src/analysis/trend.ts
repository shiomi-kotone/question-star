import type { TrendDay } from '@/api/analysis'

/** 回收趋势图（ANA-01）的几何计算，不依赖组件，便于单独测试。 */

export interface Rect {
  x: number
  y: number
  width: number
  height: number
}

export interface TrendTick {
  value: number
  y: number
}

export interface TrendGroup {
  date: string
  /** 横轴上显示的日期，放不下时隔几天才显示一个，其余为 null。 */
  label: string | null
  /** 这一天所占区域的中心和宽度，悬停和聚焦的命中区用整条。 */
  center: number
  band: number
  started: Rect
  completed: Rect
  day: TrendDay
}

export interface TrendLayout {
  plot: Rect
  ticks: TrendTick[]
  groups: TrendGroup[]
}

const PAD_TOP = 8
const PAD_RIGHT = 4
const PAD_BOTTOM = 24
const DIGIT_WIDTH = 7
/** 每个日期标签至少要占的宽度（“11-13” 约 34px，再留点空）。 */
const LABEL_SPACE = 44
const MAX_BAR = 18
/** 同一天两根柱子之间留 2px 底色缝。 */
const BAR_GAP = 2

/** 纵轴刻度：步长取 1、2、5 乘 10 的幂，最多 5 格，最大值至少是 1。 */
export function niceTicks(max: number, maxSteps = 5): number[] {
  const top = Math.max(1, Math.ceil(max))
  const raw = top / maxSteps
  const power = 10 ** Math.floor(Math.log10(raw))
  const step = Math.max(1, [1, 2, 5, 10].map((factor) => factor * power).find((candidate) => candidate >= raw) ?? 10 * power)
  const ticks: number[] = []
  for (let value = 0; value < top + step; value += step) {
    ticks.push(value)
    if (value >= top) break
  }
  return ticks
}

/** "2026-11-13" 显示成 "11-13"。 */
export function shortDate(date: string): string {
  return date.length >= 10 ? date.slice(5, 10) : date
}

export function trendLayout(days: TrendDay[], width: number, height: number): TrendLayout {
  const max = days.reduce((value, day) => Math.max(value, day.started, day.completed), 0)
  const values = niceTicks(max)
  const top = values[values.length - 1]
  const left = String(top).length * DIGIT_WIDTH + 10
  const plot: Rect = {
    x: left,
    y: PAD_TOP,
    width: Math.max(0, width - left - PAD_RIGHT),
    height: Math.max(0, height - PAD_TOP - PAD_BOTTOM),
  }
  const scale = (value: number) => (top === 0 ? 0 : (value / top) * plot.height)
  const ticks = values.map((value) => ({ value, y: round(plot.y + plot.height - scale(value)) }))

  const band = days.length ? plot.width / days.length : 0
  const bar = Math.max(1, Math.min(MAX_BAR, (band * 0.72 - BAR_GAP) / 2))
  const every = Math.max(1, Math.ceil(days.length / Math.max(1, Math.floor(plot.width / LABEL_SPACE))))
  const base = plot.y + plot.height
  const groups = days.map((day, index) => {
    const center = plot.x + band * (index + 0.5)
    const startedHeight = scale(day.started)
    const completedHeight = scale(day.completed)
    // 从最后一天往前数着隔开显示，保证最近的一天总有标签。
    const labelled = (days.length - 1 - index) % every === 0
    return {
      date: day.date,
      label: labelled ? shortDate(day.date) : null,
      center: round(center),
      band: round(band),
      started: { x: round(center - BAR_GAP / 2 - bar), y: round(base - startedHeight), width: round(bar), height: round(startedHeight) },
      completed: { x: round(center + BAR_GAP / 2), y: round(base - completedHeight), width: round(bar), height: round(completedHeight) },
      day,
    }
  })
  return { plot, ticks, groups }
}

function round(value: number): number {
  const rounded = Math.round(value * 100) / 100
  return Object.is(rounded, -0) ? 0 : rounded
}
