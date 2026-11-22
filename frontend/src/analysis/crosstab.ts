import type { CrosstabResult } from '@/api/analysis'

export const SMALL_SAMPLE = 30

/** 可以做交叉分析的题型：答案是单个分类或等级（ANA-04）。 */
export const CROSSTAB_TYPES = new Set(['single_choice', 'dropdown', 'yes_no', 'consent', 'likert', 'rating', 'nps'])

export interface GridCell {
  column: string
  count: number
  rowPercent: number | null
}

export interface GridRow {
  value: string
  label: string
  cells: GridCell[]
  total: number
}

export interface CrosstabGrid {
  rows: GridRow[]
  columnTotals: number[]
  total: number
}

/** 把接口的单元格列表排成表格。接口省略的单元格按 0 显示。 */
export function crosstabGrid(result: CrosstabResult): CrosstabGrid {
  const lookup = new Map(result.cells.map((cell) => [`${cell.row}\u0000${cell.column}`, cell]))
  const rows = result.rows.map((row) => {
    const cells = result.columns.map((column) => {
      const cell = lookup.get(`${row.value}\u0000${column.value}`)
      return { column: column.value, count: cell?.count ?? 0, rowPercent: cell?.rowPercent ?? null }
    })
    return { value: row.value, label: row.label, cells, total: cells.reduce((sum, cell) => sum + cell.count, 0) }
  })
  const columnTotals = result.columns.map((_, index) => rows.reduce((sum, row) => sum + row.cells[index].count, 0))
  return { rows, columnTotals, total: columnTotals.reduce((sum, count) => sum + count, 0) }
}

/** 结论只说统计上的差异，不写“证明”“导致”。 */
export function chiSquareVerdict(result: Pick<CrosstabResult, 'pValue' | 'significant'>): string {
  if (result.pValue === null || result.significant === null) {
    return '无法计算卡方检验，通常是因为某个变量只有一个取值。'
  }
  return result.significant
    ? '差异在 0.05 水平上显著。这只说明两个变量的分布存在统计上的关联，不代表因果。'
    : '差异在 0.05 水平上不显著。现有数据不足以说明两个变量的分布存在差异。'
}

export function isSmallSample(n: number): boolean {
  return n < SMALL_SAMPLE
}
