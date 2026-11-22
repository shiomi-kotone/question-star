import { afterEach, describe, expect, it, vi } from 'vitest'
import { closedMessage, forgetPass, loadPass, savePass, startFailure, verifyFailure } from './access'

describe('closedMessage', () => {
  it('每种状态都有说明', () => {
    expect(closedMessage('paused')).toBe('这份问卷暂停收集了，请稍后再来。')
    expect(closedMessage('ended')).toBe('这份问卷已经结束收集，感谢关注。')
    expect(closedMessage('full')).toBe('这份问卷已经收满了，感谢关注。')
    expect(closedMessage('not_published')).toBe('这份问卷还没有发布。')
    expect(closedMessage('not_started')).toBe('这份问卷还没有开始收集，请稍后再来。')
  })

  it('未开始时写出开始时间', () => {
    expect(closedMessage('not_started', '2026-12-01T00:00:00Z')).toMatch(/^这份问卷将于 \d{4}-\d{2}-\d{2} \d{2}:\d{2} 开始收集，请到时再来。$/)
  })
})

describe('startFailure', () => {
  it('按错误码分流', () => {
    expect(startFailure({ code: 'ALREADY_SUBMITTED', message: 'x', details: [] })).toEqual({
      kind: 'closed',
      message: '这台设备已经提交过这份问卷了，感谢参与。',
    })
    expect(startFailure({ code: 'PASSWORD_REQUIRED', message: 'x', details: [] })).toEqual({ kind: 'password' })
    expect(startFailure({ code: 'RATE_LIMITED', message: 'x', details: [] })).toEqual({ kind: 'retry', message: '操作太频繁了，请过几分钟再试。' })
    expect(startFailure({ code: 'FORM_CLOSED', message: 'x', details: [{ status: 'full' }] })).toEqual({
      kind: 'closed',
      message: '这份问卷已经收满了，感谢关注。',
      status: 'full',
    })
    expect(startFailure({ code: 'NETWORK_ERROR', message: '无法连接服务器', details: [] })).toEqual({ kind: 'retry', message: '无法连接服务器' })
  })

  it('密码验证的提示', () => {
    expect(verifyFailure({ code: 'PASSWORD_WRONG', message: 'x', details: [] })).toBe('密码不对，请再试一次。')
    expect(verifyFailure({ code: 'RATE_LIMITED', message: 'x', details: [] })).toBe('密码错误次数太多，请过一会儿再试。')
  })
})

describe('通行令牌的存取', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  function fakeStorage() {
    const data = new Map<string, string>()
    return {
      getItem: (key: string) => data.get(key) ?? null,
      setItem: (key: string, value: string) => void data.set(key, value),
      removeItem: (key: string) => void data.delete(key),
    }
  }

  it('存进去能读出来，过期后读不到', () => {
    vi.stubGlobal('sessionStorage', fakeStorage())
    savePass('abcd2345', 't0ken', '2026-11-17T04:00:00Z')
    expect(loadPass('abcd2345', new Date('2026-11-17T03:59:59Z'))).toBe('t0ken')
    expect(loadPass('other234', new Date('2026-11-17T03:00:00Z'))).toBeNull()
    expect(loadPass('abcd2345', new Date('2026-11-17T04:00:00Z'))).toBeNull()
    // 过期的已经删掉了。
    expect(loadPass('abcd2345', new Date('2026-11-17T03:00:00Z'))).toBeNull()
    savePass('abcd2345', 't0ken', '2026-11-17T04:00:00Z')
    forgetPass('abcd2345')
    expect(loadPass('abcd2345', new Date('2026-11-17T03:00:00Z'))).toBeNull()
  })

  it('存储不可用时不抛错', () => {
    vi.stubGlobal('sessionStorage', {
      getItem: () => {
        throw new Error('blocked')
      },
      setItem: () => {
        throw new Error('blocked')
      },
      removeItem: () => {
        throw new Error('blocked')
      },
    })
    expect(() => savePass('abcd2345', 't', '2099-01-01T00:00:00Z')).not.toThrow()
    expect(loadPass('abcd2345')).toBeNull()
    expect(() => forgetPass('abcd2345')).not.toThrow()
  })
})
