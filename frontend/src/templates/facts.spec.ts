import { describe, expect, it } from 'vitest'
import type { TemplateCard, TemplateFacts } from '@/api/templates'
import { checkSummary, factLine, groupBySource, minutesText } from './facts'

const facts: TemplateFacts = { blocks: 3, questions: 9, minMinutes: 2, maxMinutes: 4, scales: [], features: [], errors: 0, warnings: 0 }

function card(key: string, source: TemplateCard['source']): TemplateCard {
  return { key, name: key, description: null, kind: 'survey', kindLabel: '普通调查', source, owner: null, shared: false, facts, updatedAt: null }
}

describe('模板卡片的文字', () => {
  it('用时写范围，相同时写一个数，算不出时不写', () => {
    expect(minutesText(facts)).toBe('约 2～4 分钟')
    expect(minutesText({ ...facts, maxMinutes: 2 })).toBe('约 2 分钟')
    expect(minutesText({ ...facts, minMinutes: null })).toBe('')
    expect(factLine(facts)).toBe('3 页 · 9 题 · 约 2～4 分钟')
    expect(factLine({ ...facts, minMinutes: null })).toBe('3 页 · 9 题')
  })

  it('按来源分组，内置在前，空组不出现', () => {
    const groups = groupBySource([card('a', 'mine'), card('b', 'builtin'), card('c', 'mine')])
    expect(groups.map((group) => [group.title, group.cards.length])).toEqual([['内置模板', 1], ['我的模板', 2]])
  })

  it('存为模板前的提醒', () => {
    expect(checkSummary(['结束页的跳转地址'], [{ kind: '手机号' }])).toBe('会去掉 1 处只属于这份问卷的内容，发现 1 处可能的个人信息。')
    expect(checkSummary([], [])).toBe('没有需要清理的内容，也没有发现个人信息。')
  })
})
