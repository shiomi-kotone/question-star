import { describe, expect, it } from 'vitest'
import type { CrosstabResult } from '@/api/analysis'
import { chiSquareVerdict, crosstabGrid, isSmallSample } from './crosstab'

const result: CrosstabResult = {
  id: 'x',
  rowCode: 'grade',
  columnCode: 'use',
  n: 10,
  rows: [
    { value: '1', label: '大一' },
    { value: '2', label: '大二' },
  ],
  columns: [
    { value: 'y', label: '用过' },
    { value: 'n', label: '没用过' },
  ],
  cells: [
    { row: '1', column: 'y', count: 3, rowPercent: 75 },
    { row: '1', column: 'n', count: 1, rowPercent: 25 },
    { row: '2', column: 'y', count: 6, rowPercent: 100 },
  ],
  chiSquare: null,
  df: null,
  pValue: null,
  significant: null,
  lowExpected: true,
}

describe('交叉表', () => {
  it('按行列排好，并算合计', () => {
    const grid = crosstabGrid(result)
    expect(grid.rows[0].cells.map((cell) => cell.count)).toEqual([3, 1])
    expect(grid.rows.map((row) => row.total)).toEqual([4, 6])
    expect(grid.columnTotals).toEqual([9, 1])
    expect(grid.total).toBe(10)
  })

  it('省略的单元格显示 0，百分比缺失', () => {
    expect(crosstabGrid(result).rows[1].cells[1]).toEqual({ column: 'n', count: 0, rowPercent: null })
  })
})

describe('检验结论的措辞', () => {
  it('显著时用克制的说法', () => {
    const text = chiSquareVerdict({ pValue: 0.01, significant: true })
    expect(text).toContain('差异在 0.05 水平上显著')
    expect(text).not.toMatch(/证明|导致/)
  })

  it('不显著', () => {
    expect(chiSquareVerdict({ pValue: 0.4, significant: false })).toContain('不显著')
  })

  it('算不出来时不下结论', () => {
    expect(chiSquareVerdict({ pValue: null, significant: null })).toContain('无法计算')
  })

  it('30 是样本量偏小的界线', () => {
    expect(isSmallSample(29)).toBe(true)
    expect(isSmallSample(30)).toBe(false)
  })
})
