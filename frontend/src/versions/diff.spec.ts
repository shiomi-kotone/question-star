import { describe, expect, it } from 'vitest'
import type { VersionChange, VersionDiffView } from '@/api/surveys'
import { breakingConsequence, diffHeadline, groupByLevel, levelLabel, showValue } from './diff'

function change(level: VersionChange['level'], summary: string): VersionChange {
  return { level, target: 'item', id: 'i1', label: '题目', kind: 'changed', summary, reason: '原因', details: [] }
}

function view(changes: VersionChange[], responseCount = 12): VersionDiffView {
  const counts = { safe: 0, attention: 0, breaking: 0 }
  changes.forEach((entry) => counts[entry.level]++)
  const order = ['safe', 'attention', 'breaking'] as const
  const level = changes.length ? order[Math.max(...changes.map((entry) => order.indexOf(entry.level)))] : null
  return {
    from: { key: '1', label: 'v1', number: 1, responseCount },
    to: { key: 'draft', label: '草稿', number: null, responseCount: null },
    level,
    counts,
    changes,
  }
}

describe('版本对比的显示', () => {
  it('按破坏、注意、安全分组，空组不出现', () => {
    const groups = groupByLevel([change('safe', '改错字'), change('breaking', '删题'), change('safe', '改说明')])
    expect(groups.map((group) => [group.label, group.entries.length])).toEqual([['破坏', 1], ['安全', 2]])
    expect(levelLabel('attention')).toBe('注意')
  })

  it('一句话总结按最高级别说', () => {
    expect(diffHeadline(view([]))).toBe('草稿和 v1 相比没有改动')
    expect(diffHeadline(view([change('safe', 'a'), change('breaking', 'b'), change('attention', 'c')]))).toBe('草稿相对 v1 改了 3 处，其中 1 处破坏性')
    expect(diffHeadline(view([change('safe', 'a'), change('attention', 'c')]))).toBe('草稿相对 v1 改了 2 处，其中 1 处需要注意')
    expect(diffHeadline(view([change('safe', 'a')]))).toBe('草稿相对 v1 改了 1 处，都不影响答卷的含义')
  })

  it('两个都是发布版本时，版本号两边都留空格', () => {
    const both = { ...view([change('safe', 'a')]), to: { key: '2', label: 'v2', number: 2, responseCount: 0 } }
    expect(diffHeadline(both)).toBe('v2 相对 v1 改了 1 处，都不影响答卷的含义')
  })

  it('破坏性改动说明对已有答卷的影响', () => {
    expect(breakingConsequence(view([change('breaking', 'b')]))).toBe('v1 已经收到 12 份答卷。发布后新旧版本的答卷要分开统计，分析页默认只看最新版本。')
    expect(breakingConsequence(view([change('breaking', 'b')], 0))).toBe('v1 还没有答卷，分开统计不会丢数据。')
  })

  it('前后值为空写“（无）”，太长截断', () => {
    expect(showValue(null)).toBe('（无）')
    expect(showValue('')).toBe('（无）')
    expect(showValue('a'.repeat(100))).toHaveLength(80)
  })
})
