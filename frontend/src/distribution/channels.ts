import type { ChannelComparison } from '@/api/distributions'
import { formatDecimal, formatPercent, formatPValue } from '@/analysis/format'

/**
 * 渠道对比（DST-16）的一句话结论。检验由后端做（ChannelComparison），这里只把数字写成话：
 * 显著时说出完成率最高和最低的链接，期望频数太小时提醒谨慎。
 */
export function channelConclusion(result: ChannelComparison): string {
  const test = result.completion
  if (!test) return result.skipped ?? '还不能比较各链接的完成率。'
  const stats = `χ²(${test.df}) = ${formatDecimal(test.chiSquare)}，p ${pText(test.pValue)}，Cramér's V = ${formatDecimal(test.cramersV, 3)}，n = ${test.n}`
  const caution = test.lowExpected ? '有的链接人数太少，期望频数不足 5 的格子超过两成，这个结果要谨慎看待。' : ''
  if (!test.significant) return `各链接的完成率没有明显差别（${stats}）。${caution}`
  // 只在进了检验的链接里按检验口径比较，和卡方用的是同一批人（外审第 17 条）。
  const rated = result.channels.filter((channel) => channel.inTest && channel.testRate !== null)
  const sorted = [...rated].sort((a, b) => (b.testRate ?? 0) - (a.testRate ?? 0))
  const best = sorted[0]
  const worst = sorted[sorted.length - 1]
  const range =
    best && worst && best !== worst
      ? `按检验口径（不算还在填和配额已满的人），完成率最高的是“${best.name}”（${formatPercent(best.testRate)}），最低的是“${worst.name}”（${formatPercent(worst.testRate)}）。`
      : ''
  return `各链接的完成率有明显差别（${stats}）。${range}${caution}`
}

function pText(value: number): string {
  const text = formatPValue(value)
  return text.startsWith('<') ? text : `= ${text}`
}
