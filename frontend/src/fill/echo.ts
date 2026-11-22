import type { Echo, EchoItem } from '@/api/fill'

/** 回声（FIL-16）的显示规则。人数和遮盖都由服务端算好。 */

/** 还没到门槛时的说明。 */
export function waitingText(echo: Echo, canReturn: boolean): string {
  const remaining = Math.max(echo.threshold - echo.n, 0)
  const head = `已经收到 ${echo.n} 份答卷，满 ${echo.threshold} 份后这里会显示大家怎么回答（还差 ${remaining} 份）。`
  return canReturn ? `${head}之后可以凭回执码回来看。` : head
}

/** 一个选项的人数和比例：遮住的写“少于 5 人”。 */
export function optionText(option: EchoItem['options'][number], minCell = 5): string {
  if (option.suppressed || option.count === null) return `少于 ${minCell} 人`
  return `${option.count} 人 · ${option.percent ?? 0}%`
}

/** 条形长度：遮住的不画，避免从长度反推人数。 */
export function barWidth(option: EchoItem['options'][number]): number {
  return option.suppressed || option.percent === null ? 0 : Math.min(100, Math.max(0, option.percent))
}

/** “你的选择”和多少人一样。选了被遮住的选项时不说比例。 */
export function mineText(item: EchoItem): string {
  const mine = item.options.filter((option) => option.mine)
  if (mine.length === 0) return ''
  if (item.multiple) return `你选了 ${mine.map((option) => `“${option.label}”`).join('、')}`
  const option = mine[0]
  if (option.suppressed || option.percent === null) return `你选了“${option.label}”，选它的人不多`
  return `你选了“${option.label}”，和 ${option.percent}% 的人一样`
}

export function itemNote(item: EchoItem): string {
  return item.multiple ? `${item.answered} 人作答，可以多选，比例加起来会超过 100%` : `${item.answered} 人作答`
}
