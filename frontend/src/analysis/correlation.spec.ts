import { describe, expect, it } from 'vitest'
import type { CorrelationPair, CorrelationResult } from '@/api/analysis'
import { cellText, cellTone, findPair, isSignificant, pairSentence, pairStats } from './correlation'

function pair(patch: Partial<CorrelationPair>): CorrelationPair {
  return { id: 'correlation:时长~天数', a: '时长', b: '天数', n: 10, r: 0.939, strength: 'strong', p: 0.00005, pAdjusted: 0.0001, ciLow: 0.758, ciHigh: 0.986, partWhole: null, ...patch }
}

const labels: Record<string, string> = { 时长: '每周学习几小时', 天数: '每周学习几天', 总分: '总分', 甲: '甲题' }
const labelOf = (code: string) => labels[code] ?? code

describe('相关矩阵的显示', () => {
  it('格子写两位小数，算不出写“—”，顺序无关', () => {
    const result = { pairs: [pair({})] } as CorrelationResult
    expect(cellText(findPair(result, '天数', '时长'))).toBe('0.94')
    expect(cellText(pair({ r: null }))).toBe('—')
    expect(cellTone(pair({}))).toEqual({ sign: 'positive', level: 3 })
    expect(cellTone(pair({ r: -0.2, strength: 'weak' }))).toEqual({ sign: 'negative', level: 1 })
    expect(cellTone(undefined)).toEqual({ sign: 'none', level: 0 })
  })

  it('显著要看校正后的 p，包含关系不算', () => {
    expect(isSignificant(pair({}))).toBe(true)
    expect(isSignificant(pair({ pAdjusted: 0.08 }))).toBe(false)
    expect(isSignificant(pair({ partWhole: '“甲题”参与计算“总分”', pAdjusted: undefined }))).toBe(false)
  })

  it('选中一格后的说明', () => {
    expect(pairSentence(pair({}), labelOf)).toBe('“每周学习几小时”和“每周学习几天”：r = 0.94，强正相关，10 份同时作答。')
    expect(pairSentence(pair({ a: '总分', b: '甲', partWhole: '“甲题”参与计算“总分”' }), labelOf))
      .toBe('“总分”和“甲题”：r = 0.94，强正相关，10 份同时作答。注意：“甲题”参与计算“总分”，相关偏高是必然的')
    expect(pairSentence(pair({ r: null, note: '有一项所有人回答都一样，算不出相关' }), labelOf)).toBe('“每周学习几小时”和“每周学习几天”：有一项所有人回答都一样，算不出相关')
    expect(pairSentence(pair({ r: 0.05, strength: 'negligible' }), labelOf)).toContain('几乎无关')
    expect(pairStats(pair({}))).toEqual(['p < 0.001', 'Holm 校正后 p < 0.001', '95% 区间 [0.76, 0.99]'])
    expect(pairStats(pair({ partWhole: '“甲题”参与计算“总分”', pAdjusted: undefined }))).toEqual([])
    expect(pairStats(pair({ n: 5, p: null, pAdjusted: undefined, ciLow: undefined, ciHigh: undefined, note: '同时作答的不到 10 份，只看方向，不报 p 值' })))
      .toEqual(['同时作答的不到 10 份，只看方向，不报 p 值'])
  })
})
