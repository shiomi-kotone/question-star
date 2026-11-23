import { describe, expect, it } from 'vitest'
import type { ChannelComparison, ChannelOverview } from '@/api/distributions'
import { channelConclusion } from './channels'

function overview(started: number, completed: number, completionRate: number | null): ChannelOverview {
  return { started, submitted: completed, flagged: 0, declined: 0, screened: 0, dropped: started - completed, active: 0, invalid: 0, withdrawn: 0, completionRate, medianDurationMs: null }
}

const channels: ChannelComparison['channels'] = [
  { id: 1, name: '班级群', roster: false, invited: null, opened: null, overview: overview(40, 30, 75), responseRate: null },
  { id: 2, name: '公众号', roster: false, invited: null, opened: null, overview: overview(40, 20, 50), responseRate: null },
]

describe('渠道对比的结论（DST-16）', () => {
  it('显著时说出最高和最低的链接', () => {
    const text = channelConclusion({
      channels,
      completion: { chiSquare: 5.333, df: 1, pValue: 0.0209, significant: true, lowExpected: false, cramersV: 0.258, n: 80 },
      skipped: null,
    })
    expect(text).toBe("各链接的完成率有明显差别（χ²(1) = 5.33，p = 0.021，Cramér's V = 0.258，n = 80）。最高的是“班级群”（75.0%），最低的是“公众号”（50.0%）。")
  })

  it('不显著、人数太少、不能检验', () => {
    const text = channelConclusion({
      channels,
      completion: { chiSquare: 0.4, df: 1, pValue: 0.52, significant: false, lowExpected: true, cramersV: 0.1, n: 12 },
      skipped: null,
    })
    expect(text).toContain('没有明显差别')
    expect(text).toContain('要谨慎看待')
    expect(channelConclusion({ channels, completion: null, skipped: '开始的人都完成了，各链接没有差别' })).toBe('开始的人都完成了，各链接没有差别')
  })
})
