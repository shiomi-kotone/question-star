import { describe, expect, it } from 'vitest'
import type { ChannelComparison, ChannelOverview } from '@/api/distributions'
import { channelConclusion } from './channels'

function overview(started: number, completed: number, completionRate: number | null): ChannelOverview {
  return { started, submitted: completed, flagged: 0, declined: 0, screened: 0, dropped: started - completed, active: 0, invalid: 0, withdrawn: 0, completionRate, medianDurationMs: null }
}

const channels: ChannelComparison['channels'] = [
  { id: 1, name: '班级群', roster: false, invited: null, opened: null, overview: overview(40, 30, 75), responseRate: null, inTest: true, testRate: 75 },
  { id: 2, name: '公众号', roster: false, invited: null, opened: null, overview: overview(40, 20, 50), responseRate: null, inTest: true, testRate: 50 },
]

describe('渠道对比的结论（DST-16）', () => {
  it('显著时说出最高和最低的链接', () => {
    const text = channelConclusion({
      channels,
      completion: { chiSquare: 5.333, df: 1, pValue: 0.0209, significant: true, lowExpected: false, cramersV: 0.258, n: 80 },
      skipped: null,
    })
    expect(text).toBe(
      "各链接的完成率有明显差别（χ²(1) = 5.33，p = 0.021，Cramér's V = 0.258，n = 80）。按检验口径（不算还在填和配额已满的人），完成率最高的是“班级群”（75.0%），最低的是“公众号”（50.0%）。",
    )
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

describe('外审第 17 条：最高和最低只在进了检验的链接里按检验口径比较', () => {
  it('配额筛掉的人不影响排名，没进检验的链接不出现', () => {
    const make = (submitted: number, dropped: number, screened: number): ChannelOverview => {
      const started = submitted + dropped + screened
      return { started, submitted, flagged: 0, declined: 0, screened, dropped, active: 0, invalid: 0, withdrawn: 0, completionRate: (100 * submitted) / started, medianDurationMs: null }
    }
    const text = channelConclusion({
      channels: [
        { id: 1, name: '甲', overview: make(40, 0, 60), roster: false, invited: null, opened: null, responseRate: null, inTest: true, testRate: 100 },
        { id: 2, name: '乙', overview: make(20, 20, 0), roster: false, invited: null, opened: null, responseRate: null, inTest: true, testRate: 50 },
        { id: 3, name: '丙', overview: make(0, 0, 100), roster: false, invited: null, opened: null, responseRate: null, inTest: false, testRate: null },
      ],
      skipped: null,
      completion: { chiSquare: 26.67, df: 1, pValue: 2.43e-7, significant: true, lowExpected: false, cramersV: 0.577, n: 80 },
    })
    expect(text).toContain('完成率最高的是“甲”（100.0%），最低的是“乙”（50.0%）')
    expect(text).not.toContain('丙')
  })
})
