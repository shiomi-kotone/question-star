import { describe, expect, it } from 'vitest'
import type { ResultScaleScore, ResultScore } from '@/api/fill'
import { formatScore, position, rangeText, scaleRelation, termValue, workParts } from './result'

const total: ResultScore = {
  name: '总分',
  label: '三题总分',
  value: 12,
  min: 3,
  max: 15,
  expr: '{q1} + {q2} + {q3}',
  terms: [
    { name: 'q1', label: '第一题', value: 4 },
    { name: 'q2', label: '第二题', value: 5 },
    { name: 'q3', label: '第三题', value: 3 },
  ],
}

function scaleScore(patch: Partial<ResultScaleScore>): ResultScaleScore {
  return {
    id: 'effort', label: '投入均分', status: 'ok', value: 4.33, min: 1, max: 5, midpoint: 3, relativeToMidpoint: 'above',
    percentile: null, population: null, answered: 3, total: 3, items: [], ...patch,
  }
}

describe('结果页的数字', () => {
  it('最多两位小数，去掉末尾的 0', () => {
    expect(formatScore(12)).toBe('12')
    expect(formatScore(4.333333)).toBe('4.33')
    expect(formatScore(0.5)).toBe('0.5')
    expect(formatScore(null)).toBe('—')
  })

  it('分数条的位置按范围换算，超出时夹在两端', () => {
    // (12 - 3) / (15 - 3) = 0.75
    expect(position(12, 3, 15)).toBe(75)
    expect(position(1, 3, 15)).toBe(0)
    expect(position(20, 3, 15)).toBe(100)
    expect(position(5, 5, 5)).toBe(50)
    expect(rangeText(3, 15)).toBe('范围 3～15')
    expect(rangeText(null, 15)).toBe('')
  })
})

describe('怎么算的', () => {
  it('引用换成题目和取到的值，运算符原样', () => {
    expect(workParts(total)).toEqual([
      { kind: 'term', label: '第一题', value: '4' },
      { kind: 'text', text: ' + ' },
      { kind: 'term', label: '第二题', value: '5' },
      { kind: 'text', text: ' + ' },
      { kind: 'term', label: '第三题', value: '3' },
    ])
  })

  it('函数名和乘除号换成中文和数学符号，没给值的引用保留原样', () => {
    const score: ResultScore = { ...total, expr: 'round(avg({q1}, {q2}) * 2 / 3, 1) + {未知}', terms: total.terms.slice(0, 2) }
    expect(workParts(score)).toEqual([
      { kind: 'text', text: '四舍五入(平均(' },
      { kind: 'term', label: '第一题', value: '4' },
      { kind: 'text', text: ', ' },
      { kind: 'term', label: '第二题', value: '5' },
      { kind: 'text', text: ') × 2 ÷ 3, 1) + ' },
      { kind: 'text', text: '{未知}' },
    ])
  })

  it('没答的题写“未作答”', () => {
    expect(termValue(null)).toBe('未作答')
    expect(termValue('')).toBe('未作答')
    expect(termValue(true)).toBe('是')
    expect(termValue(2.5)).toBe('2.5')
  })
})

describe('量表分数怎么解释', () => {
  it('没有常模只和量表中点比', () => {
    expect(scaleRelation(scaleScore({}))).toBe('高于量表中点（3）')
    expect(scaleRelation(scaleScore({ relativeToMidpoint: 'below', value: 2 }))).toBe('低于量表中点（3）')
    expect(scaleRelation(scaleScore({ relativeToMidpoint: 'equal', value: 3 }))).toBe('正好在量表中点（3）')
  })

  it('有常模时写出人群和百分位', () => {
    expect(scaleRelation(scaleScore({ percentile: 90.9, population: '测试人群' }))).toBe('按测试人群的常模，约高于 90.9% 的人')
    // 有百分位但没写人群，不能说和谁比
    expect(scaleRelation(scaleScore({ percentile: 90.9, population: null }))).toBe('高于量表中点（3）')
  })

  it('答题不够时不给分数', () => {
    expect(scaleRelation(scaleScore({ value: null, status: 'insufficient', answered: 1 }))).toBe('答了 1 / 3 题，不够计分')
  })
})
