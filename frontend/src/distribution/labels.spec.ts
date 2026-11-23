import { describe, expect, it } from 'vitest'
import type { Distribution } from '@/api/distributions'
import { fromLocalInput, quotaText, scheduleText, settingsForm, settingsPatch, statusTone, toLocalInput, toggleAction } from './labels'

function link(overrides: Partial<Distribution> = {}): Distribution {
  return {
    id: 1,
    name: '班级群',
    channel: 'link',
    code: 'abcd2345',
    state: 'open',
    status: 'open',
    opensAt: null,
    closesAt: null,
    maxResponses: null,
    repeatLimit: 'none',
    hasPassword: false,
    deviceLimitAvailable: true,
    collected: 3,
    started: 5,
    createdAt: '2026-11-17T02:00:00Z',
    invited: null,
    ...overrides,
  }
}

describe('投放卡片文案', () => {
  it('回收数和上限', () => {
    expect(quotaText(12, 50)).toBe('12 / 50')
    expect(quotaText(0, null)).toBe('0 / 不限')
  })

  it('没设时间时随时可填', () => {
    expect(scheduleText(null, null)).toBe('随时可填')
    expect(scheduleText('2026-12-01T00:00:00Z', null)).toMatch(/开始$/)
    expect(scheduleText(null, '2026-12-01T00:00:00Z')).toMatch(/截止$/)
    expect(scheduleText('2026-12-01T00:00:00Z', '2026-12-08T00:00:00Z')).toContain(' 至 ')
  })

  it('状态配色', () => {
    expect(statusTone('open')).toBe('collecting')
    expect(statusTone('paused')).toBe('paused')
    expect(statusTone('not_started')).toBe('draft')
    expect(statusTone('full')).toBe('ended')
    expect(statusTone('ended')).toBe('ended')
  })

  it('暂停和恢复按钮看作者设置的开关，不看算出来的状态', () => {
    expect(toggleAction({ state: 'open' })).toBe('pause')
    expect(toggleAction({ state: 'paused' })).toBe('resume')
    expect(toggleAction({ state: 'closed' })).toBeNull()
  })
})

describe('本地时间输入', () => {
  it('来回转换不丢分钟', () => {
    const local = toLocalInput('2026-12-01T08:30:00Z')
    expect(local).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/)
    expect(fromLocalInput(local)).toBe('2026-12-01T08:30:00.000Z')
    expect(toLocalInput(null)).toBe('')
    expect(fromLocalInput('')).toBeNull()
    expect(fromLocalInput('不是时间')).toBeNull()
  })
})

describe('settingsPatch', () => {
  it('把表单变成完整的请求体，留空的密码不改', () => {
    const form = settingsForm(link({ maxResponses: 50, repeatLimit: 'device' }))
    expect(form.maxResponses).toBe('50')
    expect(form.deviceLimit).toBe(true)
    expect(settingsPatch(form)).toEqual({
      patch: { name: '班级群', opensAt: null, closesAt: null, maxResponses: 50, repeatLimit: 'device' },
    })
  })

  it('设置和清除密码', () => {
    const form = { ...settingsForm(link()), password: '清如许1' }
    expect(settingsPatch(form)).toMatchObject({ patch: { password: '清如许1' } })
    const clear = { ...settingsForm(link({ hasPassword: true })), password: '会被忽略', clearPassword: true }
    const result = settingsPatch(clear)
    expect(result).toMatchObject({ patch: { clearPassword: true } })
    expect('patch' in result && 'password' in result.patch).toBe(false)
  })

  it.each([
    [{ name: '  ' }, '请填写链接名称。'],
    [{ name: '名'.repeat(101) }, '链接名称不能超过 100 个字。'],
    [{ maxResponses: '0' }, '回收上限要是正整数，不限就留空。'],
    [{ maxResponses: '2.5' }, '回收上限要是正整数，不限就留空。'],
    [{ password: '清如许' }, '访问密码至少 4 个字。'],
    [{ opensAt: '2026-12-02T00:00', closesAt: '2026-12-01T00:00' }, '结束时间要晚于开始时间。'],
    [{ opensAt: '2026-12-01T00:00', closesAt: '2026-12-01T00:00' }, '结束时间要晚于开始时间。'],
  ])('提示 %o', (changes, message) => {
    expect(settingsPatch({ ...settingsForm(link()), ...changes })).toEqual({ error: message })
  })
})
