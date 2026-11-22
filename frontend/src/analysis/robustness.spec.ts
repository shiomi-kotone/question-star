import { describe, expect, it } from 'vitest'
import type { RobustnessFinding, RobustnessReport, RobustnessResult, RobustnessVerdict } from '@/api/analysis'
import {
  baselineText,
  claimIsUnstable,
  COMPOSITION_LABELS,
  compositionText,
  compositionTone,
  worstResult,
  resultText,
  scenarioStrip,
  sensitiveGroups,
  sortFindings,
  splitFindings,
  summarySentence,
  unstableScenarios,
  verdictTone,
} from './robustness'

function result(scenario: string, verdict: RobustnessVerdict, extra: Partial<RobustnessResult> = {}): RobustnessResult {
  return { scenario, n: 30, verdict, ...extra }
}

function finding(id: string, overall: RobustnessVerdict, results: RobustnessResult[] = [], kind: RobustnessFinding['kind'] = 'numeric'): RobustnessFinding {
  return { id, kind, title: `题目${id}`, baseline: { n: 40, mean: 3, sd: 1.01 }, results, overall }
}

function report(
  findings: RobustnessFinding[],
  scenarioStatus: Array<'ok' | 'not_applicable'> = ['ok', 'ok'],
  composition: RobustnessFinding[] = [],
): RobustnessReport {
  const count = (test: (verdict: RobustnessVerdict) => boolean) => findings.filter((entry) => test(entry.overall)).length
  return {
    versionId: 1,
    versionNumber: 1,
    channel: null,
    baseline: { n: 62 },
    scenarios: [
      { id: 'exclude_flagged', label: '排除可疑答卷', n: 49, excluded: 13, status: scenarioStatus[0], note: null },
      { id: 'exclude_speeding', label: '排除答题过快', n: 58, excluded: 4, status: scenarioStatus[1], note: null },
    ],
    findings,
    composition,
    summary: {
      total: findings.length,
      stable: count((v) => v === 'stable'),
      sensitive: count((v) => ['shifted', 'changed', 'weakened', 'reversed', 'emerged'].includes(v)),
      insufficient: count((v) => v === 'insufficient'),
    },
    notes: [],
  }
}

const stable = (id: string) => finding(id, 'stable', [result('exclude_flagged', 'stable'), result('exclude_speeding', 'stable')])

describe('体检的一句话总结', () => {
  it('按数据拼出稳定、敏感、样本不足的项数', () => {
    const findings = [
      ...Array.from({ length: 9 }, (_, i) => stable(`s${i}`)),
      finding('a', 'shifted', [result('exclude_flagged', 'shifted'), result('exclude_speeding', 'stable')]),
      finding('b', 'weakened', [result('exclude_flagged', 'weakened'), result('exclude_speeding', 'insufficient')]),
      finding('c', 'insufficient', [result('exclude_flagged', 'insufficient')]),
    ]
    expect(summarySentence(report(findings))).toBe('12 项结果中，9 项在各种条件下都稳定，2 项对排除可疑答卷敏感，1 项样本不足。')
  })

  it('敏感的条件不同时分别计数', () => {
    const findings = [
      finding('a', 'changed', [result('exclude_flagged', 'changed'), result('channel:微信', 'shifted')]),
      finding('b', 'shifted', [result('exclude_speeding', 'shifted')]),
    ]
    expect(summarySentence(report(findings))).toBe('2 项结果中，2 项对换条件敏感（排除可疑答卷 1 项、排除答题过快 1 项、渠道 1 项）。')
  })

  it('全部稳定、没有结果、没有可用条件时换说法', () => {
    expect(summarySentence(report([stable('a'), stable('b')]))).toBe('2 项结果在各种条件下都稳定。')
    expect(summarySentence(report([]))).toBe('没有可体检的结果。')
    expect(summarySentence(report([finding('a', 'insufficient')], ['not_applicable', 'not_applicable']))).toBe(
      '没有可排除的答卷，也没有可比较的渠道，暂时无法体检。',
    )
  })
})

describe('体检结果的排序和分组', () => {
  it('变化大的在前，样本不足在稳定之前，同档保持原顺序', () => {
    const list = [stable('s'), finding('i', 'insufficient'), finding('w', 'weakened'), finding('r', 'reversed'), finding('e', 'emerged')]
    expect(sortFindings(list).map((entry) => entry.id)).toEqual(['r', 'w', 'e', 'i', 's'])
  })

  it('稳定的单独折叠', () => {
    const { attention, stable: folded } = splitFindings([stable('s'), finding('c', 'changed')])
    expect(attention.map((entry) => entry.id)).toEqual(['c'])
    expect(folded.map((entry) => entry.id)).toEqual(['s'])
  })

  it('敏感条件按类去重', () => {
    const entry = finding('a', 'changed', [result('channel:A', 'changed'), result('channel:B', 'shifted'), result('exclude_flagged', 'stable')])
    expect(sensitiveGroups(entry)).toEqual(['渠道'])
  })

  it('判定标签用语义色', () => {
    expect(verdictTone('reversed')).toBe('danger')
    expect(verdictTone('weakened')).toBe('warning')
    expect(verdictTone('stable')).toBe('success')
    expect(verdictTone('not_applicable')).toBe('muted')
  })
})

describe('体检的条件条和数字文案', () => {
  it('基线在前，不适用的条件写明', () => {
    expect(scenarioStrip(report([], ['ok', 'not_applicable'])).map((entry) => `${entry.label} ${entry.text}`)).toEqual([
      '基线 62 份',
      '排除可疑 49 份',
      '排除过快 无可排除',
    ])
  })

  it('数值结果写均值和带符号的 d', () => {
    const entry = finding('a', 'shifted')
    expect(baselineText(entry)).toBe('均值 3.00，标准差 1.01，n 40')
    expect(resultText(entry, result('exclude_flagged', 'shifted', { n: 32, mean: 3.25, d: 0.25 }))).toBe('均值 3.25（d +0.25），n 32')
    expect(resultText(entry, result('exclude_flagged', 'shifted', { n: 32, mean: 2.75, d: -0.25 }))).toBe('均值 2.75（d −0.25），n 32')
    expect(resultText(entry, result('exclude_speeding', 'not_applicable'))).toBe('没有可排除的答卷')
  })

  it('选项结果写首选项和变化最大的选项', () => {
    const options = [
      { value: '1', label: '甲', percent: 40 },
      { value: '2', label: '乙', percent: 33.3 },
    ]
    const entry: RobustnessFinding = { ...finding('p', 'changed', [], 'options'), baseline: { n: 30, top: ['甲'], options } }
    expect(baselineText(entry)).toBe('首选 甲（40.0%），n 30')
    expect(resultText(entry, result('exclude_flagged', 'changed', { n: 26, top: ['乙'], option: '甲', delta: -9.2 }))).toBe(
      '首选 乙；变化最大：甲 −9.2 个百分点，n 26',
    )
  })

  it('交叉表写 p、显著性和主要差异格', () => {
    const entry: RobustnessFinding = {
      ...finding('crosstab:g:c', 'weakened', [], 'crosstab'),
      baseline: {
        n: 60,
        pValue: 0.0098,
        significant: true,
        cramersV: 0.333,
        cell: { row: 'x', column: 'p', rowLabel: '甲组', columnLabel: '满意', count: 20, residual: 2.58 },
      },
    }
    expect(baselineText(entry)).toBe('p 0.010，显著，V 0.333；主要差异格 甲组 × 满意（残差 +2.58），n 60')
    expect(resultText(entry, result('exclude_flagged', 'weakened', { n: 52, pValue: 0.126, significant: false, residual: 1.53 }))).toBe(
      'p 0.126，不显著，残差 +1.53，n 52',
    )
  })

  it('相关写带符号的 r 和校正后的 p', () => {
    const entry: RobustnessFinding = {
      ...finding('correlation:时长~天数', 'weakened', [], 'correlation'),
      baseline: { n: 30, method: 'pearson', r: 0.956, pAdjusted: 0.0001, significant: true },
    }
    expect(baselineText(entry)).toBe('r +0.96，校正后 p < 0.001，显著，n 30')
    expect(resultText(entry, result('exclude_flagged', 'weakened', { n: 20, r: 0, pAdjusted: 1, significant: false }))).toBe(
      'r 0.00，校正后 p 1.000，不显著，n 20',
    )
    expect(resultText(entry, result('exclude_speeding', 'insufficient', { n: 5, r: -0.35, pAdjusted: null, significant: false }))).toBe(
      'r −0.35，不到 10 份，不报 p，n 5',
    )
  })

  it('组间比较写 p、显著性和基线两组的均值差', () => {
    const entry: RobustnessFinding = {
      ...finding('compare:组:满意', 'reversed', [], 'compare'),
      baseline: {
        n: 64,
        pValue: 0.0004,
        significant: true,
        method: 'welch_t',
        effect: { kind: 'd', value: 0.95, magnitude: 'large' },
        contrast: { from: '1', to: '2', fromLabel: '甲组', toLabel: '乙组', difference: 1.75, ciLow: 0.8, ciHigh: 2.7 },
      },
    }
    expect(baselineText(entry)).toBe('p < 0.001，显著；乙组 − 甲组 = 1.75，n 64')
    expect(resultText(entry, result('exclude_flagged', 'reversed', { n: 24, pValue: 0.0001, significant: true, difference: -2 }))).toBe(
      'p < 0.001，显著，均值差 −2.00，n 24',
    )
    expect(resultText(entry, result('exclude_speeding', 'insufficient', { n: 20, pValue: null }))).toBe('无法检验，n 20')
  })
})

describe('样本构成（背景题）', () => {
  const options = [
    { value: '3', label: '大三', percent: 40 },
    { value: '4', label: '大四', percent: 25 },
  ]
  const grade: RobustnessFinding = {
    ...finding('summary:年级', 'changed', [
      result('exclude_flagged', 'stable', { top: ['大三'], option: '大四', delta: 1.2 }),
      result('channel:朋友圈', 'shifted', { n: 25, top: ['大三'], option: '大四', delta: 6.0 }),
      result('channel:课程群', 'changed', { n: 35, top: ['大四'], option: '大三', delta: -14.3 }),
    ]),
    kind: 'options',
    baseline: { n: 80, top: ['大三'], options },
  }

  it('总结句只数结论，背景题另外说一句', () => {
    expect(summarySentence(report([stable('a')], ['ok', 'ok'], [grade]))).toBe('1 项结果在各种条件下都稳定。另有 1 项背景题单独列在“样本构成”。')
  })

  it('不用警示说法和警告色', () => {
    expect(COMPOSITION_LABELS.changed).toBe('构成差异较大')
    expect(compositionTone('changed')).toBe('info')
    expect(compositionTone('stable')).toBe('muted')
    expect(compositionTone('insufficient')).toBe('muted')
  })

  it('写出差异最大的条件，没有差异时写基线', () => {
    const withChannels: RobustnessReport = {
      ...report([], ['ok', 'ok'], [grade]),
      scenarios: [
        { id: 'channel:朋友圈', label: '来源：朋友圈', n: 25, excluded: 55, status: 'ok', note: null },
        { id: 'channel:课程群', label: '来源：课程群', n: 35, excluded: 45, status: 'ok', note: null },
      ],
    }
    expect(worstResult(grade)?.scenario).toBe('channel:课程群')
    expect(compositionText(withChannels, grade)).toEqual({ base: '大三 40.0%、大四 25.0%，n 80', change: '来源：课程群，大三 −14.3 个百分点，n 35' })
    const steady: RobustnessFinding = { ...grade, overall: 'stable', results: [result('exclude_flagged', 'stable')] }
    expect(worstResult(steady)).toBeUndefined()
    expect(compositionText(withChannels, steady)).toEqual({ base: '大三 40.0%、大四 25.0%，n 80', change: null })
    const age: RobustnessFinding = finding('summary:年龄', 'shifted', [result('channel:课程群', 'shifted', { n: 35, mean: 3.3, d: 0.3 })])
    expect(compositionText(withChannels, age)).toEqual({ base: '均值 3.00，标准差 1.01，n 40', change: '来源：课程群，均值 3.30（d +0.30），n 35' })
  })
})

describe('解读里的体检标签', () => {
  const robustness = {
    'summary:a': { overall: 'stable' as const, scenarios: [{ label: '排除可疑答卷', verdict: 'stable' as const }] },
    'summary:b': {
      overall: 'weakened' as const,
      scenarios: [
        { label: '排除可疑答卷', verdict: 'weakened' as const },
        { label: '排除答题过快', verdict: 'stable' as const },
      ],
    },
    'summary:c': { overall: 'insufficient' as const, scenarios: [{ label: '排除可疑答卷', verdict: 'insufficient' as const }] },
  }

  it('依据里有不稳定的结果才标记，样本不足不算', () => {
    expect(claimIsUnstable(['summary:a'], robustness)).toBe(false)
    expect(claimIsUnstable(['summary:c'], robustness)).toBe(false)
    expect(claimIsUnstable(['summary:a', 'summary:b'], robustness)).toBe(true)
    expect(claimIsUnstable(['summary:b'], undefined)).toBe(false)
  })

  it('列出变化的条件', () => {
    expect(unstableScenarios(['summary:a', 'summary:b'], robustness)).toEqual(['排除可疑答卷'])
  })
})
