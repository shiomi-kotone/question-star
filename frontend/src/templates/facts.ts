import type { TemplateCard, TemplateFacts } from '@/api/templates'

/** 模板卡片上的文字（MGT-13）。数字都来自编译器。 */

export function minutesText(facts: TemplateFacts): string {
  if (facts.minMinutes === null || facts.maxMinutes === null) return ''
  return facts.minMinutes === facts.maxMinutes ? `约 ${facts.minMinutes} 分钟` : `约 ${facts.minMinutes}～${facts.maxMinutes} 分钟`
}

/** “3 页 · 9 题 · 约 3 分钟”。 */
export function factLine(facts: TemplateFacts): string {
  return [`${facts.blocks} 页`, `${facts.questions} 题`, minutesText(facts)].filter(Boolean).join(' · ')
}

export const SOURCE_LABELS: Record<TemplateCard['source'], string> = { builtin: '内置', mine: '我的', shared: '共享' }

/** 按来源分组，内置在前；空组不返回。 */
export function groupBySource(cards: TemplateCard[]): Array<{ source: TemplateCard['source']; title: string; cards: TemplateCard[] }> {
  const titles: Record<TemplateCard['source'], string> = { builtin: '内置模板', mine: '我的模板', shared: '别人共享的模板' }
  return (['builtin', 'mine', 'shared'] as const)
    .map((source) => ({ source, title: titles[source], cards: cards.filter((card) => card.source === source) }))
    .filter((group) => group.cards.length > 0)
}

/** 存为模板前要让用户看到的提醒。 */
export function checkSummary(removed: string[], findings: Array<{ kind: string }>): string {
  const parts: string[] = []
  if (removed.length) parts.push(`会去掉 ${removed.length} 处只属于这份问卷的内容`)
  if (findings.length) parts.push(`发现 ${findings.length} 处可能的个人信息`)
  return parts.length ? `${parts.join('，')}。` : '没有需要清理的内容，也没有发现个人信息。'
}
