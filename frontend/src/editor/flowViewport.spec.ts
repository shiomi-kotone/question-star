import { describe, expect, it } from 'vitest'
import { boardHeight, initialViewport } from './flowViewport'

/** 节点宽 200。图宽 1000 × 0.85 = 850。 */
const wide = (startX: number) => ({ width: 1000, nodes: [{ x: startX }] })

describe('流程图的初始视口', () => {
  it('图比画布窄时水平居中，缩放固定 0.85', () => {
    // 内容宽 400 × 0.85 = 340，画布 800：x = (800 - 340) / 2 = 230。
    expect(initialViewport({ width: 400, nodes: [{ x: 100 }] }, 800)).toEqual({ x: 230, y: 32, zoom: 0.85 })
  })

  it('图比画布宽时让第一个节点居中', () => {
    // 第一个节点中心 (400 + 100) × 0.85 = 425，画布 343：x = 171.5 - 425 = -253.5，在 [343 - 850 - 16, 16] 之内。
    expect(initialViewport(wide(400), 343)).toEqual({ x: -253.5, y: 32, zoom: 0.85 })
  })

  it('第一个节点靠边时，图的边缘不离开画布边缘', () => {
    // 起点在最左：居中要 x = 408 - 85 = 323，左边会空出来，取 16。
    expect(initialViewport(wide(0), 816).x).toBe(16)
    // 起点在最右：居中要 x = 171.5 - 765 = -593.5，右边会空出来，取 343 - 850 - 16 = -523。
    expect(initialViewport(wide(800), 343).x).toBe(-523)
  })

  it('留不出左右各 16px 时也算放不下', () => {
    // 内容 850：画布 900 放得下，x = (900 - 850) / 2 = 25；画布 870 放不下，起点在最左时取 16。
    expect(initialViewport(wide(0), 900).x).toBe(25)
    expect(initialViewport(wide(0), 870).x).toBe(16)
  })

  it('画布高度是缩放后的图高加上下各 32px，最少 320', () => {
    // 820 × 0.85 = 697，加 64 = 761。
    expect(boardHeight({ height: 820 })).toBe(761)
    expect(boardHeight({ height: 100 })).toBe(320)
  })
})
