import { describe, expect, it } from 'vitest'
import { clamp, formatClock, fromHash, next, prev, toHash, type DeckShape } from './deck'

// 正文三页（第二页分两步），备用页两页。
const shape: DeckShape = { steps: [1, 2, 1, 1, 1], mainCount: 3 }

describe('翻页', () => {
  it('先走完本页的步骤再翻到下一页', () => {
    expect(next(shape, { slide: 0, step: 0 })).toEqual({ slide: 1, step: 0 })
    expect(next(shape, { slide: 1, step: 0 })).toEqual({ slide: 1, step: 1 })
    expect(next(shape, { slide: 1, step: 1 })).toEqual({ slide: 2, step: 0 })
  })

  it('正文最后一页停住，不会翻进备用页', () => {
    expect(next(shape, { slide: 2, step: 0 })).toEqual({ slide: 2, step: 0 })
  })

  it('备用页之间可以翻，第一页往回不会翻回正文', () => {
    expect(next(shape, { slide: 3, step: 0 })).toEqual({ slide: 4, step: 0 })
    expect(next(shape, { slide: 4, step: 0 })).toEqual({ slide: 4, step: 0 })
    expect(prev(shape, { slide: 3, step: 0 })).toEqual({ slide: 3, step: 0 })
  })

  it('往回翻时上一页停在讲完的样子', () => {
    expect(prev(shape, { slide: 2, step: 0 })).toEqual({ slide: 1, step: 1 })
    expect(prev(shape, { slide: 1, step: 1 })).toEqual({ slide: 1, step: 0 })
    expect(prev(shape, { slide: 0, step: 0 })).toEqual({ slide: 0, step: 0 })
  })

  it('越界的位置收回合法范围', () => {
    expect(clamp(shape, { slide: 99, step: 5 })).toEqual({ slide: 4, step: 0 })
    expect(clamp(shape, { slide: 1, step: 9 })).toEqual({ slide: 1, step: 1 })
    expect(clamp(shape, { slide: -3, step: Number.NaN })).toEqual({ slide: 0, step: 0 })
  })
})

describe('地址栏', () => {
  it('页码和步骤从 1 开始写', () => {
    expect(toHash({ slide: 0, step: 0 })).toBe('#1')
    expect(toHash({ slide: 1, step: 1 })).toBe('#2.2')
  })

  it('读回来的位置和写进去的一致，写错时回到第一页', () => {
    expect(fromHash(shape, '#2.2')).toEqual({ slide: 1, step: 1 })
    expect(fromHash(shape, '#4')).toEqual({ slide: 3, step: 0 })
    expect(fromHash(shape, '#abc')).toEqual({ slide: 0, step: 0 })
    expect(fromHash(shape, '')).toEqual({ slide: 0, step: 0 })
  })
})

describe('计时', () => {
  it('显示成分和秒，超时带负号', () => {
    expect(formatClock(0)).toBe('0:00')
    expect(formatClock(65)).toBe('1:05')
    expect(formatClock(420)).toBe('7:00')
    expect(formatClock(-12)).toBe('-0:12')
  })
})
