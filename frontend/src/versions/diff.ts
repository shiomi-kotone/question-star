import type { ChangeLevel, VersionChange, VersionDiffView } from '@/api/surveys'

/** 版本对比（MGT-10）的分级说明，和 docs/功能细化.md 第六节一致。 */
export const LEVELS: Array<{ level: ChangeLevel; label: string; meaning: string }> = [
  { level: 'breaking', label: '破坏', meaning: '新旧答卷要分开统计：删题、改题型或变量名、同一个选项值换了含义、改分值、改逻辑和随机分组、改量表原题、改对填写者的承诺。' },
  { level: 'attention', label: '注意', meaning: '能放在一起分析，但旧答卷在新内容上为空，或者回答条件略有不同：加题、加选项、调顺序、改必答、改校验、改写措辞。' },
  { level: 'safe', label: '安全', meaning: '不影响答卷的含义：改错字、改说明、调外观、改结束页。' },
]

export function levelLabel(level: ChangeLevel): string {
  return LEVELS.find((entry) => entry.level === level)?.label ?? level
}

/** 按级别分组，破坏在前；空的组不返回。 */
export function groupByLevel(changes: VersionChange[]): Array<{ level: ChangeLevel; label: string; meaning: string; entries: VersionChange[] }> {
  return LEVELS.map((entry) => ({ ...entry, entries: changes.filter((change) => change.level === entry.level) })).filter((group) => group.entries.length > 0)
}

/** 版本号是拉丁字母，和汉字之间留空格：“草稿相对 v1”“v2 相对 v1”。 */
function spaced(label: string): string {
  return /^v\d/.test(label) ? ` ${label} ` : label
}

function sentence(text: string): string {
  return text.trim().replace(/\s{2,}/g, ' ')
}

/** 一句话总结：“草稿相对 v1 改了 3 处，其中 1 处破坏性”。 */
export function diffHeadline(view: VersionDiffView): string {
  const total = view.changes.length
  if (total === 0) return sentence(`${spaced(view.to.label)}和${spaced(view.from.label)}相比没有改动`)
  const breaking = view.counts.breaking ?? 0
  const head = sentence(`${spaced(view.to.label)}相对${spaced(view.from.label)}改了 ${total} 处`)
  if (breaking > 0) return `${head}，其中 ${breaking} 处破坏性`
  const attention = view.counts.attention ?? 0
  return attention > 0 ? `${head}，其中 ${attention} 处需要注意` : `${head}，都不影响答卷的含义`
}

/** 破坏性改动对已有答卷意味着什么。 */
export function breakingConsequence(view: VersionDiffView): string {
  const responses = view.from.responseCount ?? 0
  const from = spaced(view.from.label)
  return sentence(responses > 0
    ? `${from}已经收到 ${responses} 份答卷。发布后新旧版本的答卷要分开统计，分析页默认只看最新版本。`
    : `${from}还没有答卷，分开统计不会丢数据。`)
}

/** 字段前后值的展示：空值写“（无）”，太长的截断。 */
export function showValue(value: string | null): string {
  if (value === null || value === '') return '（无）'
  return value.length > 80 ? `${value.slice(0, 79)}…` : value
}
