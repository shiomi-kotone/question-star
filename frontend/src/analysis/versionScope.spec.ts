import { describe, expect, it } from 'vitest'
import type { ScopeVersion } from '@/api/analysis'
import { exclusionText, excludedVersions, mergeCaveats, mergeSummary, scopeLabel } from './versionScope'

function version(number: number, patch: Partial<ScopeVersion> = {}): ScopeVersion {
  return { number, target: false, included: true, level: null, responses: 10, breaking: [], attention: [], ...patch }
}

describe('分析页的统计范围', () => {
  const merged = [
    version(3, { target: true, responses: 5 }),
    version(2, { level: 'attention', attention: ['新增题目“建议”'] }),
    version(1, { level: 'safe' }),
  ]

  it('合并时写出合并了哪些版本，以当前版本为准', () => {
    expect(scopeLabel(merged, 3)).toBe('v1、v2、v3 合并')
    expect(mergeSummary(merged)).toBe('v1、v2 和当前版本 v3 之间没有破坏性改动，答卷合在一起统计，题目和选项以 v3 为准。')
    expect(mergeCaveats(merged)).toEqual([{ number: 2, items: ['新增题目“建议”'] }])
  })

  it('只有一个版本时写版本号，不写合并说明', () => {
    expect(scopeLabel([version(2, { target: true })], 2)).toBe('版本 v2')
    expect(scopeLabel(undefined, 4)).toBe('版本 v4')
    expect(mergeSummary([version(2, { target: true })])).toBe('')
  })

  it('没合并的版本说明原因，新的在前', () => {
    const apart = [version(3, { target: true }), version(1, { included: false, responses: 2, breaking: ['删除题目“年级”'] }), version(2, { included: false, responses: 0 })]
    expect(excludedVersions(apart).map((entry) => entry.number)).toEqual([2, 1])
    expect(exclusionText(apart[1])).toBe('v1 的 2 份答卷没有合并：删除题目“年级”')
    expect(exclusionText(apart[2])).toBe('v2 的 0 份答卷没有合并')
  })
})
