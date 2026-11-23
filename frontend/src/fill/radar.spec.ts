import { describe, expect, it } from 'vitest'
import type { ResultScaleScore } from '@/api/fill'
import { radarAxes, ringPoints } from './radar'

function score(label: string, value: number | null, min = 1, max = 5): ResultScaleScore {
  return { id: label, label, status: 'ok', value, min, max, midpoint: (min + max) / 2, relativeToMidpoint: null, percentile: null, population: null, answered: 1, total: 1, items: [] }
}

describe('结果页雷达图', () => {
  it('四个维度：第一根轴朝上、顺时针，点的位置按分数在范围里的比例', () => {
    const axes = radarAxes([score('外向', 5), score('宜人', 3), score('尽责', 1), score('开放', 4)])!
    expect(axes.map((axis) => axis.ratio)).toEqual([1, 0.5, 0, 0.75])
    expect(axes[0]!.end).toEqual({ x: 0, y: -1 })
    expect(axes[1]!.end).toEqual({ x: 1, y: 0 })
    expect(axes[1]!.point).toEqual({ x: 0.5, y: 0 })
    expect(axes[3]!.point).toEqual({ x: -0.75, y: 0 })
    expect(ringPoints(axes, 0.5)).toBe('0,-0.5 0.5,0 0,0.5 -0.5,0')
  })

  it('画不了的情况：少于 3 个、范围不同、有分数没算出来', () => {
    expect(radarAxes([score('a', 1), score('b', 2)])).toBeNull()
    expect(radarAxes([score('a', 1), score('b', 2), score('c', 3, 0, 100)])).toBeNull()
    expect(radarAxes([score('a', 1), score('b', null), score('c', 3)])).toBeNull()
  })
})
