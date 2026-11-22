import { describe, expect, it } from 'vitest'
import type { SurveyEvent } from '@/api/events'
import { describe as describeGroup, groupEvents } from './events'

let nextId = 100
function event(type: string, at: string, data: Record<string, unknown> = {}, actor: SurveyEvent['actor'] = null): SurveyEvent {
  return { id: nextId--, type, actor, data, at }
}

const owner = { id: 1, displayName: '林老师' }

describe('动态的合并', () => {
  it('同一天里连续的答卷合成一行，被别的事打断或跨天就分开', () => {
    // 接口给的顺序：最新的在前。
    const events = [
      event('response.submitted', '2026-11-21T10:30:00', { state: 'submitted' }),
      event('response.submitted', '2026-11-21T10:10:00', { state: 'flagged' }),
      event('response.submitted', '2026-11-21T09:00:00', { state: 'submitted' }),
      event('survey.state', '2026-11-21T08:00:00', { action: 'resume', state: 'collecting' }, owner),
      event('response.submitted', '2026-11-20T23:50:00', { state: 'submitted' }),
      event('response.submitted', '2026-11-20T23:40:00', { state: 'submitted' }),
      event('response.submitted', '2026-11-19T12:00:00', { state: 'submitted' }),
    ]
    const entries = groupEvents(events)
    expect(entries.map((entry) => [entry.type, entry.count])).toEqual([
      ['response.submitted', 3],
      ['survey.state', 1],
      ['response.submitted', 2],
      ['response.submitted', 1],
    ])
    expect(entries[0].text).toBe('收到 3 份答卷，其中 1 份可疑')
    expect(entries[0].from).toBe('2026-11-21T09:00:00')
    expect(entries[0].to).toBe('2026-11-21T10:30:00')
    expect(entries[1].text).toBe('林老师 继续收集')
    expect(entries[2].text).toBe('收到 2 份答卷')
  })

  it('只合并成批出现的答卷事件，操作类的事逐条列出', () => {
    const events = [
      event('distribution.created', '2026-11-21T10:00:00', { name: '二班' }, owner),
      event('distribution.created', '2026-11-21T09:59:00', { name: '一班' }, owner),
    ]
    expect(groupEvents(events).map((entry) => entry.text)).toEqual(['林老师 新建了投放“二班”', '林老师 新建了投放“一班”'])
  })

  it('投放收满要留意', () => {
    const [entry] = groupEvents([event('distribution.full', '2026-11-21T10:00:00', { name: '默认链接', maxResponses: 200 })])
    expect(entry.tone).toBe('notice')
    expect(entry.text).toBe('投放“默认链接”收满了 200 份，不再接受新答卷')
  })
})

describe('动态的说明', () => {
  const one = (type: string, data: Record<string, unknown> = {}, actor: SurveyEvent['actor'] = owner) => describeGroup([event(type, '2026-11-21T10:00:00', data, actor)])

  it('发布时写版本号和确认过的提醒', () => {
    expect(one('survey.published', { version: 3, warnings: 0 })).toBe('林老师 发布了 v3')
    expect(one('survey.published', { version: 1, warnings: 2 })).toBe('林老师 发布了 v1，确认了 2 条提醒')
    // 再次发布时带着相对上一版的改动
    expect(one('survey.published', { version: 2, warnings: 0, changes: { safe: 1, attention: 1, breaking: 1 } })).toBe('林老师 发布了 v2，改了 3 处，其中 1 处破坏性')
    expect(one('survey.published', { version: 3, warnings: 0, changes: { safe: 0, attention: 0, breaking: 0 } })).toBe('林老师 发布了 v3，内容和上一版相同')
    expect(one('survey.rolled_back', { version: 1 })).toBe('林老师 把草稿恢复成了 v1 的内容')
  })

  it('问卷和投放的状态变化', () => {
    expect(one('survey.created', { kind: 'research' })).toBe('林老师 创建了问卷')
    expect(one('survey.created', { kind: 'research', template: '框架效应实验' })).toBe('林老师 用模板“框架效应实验”创建了问卷')
    expect(one('survey.created', { kind: 'survey', copiedFrom: 7 })).toBe('林老师 复制已有问卷，创建了这份问卷')
    expect(one('survey.created', { kind: 'survey', imported: { integrity: 'none' } })).toBe('林老师 从 JSON 文件导入了问卷')
    expect(one('survey.created', { kind: 'survey', imported: { title: '课程反馈', version: '第 2 版', integrity: 'modified' } }))
      .toBe('林老师 从 JSON 文件导入了问卷，来自“课程反馈”第 2 版（文件导出后被改过）')
    expect(one('survey.state', { action: 'pause', state: 'paused' })).toBe('林老师 暂停收集')
    // 不认识的动作退回到状态名。
    expect(one('survey.state', { action: 'freeze', state: 'ended' })).toBe('林老师 把问卷改为已结束')
    expect(one('survey.trashed')).toBe('林老师 把问卷移入回收站')
    expect(one('distribution.state', { name: '一班', state: 'paused' })).toBe('林老师 暂停了投放“一班”')
    expect(one('distribution.state', { name: '一班', state: 'closed' })).toBe('林老师 关闭了投放“一班”')
  })

  it('填写者的事不写账号名', () => {
    expect(one('response.declined', {}, null)).toBe('1 人没有同意知情同意书，直接结束')
    expect(one('response.withdrawn', { responseId: 4 }, null)).toBe('填写者凭回执码撤回了 1 份答卷')
    expect(one('response.invalidated', { responseId: 4 })).toBe('林老师 把一份答卷标记为无效')
  })

  it('不认识的事件类型原样显示，以后新加的场景包发的事件也不会让页面出错', () => {
    expect(one('vote.closed', {}, null)).toBe('vote.closed')
    expect(one('vote.closed')).toBe('林老师 · vote.closed')
  })
})
