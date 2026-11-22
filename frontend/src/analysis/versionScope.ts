import type { ScopeVersion } from '@/api/analysis'

/** 分析页的统计范围（MGT-10）怎么说。版本号是拉丁字母，和汉字之间留空格。 */

export function includedVersions(versions: ScopeVersion[]): ScopeVersion[] {
  return versions.filter((version) => version.included).sort((a, b) => a.number - b.number)
}

export function excludedVersions(versions: ScopeVersion[]): ScopeVersion[] {
  return versions.filter((version) => !version.included).sort((a, b) => b.number - a.number)
}

function list(numbers: number[]): string {
  return numbers.map((number) => `v${number}`).join('、')
}

/** 标题旁边的一小段：“v1、v2 合并”或“版本 v2”。 */
export function scopeLabel(versions: ScopeVersion[] | undefined, fallback: number | null): string {
  const included = includedVersions(versions ?? [])
  if (included.length > 1) return `${list(included.map((version) => version.number))} 合并`
  const only = included[0]?.number ?? fallback
  return only === null ? '' : `版本 v${only}`
}

/** 合并时的说明：以哪个版本为准，旧版本和它差在哪里。 */
export function mergeSummary(versions: ScopeVersion[]): string {
  const included = includedVersions(versions)
  const target = versions.find((version) => version.target)
  if (included.length < 2 || !target) return ''
  const others = included.filter((version) => !version.target).map((version) => version.number)
  return `${list(others)} 和当前版本 v${target.number} 之间没有破坏性改动，答卷合在一起统计，题目和选项以 v${target.number} 为准。`
}

/** 合并进来的旧版本里，需要注意的改动。没有就不说。 */
export function mergeCaveats(versions: ScopeVersion[]): Array<{ number: number; items: string[] }> {
  return includedVersions(versions)
    .filter((version) => !version.target && version.attention.length > 0)
    .map((version) => ({ number: version.number, items: version.attention }))
}

/** 没合并的版本：为什么，有多少答卷。 */
export function exclusionText(version: ScopeVersion): string {
  const head = `v${version.number} 的 ${version.responses} 份答卷没有合并`
  return version.breaking.length ? `${head}：${version.breaking.join('；')}` : head
}
