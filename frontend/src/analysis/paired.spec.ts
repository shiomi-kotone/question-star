import { describe, expect, it } from 'vitest'
import type { PairedMatching, PairedOutcome } from '@/api/analysis'
import { defaultCodeItem, effectText, matchingSummary, nearNote, outcomeSentence, signed, statisticText } from './paired'

const matching: PairedMatching = {
  pairs: 5,
  exact: 4,
  nearAccepted: 1,
  nearCandidates: [{ pre: 'M15T', post: 'M15F' }],
  unmatchedPre: 0,
  unmatchedPost: 2,
  unmatchedPreCodes: [],
  unmatchedPostCodes: ['C21P', 'Z03Q'],
  duplicatePre: [{ code: 'D44D', count: 2 }],
  duplicatePost: [],
  invalidPre: 1,
  invalidPost: 0,
}

const focus: PairedOutcome = {
  id: 'focus',
  label: '专注',
  n: 5,
  preMean: 2.6,
  postMean: 4,
  difference: 1.4,
  sd: 1.14,
  ciLow: -0.02,
  ciHigh: 2.82,
  statistic: 2.746,
  df: 4,
  pValue: 0.0516,
  pHolm: 0.1032,
  significant: false,
  effect: { kind: 'dz', value: 1.23, magnitude: 'large' },
  notes: [],
}

describe('前后测配对', () => {
  it('默认选标了配对码的题', () => {
    expect(defaultCodeItem([{ code: 'name', title: '昵称', tagged: false }, { code: 'code', title: '配对码', tagged: true }])).toBe('code')
    expect(defaultCodeItem([{ code: 'name', title: '昵称', tagged: false }])).toBe('name')
    expect(defaultCodeItem([])).toBe('')
  })

  it('配对情况写出配上多少和没配上的原因', () => {
    const text = matchingSummary(matching)
    expect(text).toContain('配上 5 对（码完全相同 4 对，采纳近似 1 对）')
    expect(text).toContain('后测 2 个码没有对应')
    expect(text).toContain('1 个码在同一次测量里重复（共 2 份答卷')
    expect(text).toContain('前测 1 份、后测 0 份没填配对码或码太短')
    const clean = { ...matching, nearAccepted: 0, unmatchedPost: 0, duplicatePre: [], invalidPre: 0, pairs: 4 }
    expect(matchingSummary(clean)).toBe('配上 4 对，两次测量的答卷全部配上。')
  })

  it('近似配对默认不算，采纳后提醒对照', () => {
    expect(nearNote(matching, false)).toContain('默认不算配对')
    expect(nearNote(matching, true)).toContain('已采纳 1 对')
    expect(nearNote({ ...matching, nearCandidates: [] }, false)).toBe('')
  })

  it('结论按 Holm 校正后的 p', () => {
    expect(outcomeSentence(focus)).toBe('专注：5 对，后测比前测平均高 1.40（2.60 → 4.00）；p = 0.052，Holm 校正后 p = 0.103，差异不显著。')
    expect(outcomeSentence({ ...focus, difference: -0.17, preMean: 3.83, postMean: 3.67, pValue: 0.0001, pHolm: 0.0002, significant: true })).toContain(
      '平均低 0.17（3.83 → 3.67）；p < 0.001，Holm 校正后 p < 0.001，差异显著',
    )
    expect(outcomeSentence({ ...focus, statistic: null, pValue: null, pHolm: null })).toContain('无法检验')
    expect(outcomeSentence({ ...focus, n: 0, difference: null })).toBe('专注：没有两次都答了的配对。')
  })

  it('表格里的数字', () => {
    expect(signed(1.4)).toBe('+1.40')
    expect(signed(-0.17)).toBe('-0.17')
    expect(statisticText(focus)).toBe('t(4) = 2.746')
    expect(effectText(focus)).toBe('d_z = 1.23（大）')
    expect(effectText({ ...focus, effect: null })).toBe('—')
  })
})
