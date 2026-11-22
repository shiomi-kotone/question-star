import { describe, expect, it } from 'vitest'
import type { CompareResult, CrosstabResult, SummaryResult } from '@/api/analysis'
import { aiBlockReason } from '@/api/ai'
import { addItem, createDefinition } from '@/editor/operations'
import { classifiableItems, classificationSummary, confirmedFor, frameworkSlug, setFramework } from './classification'
import type { CorrelationResult } from '@/api/analysis'
import { COMPARE_ANCHOR, CORRELATION_ANCHOR, CROSSTAB_ANCHOR, evidenceAnchor, resolveEvidence } from './evidence'

describe('AI 可用状态', () => {
  it('关闭优先于没有密钥', () => {
    expect(aiBlockReason({ enabled: false, available: false })).toBe('AI 功能已关闭')
    expect(aiBlockReason({ enabled: true, available: false })).toBe('还没有配置模型密钥')
    expect(aiBlockReason({ enabled: true, available: true })).toBe('')
  })
})

describe('解读依据定位', () => {
  const results = [{ id: 'summary:M', rows: [{ id: 'summary:M.a' }] }, { id: 'summary:Q1' }] as unknown as SummaryResult[]

  it('交叉分析定位到交叉分析区', () => {
    expect(evidenceAnchor('crosstab:Q1:Q2', results)).toBe(CROSSTAB_ANCHOR)
  })

  it('组间比较定位到组间比较区', () => {
    expect(evidenceAnchor('compare:实验分组:满意', results)).toBe(COMPARE_ANCHOR)
  })

  it('相关定位到相关分析区，只认页面上正显示的矩阵里的那一对', () => {
    expect(evidenceAnchor('correlation:时长~天数', results)).toBe(CORRELATION_ANCHOR)
    const matrix = {
      id: 'correlation:时长,天数',
      method: 'pearson',
      n: 10,
      variables: [],
      pairs: [{ id: 'correlation:时长~天数', a: '时长', b: '天数', n: 10, r: 0.939, partWhole: null }],
      notes: [],
    } as CorrelationResult
    expect(resolveEvidence('correlation:时长~天数', [], null, null, matrix)).toMatchObject({ kind: 'correlation', anchor: CORRELATION_ANCHOR })
    expect(resolveEvidence('correlation:时长~压力', [], null, null, matrix).kind).toBe('missing')
    expect(resolveEvidence('correlation:时长~天数', [], null, null, null).kind).toBe('missing')
  })

  it('矩阵的行定位到所在的题，其他用自身', () => {
    expect(evidenceAnchor('summary:M.a', results)).toBe('summary:M')
    expect(evidenceAnchor('summary:Q1', results)).toBe('summary:Q1')
  })
})

describe('解读依据溯源', () => {
  const question = { id: 'summary:Q1', code: 'Q1', title: '年级', answered: 12 } as unknown as SummaryResult
  const matrix = { id: 'summary:M', code: 'M', title: '满意度', rows: [{ id: 'summary:M.a', label: '食堂', answered: 9, options: [] }] } as unknown as SummaryResult
  const table = { id: 'crosstab:Q1:Q2', rowCode: 'Q1', columnCode: 'Q2', n: 40 } as unknown as CrosstabResult

  it('分题统计直接对应到题卡', () => {
    const found = resolveEvidence('summary:Q1', [question, matrix], table)
    expect(found).toMatchObject({ kind: 'question', anchor: 'summary:Q1' })
    expect(found.kind === 'question' && found.result.answered).toBe(12)
  })

  it('矩阵的行带上所在的题，定位到题卡', () => {
    const found = resolveEvidence('summary:M.a', [question, matrix], table)
    expect(found).toMatchObject({ kind: 'matrix-row', anchor: 'summary:M' })
    expect(found.kind === 'matrix-row' && [found.question.title, found.row.label, found.row.answered]).toEqual(['满意度', '食堂', 9])
  })

  it('交叉分析只认页面上正显示的那张表', () => {
    expect(resolveEvidence('crosstab:Q1:Q2', [], table)).toMatchObject({ kind: 'crosstab', anchor: CROSSTAB_ANCHOR })
    expect(resolveEvidence('crosstab:Q1:Q3', [], table).kind).toBe('missing')
    expect(resolveEvidence('crosstab:Q1:Q2', [], null).kind).toBe('missing')
  })

  it('组间比较只认页面上正显示的那个比较', () => {
    const comparison = { id: 'compare:组:满意', n: 30 } as unknown as CompareResult
    expect(resolveEvidence('compare:组:满意', [], table, comparison)).toMatchObject({ kind: 'compare', anchor: COMPARE_ANCHOR })
    expect(resolveEvidence('compare:组:推荐', [], table, comparison).kind).toBe('missing')
    expect(resolveEvidence('compare:组:满意', [], table).kind).toBe('missing')
  })

  it('页面上没有的编号标为找不到，不猜', () => {
    expect(resolveEvidence('summary:Q9', [question, matrix], table)).toEqual({ kind: 'missing', id: 'summary:Q9' })
  })
})

describe('框架归类', () => {
  it('保存和清除框架时不影响其他扩展', () => {
    const definition = createDefinition('测试', 'survey')
    definition.extensions = { 'pkg.research': { a: 1 } }
    setFramework(definition, 'seeq')
    expect(frameworkSlug(definition)).toBe('seeq')
    setFramework(definition, '')
    expect(definition.extensions).toEqual({ 'pkg.research': { a: 1 } })
  })

  it('量表原题和说明文字不参与归类', () => {
    const definition = createDefinition('测试', 'survey')
    addItem(definition, 'b_1', { type: 'number', title: '普通题' })
    addItem(definition, 'b_1', { type: 'note', title: '说明' }, undefined, false)
    addItem(definition, 'b_1', { type: 'single_choice', title: '原题', origin: { type: 'scale', scaleId: 's' } })
    expect(classifiableItems(definition).map((item) => item.title)).toEqual(['普通题'])
  })

  it('建议和其他框架的归类不算已确认', () => {
    const definition = createDefinition('测试', 'survey')
    const item = addItem(definition, 'b_1', { type: 'number', title: '题', classification: { framework: 'a', dimension: 'x', status: 'suggested' } })
    expect(confirmedFor(item, 'a')).toBeNull()
    item.classification = { framework: 'b', dimension: 'x', status: 'confirmed' }
    expect(confirmedFor(item, 'a')).toBeNull()
  })

  it('按维度统计题数和正反向', () => {
    const definition = createDefinition('测试', 'survey')
    const add = (dimension: string, direction: 'positive' | 'reverse') =>
      addItem(definition, 'b_1', { type: 'number', title: '题', classification: { framework: 'f', dimension, direction, status: 'confirmed' } })
    add('x', 'positive')
    add('x', 'reverse')
    add('y', 'reverse')
    add('gone', 'positive')
    addItem(definition, 'b_1', { type: 'number', title: '未归类' })
    expect(classificationSummary(classifiableItems(definition), 'f', ['x', 'y', 'z'])).toEqual({
      byDimension: {
        x: { total: 2, positive: 1, reverse: 1 },
        y: { total: 1, positive: 0, reverse: 1 },
        z: { total: 0, positive: 0, reverse: 0 },
      },
      unclassified: 2,
    })
  })
})
