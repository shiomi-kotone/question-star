import type { InsightClaim } from '@/api/ai'
import type { ResearchReport, ReportEntry } from '@/api/analysis'
import { plannedEvidence } from '@/plan/plan'

/** 研究报告（RES-04）的显示规则。分章由后端 ResearchReport 完成，这里只负责 AI 解读归档和说明文字。 */

export const ORIGIN_ORDER = ['scale', 'scale_degraded', 'framework', 'ai_untouched', 'ai_edited', 'self'] as const

export const ORIGIN_NAMES: Record<string, string> = {
  scale: '量表原题',
  scale_degraded: '改动后的量表题',
  framework: '参照框架自编',
  ai_untouched: 'AI 草拟未修改',
  ai_edited: 'AI 草拟后修改',
  self: '自编',
}

/** “共 9 题：量表原题 3、AI 草拟后修改 2、自编 4”，题数为 0 的来源不写。 */
export function provenanceLine(provenance: Record<string, number>): string {
  const total = ORIGIN_ORDER.reduce((sum, key) => sum + (provenance[key] ?? 0), 0)
  const parts = ORIGIN_ORDER.filter((key) => (provenance[key] ?? 0) > 0).map((key) => `${ORIGIN_NAMES[key]} ${provenance[key]}`)
  return parts.length ? `共 ${total} 题：${parts.join('、')}` : '没有需要作答的题'
}

/** 证据编号里提到的题目变量名：summary:题、summary:题.行、crosstab:行:列、compare:组:结果、correlation:甲~乙。 */
export function evidenceCodes(id: string): string[] {
  const [kind, rest = ''] = [id.slice(0, id.indexOf(':')), id.slice(id.indexOf(':') + 1)]
  if (kind === 'summary') return [rest.split('.')[0]!]
  if (kind === 'crosstab' || kind === 'compare') return rest.split(':')
  if (kind === 'correlation') return rest.split('~')
  return []
}

export interface FiledClaims {
  /** 研究问题编号 → 归到这一章的结论。 */
  byChapter: Record<string, InsightClaim[]>
  /** 引用的题都不在任何一章里（比如只引用了背景题）。 */
  other: InsightClaim[]
  /** 没有通过数字校验的结论数：不放进报告，只说明有几条。 */
  rejected: number
}

/** 通过校验的结论归到它引用的题所在的第一章；同一条结论只出现一次。 */
export function fileClaims(claims: InsightClaim[], report: ResearchReport): FiledClaims {
  const chapterOf = new Map<string, string>()
  for (const chapter of report.chapters) {
    for (const item of chapter.items) {
      if (!chapterOf.has(item.code)) chapterOf.set(item.code, chapter.id)
    }
  }
  const order = report.chapters.map((chapter) => chapter.id)
  // 引用了计划分析（RES-06）的结论归到写下这项分析的研究问题，优先于按题目归档
  const planned = plannedEvidence(report.planned ?? [])
  const filed: FiledClaims = { byChapter: {}, other: [], rejected: 0 }
  for (const claim of claims) {
    if (claim.status !== 'verified') {
      filed.rejected++
      continue
    }
    const fromPlan = claim.evidence.map((id) => planned.get(id)).find((id): id is string => !!id && order.includes(id))
    if (fromPlan) {
      ;(filed.byChapter[fromPlan] ??= []).push(claim)
      continue
    }
    const chapters = claim.evidence.flatMap(evidenceCodes).map((code) => chapterOf.get(code)).filter((id): id is string => !!id)
    const first = order.find((id) => chapters.includes(id))
    if (first) (filed.byChapter[first] ??= []).push(claim)
    else filed.other.push(claim)
  }
  return filed
}

/** 一道题在体检里用到的结果编号：题本身，矩阵题再加上每一行。 */
export function resultIds(entry: ReportEntry, report: ResearchReport): string[] {
  if (!entry.resultId) return []
  const result = report.results[entry.resultId]
  return [entry.resultId, ...(result?.rows ?? []).map((row) => row.id)]
}
