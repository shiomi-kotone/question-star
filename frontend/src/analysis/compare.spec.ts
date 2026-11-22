import { describe, expect, it } from 'vitest'
import type { CompareGroupVariable, CompareOutcomeVariable, CompareResult } from '@/api/analysis'
import {
  chartDescription,
  chartDomain,
  chartPosition,
  chartTicks,
  compareVerdict,
  contrastText,
  dfText,
  effectText,
  groupOptionLabel,
  groupOutcomes,
  methodLabel,
  outcomeOptionLabel,
  sortGroupVariables,
  statisticLabel,
  untestedReason,
} from './compare'

const twoGroups: CompareResult = {
  id: 'compare:实验分组:依赖度得分',
  type: 'compare',
  groupCode: '实验分组',
  groupLabel: '实验分组',
  outcome: '依赖度得分',
  outcomeLabel: '依赖度得分',
  randomized: true,
  total: 62,
  n: 49,
  groups: [
    { value: 'A', label: '正向表述', n: 25, mean: 3.21, sd: 0.88, ciLow: 2.85, ciHigh: 3.57, tested: true },
    { value: 'B', label: '负向表述', n: 24, mean: 3.56, sd: 0.95, ciLow: 3.16, ciHigh: 3.96, tested: true },
  ],
  method: 'welch_t',
  statistic: 1.336,
  df: 46.6,
  df1: null,
  df2: null,
  pValue: 0.188,
  significant: false,
  effect: { kind: 'd', value: 0.38, magnitude: 'small' },
  contrast: { from: 'A', to: 'B', fromLabel: '正向表述', toLabel: '负向表述', difference: 0.35, ciLow: -0.18, ciHigh: 0.88 },
  posthoc: [],
  lowN: false,
  notes: ['13 份答卷没有分组或没有回答这一项，不参与比较。'],
}

describe('组间比较的文案', () => {
  it('写出检验方法、统计量和自由度', () => {
    expect(methodLabel('welch_t')).toBe('Welch t 检验')
    expect(methodLabel('anova')).toBe('单因素方差分析（假设各组方差相等）')
    expect(methodLabel(null)).toBe('—')
    expect(statisticLabel('welch_t')).toBe('t')
    expect(statisticLabel('welch_anova')).toBe('F')
    expect(dfText(twoGroups)).toBe('46.60')
    expect(dfText({ method: 'welch_anova', df: null, df1: 2, df2: 13.51 })).toBe('2, 13.51')
    expect(dfText({ method: null, df: null, df1: null, df2: null })).toBe('—')
  })

  it('效应量和均值差', () => {
    expect(effectText(twoGroups.effect)).toBe("Cohen's d = 0.38（小）")
    expect(effectText({ kind: 'eta_squared', value: 0.42, magnitude: 'large' })).toBe('η² = 0.420（大）')
    expect(effectText(null)).toBe('—')
    expect(contrastText(twoGroups.contrast)).toBe('负向表述 − 正向表述 = 0.35，95% CI [-0.18, 0.88]')
    expect(contrastText({ ...twoGroups.contrast!, ciLow: null, ciHigh: null })).toBe('负向表述 − 正向表述 = 0.35')
  })

  it('只有随机分组的显著差异才能归因于分组条件', () => {
    expect(compareVerdict({ method: 'welch_t', significant: true, randomized: true })).toContain('可以归因于分组条件')
    const observational = compareVerdict({ method: 'welch_t', significant: true, randomized: false })
    expect(observational).toContain('不代表因果')
    expect(observational).not.toMatch(/归因|导致|证明/)
    expect(compareVerdict({ method: 'welch_anova', significant: false, randomized: true })).toContain('不显著')
    expect(compareVerdict({ method: null, significant: false, randomized: true })).toBe('无法做检验，原因见下方说明。')
  })

  it('说明哪些组不参与检验', () => {
    expect(untestedReason({ n: 0, tested: false })).toBe('没有答卷')
    expect(untestedReason({ n: 1, tested: false })).toBe('不足 2 份，不参与检验')
    expect(untestedReason({ n: 5, tested: true })).toBe('')
  })
})

describe('变量下拉框', () => {
  const groups: CompareGroupVariable[] = [
    { code: '年级', label: '你目前的年级是？', kind: 'item' },
    { code: '来源', label: '来源', kind: 'hidden' },
    { code: '实验分组', label: '实验分组', kind: 'random' },
  ]

  it('随机分组排在最前，并标明变量类型', () => {
    expect(sortGroupVariables(groups).map((entry) => entry.code)).toEqual(['实验分组', '年级', '来源'])
    expect(groups.map(groupOptionLabel)).toEqual(['年级 · 你目前的年级是？', '来源（隐藏字段）', '实验分组（随机分组）'])
  })

  it('数值结果按类型分组，空的类型不列出', () => {
    const outcomes: CompareOutcomeVariable[] = [
      { id: 'scale:sus:total', label: 'SUS · 总分', kind: 'scale' },
      { id: '推荐度', label: '推荐程度', kind: 'item' },
      { id: '依赖度.a', label: '依赖程度 · 先问 AI', kind: 'matrix_row' },
    ]
    expect(groupOutcomes(outcomes).map((part) => [part.label, part.entries.map((entry) => entry.id)])).toEqual([
      ['题目', ['推荐度']],
      ['矩阵行', ['依赖度.a']],
      ['量表分数', ['scale:sus:total']],
    ])
    expect(outcomes.map(outcomeOptionLabel)).toEqual(['SUS · 总分', '推荐度 · 推荐程度', '依赖度.a · 依赖程度 · 先问 AI'])
  })
})

describe('均值图', () => {
  it('横轴从最小的置信下限到最大的置信上限，两边留 5%', () => {
    const domain = chartDomain(twoGroups.groups)!
    expect(domain.min).toBeCloseTo(2.85 - 1.11 * 0.05)
    expect(domain.max).toBeCloseTo(3.96 + 1.11 * 0.05)
  })

  it('没有区间时用均值，全部相同时两边各留 0.5，没有数值时为 null', () => {
    expect(chartDomain([{ mean: 3, ciLow: null, ciHigh: null }])).toEqual({ min: 2.5, max: 3.5 })
    expect(chartDomain([{ mean: null, ciLow: null, ciHigh: null }])).toBeNull()
  })

  it('位置落在绘图区内，超出范围的值贴边', () => {
    const domain = { min: 0, max: 10 }
    expect(chartPosition(0, domain)).toBe(4)
    expect(chartPosition(10, domain)).toBe(96)
    expect(chartPosition(5, domain)).toBe(50)
    expect(chartPosition(20, domain)).toBe(96)
  })

  it('刻度取 1、2、5 的倍数', () => {
    expect(chartTicks({ min: 0, max: 10 }).map((tick) => tick.label)).toEqual(['0', '2', '4', '6', '8', '10'])
    expect(chartTicks({ min: 2.79, max: 4.01 }).map((tick) => tick.label)).toEqual(['3.0', '3.5', '4.0'])
    expect(chartTicks({ min: 1, max: 1 })).toEqual([])
  })

  it('给读屏软件的说明写出每组均值和区间', () => {
    expect(chartDescription(twoGroups)).toBe(
      '依赖度得分按实验分组分组的均值图。正向表述 均值 3.21，95% 置信区间 2.85 到 3.57；负向表述 均值 3.56，95% 置信区间 3.16 到 3.96。',
    )
  })
})
