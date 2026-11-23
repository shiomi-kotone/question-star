import type { OptionStat } from '@/api/analysis'
import type { CodableItem, CodingAgreement, CodingAnswer } from '@/api/coding'

/** 开放题编码的显示规则。κ 由后端 CodingAgreement 算好，这里只负责怎么说。 */

/** Landis 和 Koch（1977）常用的分档，只用来帮助阅读，不是硬标准。 */
export function kappaLabel(kappa: number | null): string {
  if (kappa === null) return '无法计算'
  if (kappa < 0) return '比随机还差'
  if (kappa <= 0.2) return '轻微一致'
  if (kappa <= 0.4) return '一般'
  if (kappa <= 0.6) return '中等'
  if (kappa <= 0.8) return '较好'
  return '几乎完全一致'
}

export function agreementText(agreement: CodingAgreement): string {
  if (agreement.answers === 0) return '还没有两边都看过的回答。让 AI 给出建议、再复核一些回答后，这里显示 AI 和研究者的一致性。'
  const kappa = agreement.kappa === null ? '无法计算' : `κ = ${agreement.kappa.toFixed(2)}（${kappaLabel(agreement.kappa)}）`
  const percent = agreement.percent === null ? '' : `，一致率 ${agreement.percent.toFixed(1)}%`
  return `AI 建议和研究者编码的一致性：${kappa}${percent}，基于 ${agreement.answers} 条两边都看过的回答。`
}

/**
 * 盲审：研究者还没复核的回答先不显示 AI 建议，避免被建议带着走，κ 才有意义。复核后再显示，方便对照。
 */
export function showAiFor(answer: CodingAnswer, blind: boolean): boolean {
  return answer.aiCoded && (!blind || answer.reviewed)
}

/** 本地选择和已保存的研究者编码是否不同。 */
export function changed(selected: readonly number[], saved: readonly number[]): boolean {
  if (selected.length !== saved.length) return true
  const set = new Set(saved)
  return selected.some((id) => !set.has(id))
}

/** 编码频数画成条形：和选择题的分布同一个组件。 */
export function codeBars(item: CodableItem): OptionStat[] {
  return item.codes.map((code) => ({ value: String(code.codeId), label: code.label, count: code.count, percent: code.percent }))
}

/** 频数下面的说明：基于多少条复核过的回答，还有多少没复核、没归类。 */
export function frequencyNote(item: CodableItem): string {
  if (item.reviewed === 0) return '还没有复核过的回答，编码完成后这里显示各编码的频数。'
  const parts = [`基于研究者复核过的 ${item.reviewed} 条回答（共 ${item.answered} 条）`]
  if (item.uncoded > 0) parts.push(`${item.uncoded} 条没有归入任何编码`)
  return `${parts.join('，')}。一条回答可以归入多个编码，占比之和可能超过 100%；AI 的建议不计入。`
}
