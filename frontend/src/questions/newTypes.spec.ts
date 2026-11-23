import { describe, expect, it } from 'vitest'
import type { Item } from '@/protocol/survey'
import { blankText, hasAllBlanks, hasAllRowPicks, isRankingDone, matrixPicks, rankedValues, setBlank, toggleMatrixPick } from './model'

const matrix: Item = {
  id: 'm',
  type: 'matrix_multiple',
  title: '用 AI 做什么',
  props: { rows: [{ value: 'a', label: '写作' }, { value: 'b', label: '编程' }], columns: [{ value: '1', label: '查资料' }, { value: '2', label: '改错' }] },
}
const blanks: Item = { id: 'f', type: 'multi_blank', title: '联系方式', props: { rows: [{ value: 'city', label: '城市' }, { value: 'school', label: '学校' }] } }
const ranking: Item = { id: 'r', type: 'ranking', title: '排序', props: { choices: [{ value: 'x', label: 'X' }, { value: 'y', label: 'Y' }, { value: 'z', label: 'Z' }] } }

describe('新题型的答案', () => {
  it('矩阵多选：切换一格，按定义顺序输出，每行都选了才算答完', () => {
    let answer = toggleMatrixPick(matrix, undefined, 'a', '2')
    answer = toggleMatrixPick(matrix, answer, 'a', '1')
    expect(answer).toEqual({ a: ['1', '2'] })
    expect(hasAllRowPicks(answer, matrix)).toBe(false)
    answer = toggleMatrixPick(matrix, answer, 'b', '1')
    expect(hasAllRowPicks(answer, matrix)).toBe(true)
    // 再点一次取消，空行不写
    expect(toggleMatrixPick(matrix, { a: ['1'] }, 'a', '1')).toEqual({})
    expect(matrixPicks('坏数据', 'a')).toEqual([])
  })

  it('多项填空：空的空不写，全部填了才算答完', () => {
    const answer = setBlank(blanks, undefined, 'city', '杭州')
    expect(answer).toEqual({ city: '杭州' })
    expect(blankText(answer, 'school')).toBe('')
    expect(hasAllBlanks(answer, blanks)).toBe(false)
    expect(hasAllBlanks(setBlank(blanks, answer, 'school', '某大学'), blanks)).toBe(true)
    expect(setBlank(blanks, answer, 'city', '')).toEqual({})
  })

  it('排序：去掉重复和不存在的值；缺省要排完全部，可改成只排前几名', () => {
    expect(rankedValues(['y', 'x', 'y', 'q'], ranking)).toEqual(['y', 'x'])
    expect(isRankingDone(['y', 'x'], ranking)).toBe(false)
    expect(isRankingDone(['y', 'x', 'z'], ranking)).toBe(true)
    const partial = { ...ranking, props: { ...ranking.props, rankAll: false, minRanked: 2 } }
    expect(isRankingDone(['y'], partial)).toBe(false)
    expect(isRankingDone(['y', 'z'], partial)).toBe(true)
  })
})
