import { describe, expect, it } from 'vitest'
import type { InsightClaim } from '@/api/ai'
import type { CompareResult, CorrelationResult, CrosstabResult, SummaryResult } from '@/api/analysis'
import { renderHtml } from '@/components/ui/testing'
import EvidenceDrawer from './EvidenceDrawer.vue'

const results = [
  {
    id: 'summary:Q1',
    itemId: 'i1',
    code: 'Q1',
    type: 'single_choice',
    title: '你的年级',
    total: 50,
    answered: 48,
    skipped: 2,
    options: [
      { value: '1', label: '大一', count: 30, percent: 62.5 },
      { value: '2', label: '大二', count: 18, percent: 37.5 },
    ],
  },
] as SummaryResult[]

const table: CrosstabResult = {
  id: 'crosstab:Q1:Q2',
  rowCode: 'Q1',
  columnCode: 'Q2',
  n: 40,
  rows: [{ value: '1', label: '大一' }],
  columns: [{ value: 'y', label: '是' }],
  cells: [{ row: '1', column: 'y', count: 40, rowPercent: 100 }],
  chiSquare: 4.2,
  df: 1,
  pValue: 0.04,
  significant: true,
  lowExpected: false,
}

const claim: InsightClaim = { text: '大一学生占 62.5%。', evidence: ['summary:Q1', 'crosstab:Q1:Q2', 'summary:Q9'], status: 'verified', problems: [] }

describe('结论溯源抽屉', () => {
  it('列出结论引用的每项统计，数字来自页面数据', async () => {
    const { body } = await renderHtml(EvidenceDrawer, { modelValue: true, claim, focusId: 'crosstab:Q1:Q2', results, crosstab: table, n: 48 })
    expect(body).toContain('大一学生占 62.5%。')
    expect(body).toContain('你的年级')
    expect(body).toContain('62.5%')
    expect(body).toContain('4.200')
    expect(body).toContain('0.040')
    expect(body).toContain('当前页面上找不到这项统计结果')
    // 两项能定位，找不到的那项没有定位按钮；焦点落在用户点的那一项上。
    expect(body.match(/在页面上查看/g)).toHaveLength(2)
    expect(body.match(/data-autofocus/g)).toHaveLength(1)
  })

  it('组间比较列出各组均值、检验和效应量', async () => {
    const comparison: CompareResult = {
      id: 'compare:实验分组:推荐度',
      type: 'compare',
      groupCode: '实验分组',
      groupLabel: '实验分组',
      outcome: '推荐度',
      outcomeLabel: '推荐程度',
      randomized: true,
      total: 62,
      n: 49,
      groups: [
        { value: 'A', label: '正向表述', n: 25, mean: 6.4, sd: 2.93, ciLow: 5.19, ciHigh: 7.61, tested: true },
        { value: 'B', label: '负向表述', n: 24, mean: 5.38, sd: 3.39, ciLow: 3.94, ciHigh: 6.81, tested: true },
      ],
      method: 'welch_t',
      statistic: 1.131,
      df: 45.45,
      df1: null,
      df2: null,
      pValue: 0.264,
      significant: false,
      effect: { kind: 'd', value: 0.32, magnitude: 'small' },
      contrast: { from: 'B', to: 'A', fromLabel: '负向表述', toLabel: '正向表述', difference: 1.03, ciLow: -0.8, ciHigh: 2.85 },
      posthoc: [],
      lowN: false,
      notes: [],
    }
    const compareClaim: InsightClaim = { text: '两组推荐度差异不显著。', evidence: ['compare:实验分组:推荐度'], status: 'verified', problems: [] }
    const { body } = await renderHtml(EvidenceDrawer, {
      modelValue: true,
      claim: compareClaim,
      focusId: 'compare:实验分组:推荐度',
      results,
      crosstab: null,
      comparison,
      n: 62,
    })
    expect(body).toContain('组间比较')
    expect(body).toContain('Welch t 检验')
    expect(body).toContain('1.131')
    expect(body).toContain('0.264')
    expect(body).toContain('正向表述')
    expect(body).toContain('6.40')
    expect(body).toContain('Cohen&#39;s d = 0.32（小）')
    expect(body).toContain('正向表述 − 负向表述 = 1.03')
    expect(body).toContain('不显著')
    expect(body.match(/在页面上查看/g)).toHaveLength(1)
  })

  it('相关列出方法、r、校正后的 p，并提醒相关不等于因果', async () => {
    const correlation: CorrelationResult = {
      id: 'correlation:时长,天数',
      method: 'pearson',
      n: 10,
      variables: [
        { code: '时长', label: '每周学习几小时', kind: 'item', n: 10 },
        { code: '天数', label: '每周学习几天', kind: 'item', n: 10 },
      ],
      pairs: [{ id: 'correlation:时长~天数', a: '时长', b: '天数', n: 10, r: 0.939, strength: 'strong', p: 0.00005, pAdjusted: 0.00005, ciLow: 0.758, ciHigh: 0.986, partWhole: null }],
      notes: [],
    }
    const pairClaim: InsightClaim = { text: '学习时长和天数强正相关。', evidence: ['correlation:时长~天数'], status: 'verified', problems: [] }
    const { body } = await renderHtml(EvidenceDrawer, { modelValue: true, claim: pairClaim, focusId: 'correlation:时长~天数', results, crosstab: null, correlation, n: 10 })
    expect(body).toContain('每周学习几小时')
    expect(body).toContain('皮尔逊相关')
    expect(body).toContain('0.939')
    expect(body).toContain('Holm 校正后 p')
    expect(body).toContain('不能说明谁影响了谁')
    expect(body).not.toContain('当前页面上找不到这项统计结果')
  })

  it('关着的时候什么也不渲染', async () => {
    const { body } = await renderHtml(EvidenceDrawer, { modelValue: false, claim, focusId: null, results, crosstab: table, n: 48 })
    expect(body).not.toContain('结论依据')
  })
})
