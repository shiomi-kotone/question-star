import { describe, expect, it } from 'vitest'
import { packageContents } from './package'

describe('可复现包的内容说明', () => {
  it('列出这次会核对的统计', () => {
    expect(packageContents({ questions: 7, crosstab: { row: '年级', column: '组' }, comparison: { group: '组', outcome: '满意' }, correlation: 4 })).toEqual([
      '分题统计：7 题的计数、均值和标准差',
      '交叉分析：年级 × 组 的卡方检验',
      '组间比较：按组比较满意',
      '相关分析：4 个变量、6 对相关和 Holm 校正',
    ])
  })

  it('没选的写明', () => {
    const lines = packageContents({ questions: 3, crosstab: null, comparison: null, correlation: 0 })
    expect(lines.slice(1)).toEqual(['交叉分析：没有选，在上面选好后会一起打包', '组间比较：没有选', '相关分析：没有算过'])
  })
})
