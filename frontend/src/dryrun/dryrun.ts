import type { DryRunFinding, DryRunItem, DryRunReport, DryRunSeverity } from '@/api/dryrun'

/**
 * 发布前空跑（CHK-18）的文案。判定都由后端给出，这里只负责怎么说、按什么顺序摆。
 */

export const SEVERITY_LABELS: Record<DryRunSeverity, string> = {
  error: '程序出错',
  warning: '要看一下',
  info: '提示',
}

/** 对应 tokens.css 的语义色。 */
export function severityTone(severity: DryRunSeverity): 'danger' | 'warning' | 'info' {
  return severity === 'error' ? 'danger' : severity === 'warning' ? 'warning' : 'info'
}

/** 要处理的发现（出错和要看一下）和只是提示的分开放。 */
export function splitFindings(findings: DryRunFinding[]): { attention: DryRunFinding[]; notes: DryRunFinding[] } {
  return {
    attention: findings.filter((finding) => finding.severity !== 'info'),
    notes: findings.filter((finding) => finding.severity === 'info'),
  }
}

export function collectedCount(report: Pick<DryRunReport, 'outcomes'>): number {
  return report.outcomes.submitted + report.outcomes.flagged
}

/** 报告最上面的一句话。 */
export function verdictSentence(report: Pick<DryRunReport, 'count' | 'outcomes' | 'findings' | 'analysis' | 'export'>): string {
  const attention = report.findings.filter((finding) => finding.severity !== 'info').length
  if (attention > 0) return `发现 ${attention} 个需要看一下的问题。`
  const collected = collectedCount(report)
  if (collected === 0) return '没有一份模拟答卷完成。'
  const pipeline = report.analysis.ok && report.export.ok ? '，统计和导出都跑通了' : ''
  return `${report.count} 份模拟答卷里 ${collected} 份完成${pipeline}，没有发现问题。`
}

/** 结果条：完成 · 可疑 · 拒绝同意 · 卡住，为 0 的可疑、拒绝、卡住不列。 */
export function outcomeStrip(report: Pick<DryRunReport, 'outcomes'>): Array<{ key: string; label: string; count: number }> {
  const { submitted, flagged, declined, stuck } = report.outcomes
  const entries = [
    { key: 'submitted', label: '正常完成', count: submitted },
    { key: 'flagged', label: '可疑', count: flagged },
    { key: 'declined', label: '拒绝知情同意', count: declined },
    { key: 'stuck', label: '卡住', count: stuck },
  ]
  return entries.filter((entry) => entry.key === 'submitted' || entry.count > 0)
}

/** 题目覆盖表：没出现过的排最前，然后按被拒次数从多到少，其余保持问卷顺序。 */
export function sortItems(items: DryRunItem[]): DryRunItem[] {
  return items
    .map((item, index) => ({ item, index }))
    .sort((a, b) => rank(a.item) - rank(b.item) || b.item.rejected - a.item.rejected || a.index - b.index)
    .map((entry) => entry.item)
}

function rank(item: DryRunItem): number {
  if (item.shown === 0) return 0
  return item.rejected > 0 ? 1 : 2
}

/** “甲组 40 份 / 乙组 39 份”。 */
export function armsText(arms: Array<{ label: string; count?: number; n?: number }>): string {
  return arms.map((arm) => `${arm.label} ${arm.count ?? arm.n ?? 0} 份`).join(' / ')
}

/** 导出的一句话：“导出 78 行 × 14 列”。 */
export function exportText(report: Pick<DryRunReport, 'export'>): string {
  if (!report.export.ok) return `导出失败：${report.export.error ?? '未知原因'}`
  return `导出 ${report.export.rows ?? 0} 行 × ${report.export.columns?.length ?? 0} 列`
}

export function analysisText(report: Pick<DryRunReport, 'analysis'>): string {
  if (!report.analysis.ok) return `统计失败：${report.analysis.error ?? '未知原因'}`
  const scales = report.analysis.scales ? `，${report.analysis.scales} 份量表` : ''
  return `分题统计 ${report.analysis.results ?? 0} 项${scales}`
}
