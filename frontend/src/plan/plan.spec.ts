import { describe, expect, it } from 'vitest'
import type { PlannedEntry } from '@/api/analysis'
import { describePlan, emptyForm, formProblem, originText, planKey, plannedEvidence, plannedRobustnessIds, plannedSummary, toAnalysis } from './plan'

const labels: Record<string, string> = { 年级: '你的年级', 专注: '我能专注', 坚持: '我能坚持' }
const labelOf = (code: string) => labels[code] ?? code

function entry(patch: Partial<PlannedEntry>): PlannedEntry {
  return {
    rq: 'rq1',
    type: 'crosstab',
    key: 'crosstab:年级:专注',
    resultId: 'crosstab:年级:专注',
    label: '交叉分析：你的年级 × 我能专注',
    spec: { row: '年级', column: '专注', group: null, outcome: null, variables: [], method: null },
    origin: { declaredIn: 1, responsesBefore: 0, preregistered: true },
    result: null,
    error: null,
    ...patch,
  }
}

describe('计划分析的表单', () => {
  it('文字和后端一致', () => {
    expect(describePlan({ type: 'crosstab', row: '年级', column: '专注' }, labelOf)).toBe('交叉分析：你的年级 × 我能专注')
    expect(describePlan({ type: 'compare', group: '年级', outcome: '专注' }, labelOf)).toBe('组间比较：按你的年级比较我能专注')
    expect(describePlan({ type: 'correlation', variables: ['专注', '坚持'] }, labelOf)).toBe('相关分析：我能专注、我能坚持')
    expect(planKey({ type: 'correlation', variables: ['专注', '坚持'] })).toBe('correlation:专注,坚持|auto')
    expect(planKey({ type: 'correlation', variables: ['专注', '坚持'], method: 'spearman' })).toBe('correlation:专注,坚持|spearman')
  })

  it('表单缺什么、是否重复', () => {
    const form = emptyForm('crosstab')
    expect(formProblem(form, [])).toBe('选好行和列两个变量')
    expect(formProblem({ ...form, row: '年级', column: '年级' }, [])).toBe('行和列不能是同一个变量')
    expect(formProblem({ ...form, row: '年级', column: '专注' }, [])).toBeNull()
    expect(formProblem({ ...form, row: '年级', column: '专注' }, [{ type: 'crosstab', row: '年级', column: '专注' }])).toBe('这项分析已经在计划里了')
    expect(formProblem({ ...emptyForm('compare'), group: '年级' }, [])).toBe('选好分组变量和数值结果')
    expect(formProblem({ ...emptyForm('correlation'), variables: ['专注'] }, [])).toBe('至少选两个数值结果')
  })

  it('方法选“自动”时不写进问卷', () => {
    expect(toAnalysis({ ...emptyForm('correlation'), variables: ['专注', '坚持'] })).toEqual({ type: 'correlation', variables: ['专注', '坚持'] })
    expect(toAnalysis({ ...emptyForm('correlation'), variables: ['专注', '坚持'], method: 'pearson' })).toEqual({
      type: 'correlation',
      variables: ['专注', '坚持'],
      method: 'pearson',
    })
    expect(toAnalysis({ ...emptyForm('compare'), group: '年级', outcome: '专注', row: '多余' })).toEqual({ type: 'compare', group: '年级', outcome: '专注' })
  })
})

describe('报告里的计划分析', () => {
  it('写下的时间：预先计划还是探索性分析', () => {
    expect(originText({ declaredIn: 1, responsesBefore: 0, preregistered: true })).toBe('发布前写下，属于预先计划的分析')
    expect(originText({ declaredIn: 2, responsesBefore: 0, preregistered: true })).toContain('那时还没有答卷')
    expect(originText({ declaredIn: 3, responsesBefore: 8, preregistered: false })).toBe('第 3 版才写下，那时已有 8 份答卷，属于探索性分析，引用时要说明')
    expect(originText(null)).toBe('没查到写下的版本')
  })

  it('AI 结论按证据编号归到计划这项分析的研究问题', () => {
    const map = plannedEvidence([
      entry({ rq: 'rq1' }),
      entry({ rq: 'rq2', type: 'correlation', resultId: 'correlation:专注,坚持', spec: { row: null, column: null, group: null, outcome: null, variables: ['专注', '坚持'], method: null } }),
      entry({ rq: 'rq3', resultId: 'compare:年级:坚持', type: 'compare', error: '写错了' }),
    ])
    expect(map.get('crosstab:年级:专注')).toBe('rq1')
    expect(map.get('correlation:专注~坚持')).toBe('rq2')
    expect(map.get('correlation:坚持~专注')).toBe('rq2')
    expect(map.has('compare:年级:坚持')).toBe(false)
  })

  it('组间比较无法检验时写出后端给的原因', () => {
    const compare = entry({
      type: 'compare',
      result: { method: null, n: 4, notes: ['“大二”组只有 1 份答卷，不参与检验。', '每组内的回答都完全相同（标准差为 0），无法检验。'] } as never,
    })
    expect(plannedSummary(compare)).toBe('n = 4，无法做检验：每组内的回答都完全相同（标准差为 0），无法检验。')
  })

  it('一句话结果', () => {
    const crosstab = entry({
      result: { id: 'crosstab:年级:专注', rowCode: '年级', columnCode: '专注', n: 8, rows: [], columns: [], cells: [], chiSquare: 3.2, df: 4, pValue: 0.525, significant: false, lowExpected: true, cramersV: 0.63 },
    })
    expect(plannedSummary(crosstab)).toBe("n = 8，χ²(4) = 3.20，p = 0.525，Cramér's V = 0.63；不显著。")
    expect(plannedSummary(entry({ error: '“感受”不是单值分类变量' }))).toBe('“感受”不是单值分类变量')
    const correlation = entry({
      type: 'correlation',
      result: {
        id: 'correlation:专注,坚持',
        method: 'spearman',
        n: 8,
        variables: [],
        notes: [],
        pairs: [{ id: 'correlation:专注~坚持', a: '专注', b: '坚持', n: 8, r: 0.1, pAdjusted: 0.8, partWhole: null }],
      },
    })
    expect(plannedSummary(correlation)).toBe('斯皮尔曼等级相关，共 1 对，Holm 校正后显著 0 对（参与检验 1 对）。')
    const small = { ...correlation, result: { ...(correlation.result as object), pairs: [{ id: 'correlation:专注~坚持', a: '专注', b: '坚持', n: 8, r: 0.1, partWhole: null }] } } as PlannedEntry
    expect(plannedSummary(small)).toContain('都没有做显著性检验')
    expect(plannedRobustnessIds(correlation)).toEqual(['correlation:专注~坚持'])
    expect(plannedRobustnessIds(crosstab)).toEqual(['crosstab:年级:专注'])
  })
})
