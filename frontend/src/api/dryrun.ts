import { downloadFile } from './exports'
import { http } from './http'

/** 发布前空跑（CHK-18）。后端用当前草稿生成模拟答卷，只在内存里，不写数据库。 */

export type DryRunSeverity = 'error' | 'warning' | 'info'

export interface DryRunFinding {
  severity: DryRunSeverity
  /** DRY-STUCK、DRY-NEVER-SHOWN、DRY-RQ-EMPTY、DRY-NONE-COLLECTED、DRY-HARD-RULE、DRY-ENDING-UNUSED、DRY-ANALYSIS-FAILED、DRY-EXPORT-FAILED */
  code: string
  message: string
  itemId: string | null
}

export interface DryRunOutcomes {
  submitted: number
  flagged: number
  /** 拒绝知情同意，和正式提交一样不保留答案。 */
  declined: number
  /** 必答题的校验在多次随机尝试里都没通过，交不了卷。 */
  stuck: number
}

export interface DryRunItem {
  id: string
  code: string
  title: string
  /** 出现（可见且可作答）的次数，含卡住的答卷。 */
  shown: number
  /** 完成的答卷里有答案的份数。 */
  answered: number
  /** 被跨题校验拒绝、重新作答的次数。 */
  rejected: number
}

export interface DryRunReport {
  draftRevision: number | null
  /** 字符串：long 超过 JavaScript 能精确表示的范围。下载模拟数据时传回同一个值。 */
  seed: string
  count: number
  outcomes: DryRunOutcomes
  endings: Array<{ id: string; title: string; count: number }>
  items: DryRunItem[]
  groups: Array<{ code: string; arms: Array<{ value: string; label: string; count: number }> }>
  flags: Array<{ code: string; label: string; count: number }>
  analysis: { ok: boolean; results?: number; scales?: number; error: string | null }
  comparisons: Array<{ group: string; outcome: string; outcomeLabel: string; testable: boolean; arms: Array<{ label: string; n: number }> }>
  export: { ok: boolean; rows?: number; columns?: string[]; bytes?: number; error: string | null }
  researchQuestions: Array<{ id: string; text: string; items: number; answers: number }>
  findings: DryRunFinding[]
}

/** 模拟答卷最多 500 份，空跑在本机几百毫秒内完成。 */
export const DRY_RUN_COUNTS = [50, 100, 200, 500] as const

export async function runDryRun(surveyId: number | string, body: { count: number; seed?: string }) {
  return (await http.post<DryRunReport>(`/surveys/${surveyId}/dry-run`, body)).data
}

/** 下载这批模拟答卷，列和正式导出一样，可以先拿它写分析脚本。 */
export async function downloadDryRun(surveyId: number | string, options: { count: number; seed: string; format: 'csv' | 'xlsx' }) {
  return downloadFile(`/surveys/${surveyId}/dry-run/export`, { count: options.count, seed: options.seed, format: options.format }, `空跑模拟数据.${options.format}`)
}
