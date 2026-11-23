import { describe, expect, it } from 'vitest'
import type { InsightClaim } from '@/api/ai'
import type { ResearchReport, ReportEntry } from '@/api/analysis'
import { evidenceCodes, fileClaims, provenanceLine, resultIds } from './report'

function entry(code: string): ReportEntry {
  return { code, title: code, type: 'likert', resultId: `summary:${code}`, origin: 'self', originLabel: '自编', whyAsked: null }
}

const report = {
  chapters: [
    { id: 'rq1', text: '依赖和年级', analysisPlan: null, items: [entry('依赖'), entry('场景')] },
    { id: 'rq2', text: '场景', analysisPlan: null, items: [entry('场景'), entry('矩阵')] },
  ],
  results: { 'summary:矩阵': { id: 'summary:矩阵', rows: [{ id: 'summary:矩阵.a' }, { id: 'summary:矩阵.b' }] } },
} as unknown as ResearchReport

function claim(text: string, evidence: string[], status: InsightClaim['status'] = 'verified'): InsightClaim {
  return { text, evidence, status, problems: [] }
}

describe('研究报告', () => {
  it('题目来源一句话，零题的不写', () => {
    expect(provenanceLine({ scale: 3, scale_degraded: 0, framework: 0, ai_untouched: 0, ai_edited: 2, self: 4 })).toBe('共 9 题：量表原题 3、AI 草拟后修改 2、自编 4')
    expect(provenanceLine({})).toBe('没有需要作答的题')
  })

  it('从证据编号里取出题目', () => {
    expect(evidenceCodes('summary:依赖')).toEqual(['依赖'])
    expect(evidenceCodes('summary:矩阵.a')).toEqual(['矩阵'])
    expect(evidenceCodes('crosstab:年级:依赖')).toEqual(['年级', '依赖'])
    expect(evidenceCodes('compare:组:满意')).toEqual(['组', '满意'])
    expect(evidenceCodes('correlation:时长~天数')).toEqual(['时长', '天数'])
  })

  it('通过校验的结论归到引用的题所在的第一章，没通过的只计数', () => {
    const filed = fileClaims(
      [
        claim('依赖偏高', ['summary:依赖']),
        claim('场景集中在写作业', ['summary:场景']),
        claim('矩阵 a 行最高', ['summary:矩阵.a']),
        claim('年级差异', ['crosstab:年级:性别']),
        claim('数字对不上', ['summary:依赖'], 'rejected'),
      ],
      report,
    )
    // “场景”在两章都有，归到第一章
    expect(filed.byChapter.rq1!.map((c) => c.text)).toEqual(['依赖偏高', '场景集中在写作业'])
    expect(filed.byChapter.rq2!.map((c) => c.text)).toEqual(['矩阵 a 行最高'])
    expect(filed.other.map((c) => c.text)).toEqual(['年级差异'])
    expect(filed.rejected).toBe(1)
  })

  it('引用了计划分析的结论归到写下这项分析的研究问题', () => {
    const withPlan = {
      ...report,
      planned: [
        { rq: 'rq2', type: 'crosstab', resultId: 'crosstab:场景:依赖', error: null, spec: { variables: [] } },
        { rq: 'rq2', type: 'correlation', resultId: 'correlation:依赖,时长', error: null, spec: { variables: ['依赖', '时长'] } },
      ],
    } as unknown as ResearchReport
    const filed = fileClaims([claim('场景和依赖有关', ['crosstab:场景:依赖']), claim('依赖和时长正相关', ['correlation:时长~依赖'])], withPlan)
    // 按题目会归到 rq1（“场景”“依赖”都在第一章），按计划归到 rq2
    expect(filed.byChapter.rq2!.map((c) => c.text)).toEqual(['场景和依赖有关', '依赖和时长正相关'])
    expect(filed.byChapter.rq1).toBeUndefined()
  })

  it('矩阵题的体检结果包括每一行', () => {
    expect(resultIds(entry('矩阵'), report)).toEqual(['summary:矩阵', 'summary:矩阵.a', 'summary:矩阵.b'])
    expect(resultIds({ ...entry('备注'), resultId: null }, report)).toEqual([])
  })
})
