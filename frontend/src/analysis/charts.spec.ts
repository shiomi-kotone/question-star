import { describe, expect, it } from 'vitest'
import type { MatrixRowStat, OptionStat } from '@/api/analysis'
import { arcPath, barWidth, chartColor, matrixColumns, mergeSmallOptions, npsShares, OTHER_VALUE, pieSlices, rangePosition, sliceLabelPoint, lineGeometry } from './charts'

function option(value: string, count: number, percent: number | null = count): OptionStat {
  return { value, label: value, count, percent }
}

describe('饼图角度', () => {
  it('按数量分配 360 度，从 12 点方向顺时针', () => {
    const slices = pieSlices([option('a', 1), option('b', 3)])
    expect(slices.map((slice) => [slice.startAngle, slice.endAngle])).toEqual([
      [0, 90],
      [90, 360],
    ])
  })

  it('没有人选的选项不画，但后面的颜色不变', () => {
    const slices = pieSlices([option('a', 0), option('b', 2)])
    expect(slices).toHaveLength(1)
    expect(slices[0].value).toBe('b')
    expect(slices[0].color).toBe('var(--chart-2)')
  })

  it('全部为 0 时没有扇形', () => {
    expect(pieSlices([option('a', 0)])).toEqual([])
  })

  it('四分之一圆是小弧', () => {
    expect(arcPath(50, 50, 40, 0, 90)).toBe('M 50 50 L 50 10 A 40 40 0 0 1 90 50 Z')
  })

  it('四分之三圆是大弧', () => {
    expect(arcPath(50, 50, 40, 0, 270)).toBe('M 50 50 L 50 10 A 40 40 0 1 1 10 50 Z')
  })

  it('整圆拆成两个半圆', () => {
    expect(arcPath(50, 50, 40, 0, 360)).toBe('M 50 10 A 40 40 0 1 1 50 90 A 40 40 0 1 1 50 10 Z')
  })

  it('序号放得下时在扇形内，太窄时在圆外', () => {
    expect(sliceLabelPoint(50, 50, 40, 60, 120)).toEqual({ x: 76.4, y: 50 })
    expect(sliceLabelPoint(50, 50, 40, 85, 95)).toEqual({ x: 99, y: 50 })
  })

  it('序号跟着原来的选项位置走', () => {
    expect(pieSlices([option('a', 0), option('b', 2)])[0].order).toBe(2)
  })
})

describe('合并小类', () => {
  it('六类以内原样返回', () => {
    const options = ['a', 'b', 'c'].map((value) => option(value, 1))
    expect(mergeSmallOptions(options)).toEqual(options)
  })

  it('超过六类时保留五个最大的，其余并入其他，顺序不变', () => {
    const options = [option('a', 1, 2), option('b', 10, 20), option('c', 9, 18), option('d', 8, 16), option('e', 2, 4), option('f', 7, 14), option('g', 13, 26)]
    const merged = mergeSmallOptions(options)
    expect(merged.map((entry) => entry.value)).toEqual(['b', 'c', 'd', 'f', 'g', OTHER_VALUE])
    expect(merged[5]).toEqual({ value: OTHER_VALUE, label: '其他（2 项）', count: 3, percent: 6 })
  })

  it('有缺失的百分比时，合并后也是缺失', () => {
    const options = ['a', 'b', 'c'].map((value) => option(value, 1, null))
    expect(mergeSmallOptions(options, 2)[1].percent).toBeNull()
  })

  it('颜色最多用到第六个', () => {
    expect(chartColor(0)).toBe('var(--chart-1)')
    expect(chartColor(9)).toBe('var(--chart-6)')
  })
})

describe('比例和位置', () => {
  it('比例条限制在 0 到 100', () => {
    expect(barWidth(40)).toBe(40)
    expect(barWidth(120)).toBe(100)
    expect(barWidth(null)).toBe(0)
  })

  it('数值在范围内的位置', () => {
    expect(rangePosition(3, 1, 5)).toBe(50)
    expect(rangePosition(5, 1, 5)).toBe(100)
    expect(rangePosition(4, 4, 4)).toBe(50)
    expect(rangePosition(null, 1, 5)).toBe(50)
  })

  it('NPS 三类人的占比', () => {
    const shares = npsShares({ promoters: 5, passives: 3, detractors: 2, score: 30 })
    expect(shares.map((share) => share.percent)).toEqual([50, 30, 20])
    expect(npsShares({ promoters: 0, passives: 0, detractors: 0, score: null })[0].percent).toBe(0)
  })

  it('矩阵的列取各行的并集', () => {
    const rows = [
      { id: 'r1', value: 'r1', label: 'r1', answered: 1, options: [option('1', 1), option('2', 0)] },
      { id: 'r2', value: 'r2', label: 'r2', answered: 1, options: [option('2', 1), option('3', 0)] },
    ] satisfies MatrixRowStat[]
    expect(matrixColumns(rows).map((column) => column.value)).toEqual(['1', '2', '3'])
  })
})

describe('折线图的几何（ANA-03）', () => {
  const pad = { left: 40, right: 20, top: 10, bottom: 30 }
  const option = (value: string, percent: number | null, count = 0) => ({ value, label: `${value} 分`, count, percent })

  it('x 按选项顺序等距，y 按占比，上限取 10 的整数倍', () => {
    // 绘图区宽 440、高 160；最大 37% → 上限 40%
    const geometry = lineGeometry([option('1', 10), option('2', 37), option('3', 0)], 500, 200, pad)
    expect(geometry.top).toBe(40)
    expect(geometry.points.map((point) => point.x)).toEqual([40, 260, 480])
    expect(geometry.points.map((point) => point.y)).toEqual([130, 22, 170])
    expect(geometry.ticks).toEqual([
      { percent: 0, y: 170 },
      { percent: 20, y: 90 },
      { percent: 40, y: 10 },
    ])
  })

  it('全是 0、没有占比、只有一个选项时也画得出来', () => {
    const flat = lineGeometry([option('1', 0), option('2', null)], 500, 200, pad)
    expect(flat.top).toBe(10)
    expect(flat.points.map((point) => point.y)).toEqual([170, 170])
    expect(lineGeometry([option('1', 100)], 500, 200, pad).points[0]).toMatchObject({ x: 260, y: 10 })
  })
})
