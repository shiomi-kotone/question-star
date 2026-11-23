import { describe, expect, it } from 'vitest'
import type { CodableItem, CodingAnswer } from '@/api/coding'
import { agreementText, changed, codeBars, frequencyNote, kappaLabel, showAiFor } from './coding'

function answer(patch: Partial<CodingAnswer>): CodingAnswer {
  return { responseId: 1, text: '很好用', human: [], ai: [], reviewed: false, aiCoded: true, ...patch }
}

describe('开放题编码', () => {
  it('κ 分档', () => {
    expect(kappaLabel(null)).toBe('无法计算')
    expect(kappaLabel(-0.1)).toBe('比随机还差')
    expect(kappaLabel(0.2)).toBe('轻微一致')
    expect(kappaLabel(0.4)).toBe('一般')
    expect(kappaLabel(0.545)).toBe('中等')
    expect(kappaLabel(0.667)).toBe('较好')
    expect(kappaLabel(1)).toBe('几乎完全一致')
  })

  it('一致性的说明', () => {
    expect(agreementText({ answers: 0, codes: [], kappa: null, percent: null })).toContain('还没有两边都看过的回答')
    expect(agreementText({ answers: 3, codes: [], kappa: 0.667, percent: 83.3 })).toBe(
      'AI 建议和研究者编码的一致性：κ = 0.67（较好），一致率 83.3%，基于 3 条两边都看过的回答。',
    )
  })

  it('盲审时没复核的回答不显示 AI 建议', () => {
    expect(showAiFor(answer({ reviewed: false }), true)).toBe(false)
    expect(showAiFor(answer({ reviewed: true }), true)).toBe(true)
    expect(showAiFor(answer({ reviewed: false }), false)).toBe(true)
    expect(showAiFor(answer({ aiCoded: false }), false)).toBe(false)
  })

  it('选择有没有改动', () => {
    expect(changed([1, 2], [2, 1])).toBe(false)
    expect(changed([1], [1, 2])).toBe(true)
    expect(changed([3], [1])).toBe(true)
  })
})

describe('编码频数', () => {
  const item: CodableItem = {
    code: 'feeling',
    title: '感受',
    type: 'multi_line_text',
    answered: 6,
    reviewed: 4,
    codes: [
      { codeId: 2, label: '节省时间', count: 3, percent: 75 },
      { codeId: 5, label: '担心', count: 1, percent: 25 },
    ],
    uncoded: 1,
  }

  it('画成和选择题相同的条形', () => {
    expect(codeBars(item)).toEqual([
      { value: '2', label: '节省时间', count: 3, percent: 75 },
      { value: '5', label: '担心', count: 1, percent: 25 },
    ])
  })

  it('说明写出复核条数、未归类和多选', () => {
    const note = frequencyNote(item)
    expect(note).toContain('复核过的 4 条回答（共 6 条）')
    expect(note).toContain('1 条没有归入任何编码')
    expect(note).toContain('超过 100%')
    expect(frequencyNote({ ...item, reviewed: 0, codes: [], uncoded: 0 })).toContain('还没有复核过的回答')
  })
})
