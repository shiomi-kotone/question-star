import { describe, expect, it } from 'vitest'
import { niceTicks, shortDate, trendLayout } from './trend'

const day = (date: string, started: number, completed: number) => ({ date, started, completed })

describe('niceTicks', () => {
  it('步长取 1、2、5 乘 10 的幂，最多五格', () => {
    expect(niceTicks(0)).toEqual([0, 1])
    expect(niceTicks(3)).toEqual([0, 1, 2, 3])
    expect(niceTicks(7)).toEqual([0, 2, 4, 6, 8])
    expect(niceTicks(23)).toEqual([0, 5, 10, 15, 20, 25])
    expect(niceTicks(100)).toEqual([0, 20, 40, 60, 80, 100])
  })
})

describe('shortDate', () => {
  it('只留月和日', () => {
    expect(shortDate('2026-11-13')).toBe('11-13')
  })
})

describe('trendLayout', () => {
  // 最大值 4 → 刻度 0～4，纵轴标签一位数，左边距 1 × 7 + 10 = 17；绘图区宽 217 - 17 - 4 = 196，高 200 - 8 - 24 = 168。
  const layout = trendLayout([day('2026-11-13', 4, 2), day('2026-11-14', 0, 0)], 217, 200)

  it('绘图区和刻度', () => {
    expect(layout.plot).toEqual({ x: 17, y: 8, width: 196, height: 168 })
    // 刻度 y = 8 + 168 - value / 4 × 168
    expect(layout.ticks).toEqual([
      { value: 0, y: 176 },
      { value: 1, y: 134 },
      { value: 2, y: 92 },
      { value: 3, y: 50 },
      { value: 4, y: 8 },
    ])
  })

  it('每天两根柱子，开始在左、完成在右，中间留 2px', () => {
    // 每天占 196 / 2 = 98，第一天中心 17 + 49 = 66；柱宽 min(18, (98 × 0.72 - 2) / 2) = 18。
    const [first, second] = layout.groups
    expect(first.center).toBe(66)
    expect(first.band).toBe(98)
    expect(first.started).toEqual({ x: 47, y: 8, width: 18, height: 168 })
    expect(first.completed).toEqual({ x: 67, y: 92, width: 18, height: 84 })
    // 没有答卷的一天高度为 0，贴在基线上。
    expect(second.center).toBe(164)
    expect(second.started).toEqual({ x: 145, y: 176, width: 18, height: 0 })
  })

  it('放不下时隔几天显示一个日期，最后一天总有', () => {
    const days = Array.from({ length: 10 }, (_, index) => day(`2026-11-${String(index + 1).padStart(2, '0')}`, 1, 1))
    // 宽 200 → 绘图区 200 - 17 - 4 = 179，最多 floor(179 / 44) = 4 个标签，每 ceil(10 / 4) = 3 天一个。
    const labels = trendLayout(days, 200, 200).groups.map((group) => group.label)
    expect(labels).toEqual(['11-01', null, null, '11-04', null, null, '11-07', null, null, '11-10'])
  })

  it('没有数据时没有柱子', () => {
    expect(trendLayout([], 300, 200).groups).toEqual([])
  })
})
