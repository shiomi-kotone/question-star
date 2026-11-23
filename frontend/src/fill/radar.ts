import type { ResultScaleScore } from '@/api/fill'

/**
 * 结果页的多维度雷达图（PKG-06）。只在一份量表有 3 个以上分数、而且取值范围相同时画：
 * 范围不同的分数放在同一张雷达图上，面积大小没有意义。没算出来的分数不画这张图（列表里照常说明）。
 */
export interface RadarAxis {
  label: string
  /** 0～1，分数在范围里的位置。 */
  ratio: number
  /** 轴的端点（外圈）和分数点，坐标以中心为原点、半径为 1。 */
  end: { x: number; y: number }
  point: { x: number; y: number }
}

export function radarAxes(scores: ResultScaleScore[]): RadarAxis[] | null {
  if (scores.length < 3 || scores.some((score) => score.value === null)) return null
  const { min, max } = scores[0]!
  if (max <= min || scores.some((score) => score.min !== min || score.max !== max)) return null
  return scores.map((score, index) => {
    // 第一根轴朝正上方，顺时针排开
    const angle = -Math.PI / 2 + (index * 2 * Math.PI) / scores.length
    const ratio = Math.min(1, Math.max(0, ((score.value as number) - min) / (max - min)))
    const end = { x: round(Math.cos(angle)), y: round(Math.sin(angle)) }
    return { label: score.label, ratio, end, point: { x: round(end.x * ratio), y: round(end.y * ratio) } }
  })
}

/** 参考圈（四分之一、一半、四分之三、满分）的多边形顶点。 */
export function ringPoints(axes: RadarAxis[], ratio: number): string {
  return axes.map((axis) => `${round(axis.end.x * ratio)},${round(axis.end.y * ratio)}`).join(' ')
}

function round(value: number): number {
  return Math.round(value * 10000) / 10000
}
