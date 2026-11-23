import type { PairedCodeItem, PairedMatching, PairedOutcome } from '@/api/analysis'
import { MAGNITUDE_LABELS } from './compare'
import { formatDecimal, formatPValue, MISSING } from './format'

/**
 * 前后测追踪（PKG-05）的显示规则。配对和统计都由后端算好（WavePairing、PairedComparison），这里只负责怎么说。
 */

/** 默认选的配对码题：标了配对码的优先，否则第一道单行文本题。 */
export function defaultCodeItem(items: PairedCodeItem[]): string {
  return (items.find((item) => item.tagged) ?? items[0])?.code ?? ''
}

/** 配对情况，一句话说清楚配上多少、为什么有人没配上。 */
export function matchingSummary(matching: PairedMatching): string {
  const pairs = matching.nearAccepted
    ? `配上 ${matching.pairs} 对（码完全相同 ${matching.exact} 对，采纳近似 ${matching.nearAccepted} 对）`
    : `配上 ${matching.pairs} 对`
  const lost: string[] = []
  if (matching.unmatchedPre || matching.unmatchedPost) lost.push(`前测 ${matching.unmatchedPre} 个码、后测 ${matching.unmatchedPost} 个码没有对应`)
  const duplicates = [...matching.duplicatePre.map((entry) => ['前测', entry] as const), ...matching.duplicatePost.map((entry) => ['后测', entry] as const)]
  if (duplicates.length) {
    const count = duplicates.reduce((sum, [, entry]) => sum + entry.count, 0)
    lost.push(`${duplicates.length} 个码在同一次测量里重复（共 ${count} 份答卷，分不清是谁，不参与）`)
  }
  if (matching.invalidPre || matching.invalidPost) lost.push(`前测 ${matching.invalidPre} 份、后测 ${matching.invalidPost} 份没填配对码或码太短`)
  return lost.length ? `${pairs}。${lost.join('；')}。` : `${pairs}，两次测量的答卷全部配上。`
}

/** 近似候选的说明：只在没采纳时提醒可以采纳。 */
export function nearNote(matching: PairedMatching, accepted: boolean): string {
  const count = matching.nearCandidates.length
  if (!count) return ''
  return accepted
    ? `已采纳 ${count} 对只差一个字符的码，作为同一个人。不确定时取消勾选，对比两次结果是否一致。`
    : `另有 ${count} 对码只差一个字符，可能是同一个人写错了一位。默认不算配对，确认后可以勾选“采纳近似配对”。`
}

/** 带符号的差值，正数写“+”。 */
export function signed(value: number | null): string {
  if (value === null) return MISSING
  return `${value > 0 ? '+' : ''}${formatDecimal(value)}`
}

/** 表格里“t(4) = 2.746”。 */
export function statisticText(outcome: PairedOutcome): string {
  if (outcome.statistic === null || outcome.df === null) return MISSING
  return `t(${outcome.df}) = ${formatDecimal(outcome.statistic, 3)}`
}

export function effectText(outcome: PairedOutcome): string {
  if (!outcome.effect) return MISSING
  return `d_z = ${formatDecimal(outcome.effect.value)}（${MAGNITUDE_LABELS[outcome.effect.magnitude]}）`
}

/** 一句话结论，显著性按 Holm 校正后的 p。 */
export function outcomeSentence(outcome: PairedOutcome): string {
  if (outcome.n === 0 || outcome.difference === null) return `${outcome.label}：没有两次都答了的配对。`
  const direction = outcome.difference > 0 ? '高' : outcome.difference < 0 ? '低' : '持平'
  const change =
    direction === '持平'
      ? `后测和前测的平均值相同（${formatDecimal(outcome.preMean)}）`
      : `后测比前测平均${direction} ${formatDecimal(Math.abs(outcome.difference))}（${formatDecimal(outcome.preMean)} → ${formatDecimal(outcome.postMean)}）`
  if (outcome.pValue === null) return `${outcome.label}：${outcome.n} 对，${change}，无法检验。`
  const verdict = outcome.significant ? '差异显著' : '差异不显著'
  return `${outcome.label}：${outcome.n} 对，${change}；${pText(outcome.pValue)}，Holm 校正后 ${pText(outcome.pHolm)}，${verdict}。`
}

/** “p = 0.052”或“p < 0.001”。 */
export function pText(value: number | null): string {
  const text = formatPValue(value)
  return text.startsWith('<') ? `p ${text}` : `p = ${text}`
}
