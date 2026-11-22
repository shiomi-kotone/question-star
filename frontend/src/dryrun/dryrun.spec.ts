import { describe, expect, it } from 'vitest'
import type { DryRunFinding, DryRunItem, DryRunReport } from '@/api/dryrun'
import { analysisText, armsText, exportText, outcomeStrip, severityTone, sortItems, splitFindings, verdictSentence } from './dryrun'

const base: Pick<DryRunReport, 'count' | 'outcomes' | 'findings' | 'analysis' | 'export'> = {
  count: 100,
  outcomes: { submitted: 80, flagged: 12, declined: 8, stuck: 0 },
  findings: [],
  analysis: { ok: true, results: 11, scales: 0, error: null },
  export: { ok: true, rows: 92, columns: ['答卷编号', '状态', '年级'], bytes: 2048, error: null },
}

const finding = (severity: DryRunFinding['severity'], code: string): DryRunFinding => ({ severity, code, message: code, itemId: null })

describe('空跑报告的文案', () => {
  it('没有问题时说明完成份数和跑通的环节', () => {
    expect(verdictSentence(base)).toBe('100 份模拟答卷里 92 份完成，统计和导出都跑通了，没有发现问题。')
  })

  it('有要看的问题时先说问题数，提示不算', () => {
    const report = { ...base, findings: [finding('warning', 'DRY-STUCK'), finding('info', 'DRY-HARD-RULE'), finding('error', 'DRY-EXPORT-FAILED')] }
    expect(verdictSentence(report)).toBe('发现 2 个需要看一下的问题。')
    const { attention, notes } = splitFindings(report.findings)
    expect(attention.map((entry) => entry.code)).toEqual(['DRY-STUCK', 'DRY-EXPORT-FAILED'])
    expect(notes.map((entry) => entry.code)).toEqual(['DRY-HARD-RULE'])
  })

  it('一份都没完成时直说', () => {
    expect(verdictSentence({ ...base, outcomes: { submitted: 0, flagged: 0, declined: 0, stuck: 100 } })).toBe('没有一份模拟答卷完成。')
  })

  it('结果条只列出现过的状态，正常完成总是列', () => {
    expect(outcomeStrip(base).map((entry) => entry.label)).toEqual(['正常完成', '可疑', '拒绝知情同意'])
    expect(outcomeStrip({ outcomes: { submitted: 0, flagged: 0, declined: 0, stuck: 5 } }).map((entry) => entry.key)).toEqual(['submitted', 'stuck'])
  })

  it('语义色', () => {
    expect([severityTone('error'), severityTone('warning'), severityTone('info')]).toEqual(['danger', 'warning', 'info'])
  })

  it('统计和导出的一句话', () => {
    expect(exportText(base)).toBe('导出 92 行 × 3 列')
    expect(exportText({ export: { ok: false, error: '列重复' } })).toBe('导出失败：列重复')
    expect(analysisText(base)).toBe('分题统计 11 项')
    expect(analysisText({ analysis: { ok: true, results: 5, scales: 2, error: null } })).toBe('分题统计 5 项，2 份量表')
  })

  it('分组人数', () => {
    expect(armsText([{ label: '甲组', count: 40 }, { label: '乙组', count: 39 }])).toBe('甲组 40 份 / 乙组 39 份')
    expect(armsText([{ label: '甲组', n: 3 }])).toBe('甲组 3 份')
  })
})

describe('题目覆盖', () => {
  const item = (code: string, shown: number, rejected: number): DryRunItem => ({ id: code, code, title: code, shown, answered: shown, rejected })

  it('没出现过的在前，然后按被拒次数，其余保持问卷顺序', () => {
    const sorted = sortItems([item('a', 10, 0), item('b', 10, 3), item('c', 0, 0), item('d', 10, 0), item('e', 10, 9)])
    expect(sorted.map((entry) => entry.code)).toEqual(['c', 'e', 'b', 'a', 'd'])
  })
})
