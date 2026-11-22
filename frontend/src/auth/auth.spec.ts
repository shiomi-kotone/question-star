import { describe, expect, it } from 'vitest'
import type { Account, AuthStatus } from '@/api/auth'
import { decide, safeNext, type GuardInput } from './guard'
import { acceptable, meterSegments } from './password'

const creator: Account = { id: 2, username: 'alice', displayName: '爱丽丝', role: 'creator' }
const admin: Account = { id: 1, username: 'root', displayName: '管理员', role: 'admin' }
const ready: AuthStatus = { setupRequired: false, registrationOpen: true }

function input(patch: Partial<GuardInput>): GuardInput {
  return { path: '/app', fullPath: '/app', requiresAuth: true, requiresAdmin: false, guestOnly: false, account: null, status: ready, ...patch }
}

describe('路由守卫（ACC-01、ACC-02）', () => {
  it('没登录进工作区时去登录页，并记下原来的地址', () => {
    expect(decide(input({ fullPath: '/app/s/3/analysis' }))).toEqual({ kind: 'redirect', path: '/login', query: { next: '/app/s/3/analysis' } })
  })

  it('系统还没初始化时去初始化页', () => {
    expect(decide(input({ status: { setupRequired: true, registrationOpen: true } }))).toEqual({ kind: 'redirect', path: '/setup' })
  })

  it('登录后放行；管理员页只给管理员', () => {
    expect(decide(input({ account: creator }))).toEqual({ kind: 'allow' })
    expect(decide(input({ account: creator, requiresAdmin: true }))).toEqual({ kind: 'redirect', path: '/app' })
    expect(decide(input({ account: admin, requiresAdmin: true }))).toEqual({ kind: 'allow' })
  })

  it('已登录再进登录页、初始化页时回工作区', () => {
    expect(decide(input({ guestOnly: true, requiresAuth: false, account: creator }))).toEqual({ kind: 'redirect', path: '/app' })
    expect(decide(input({ guestOnly: true, requiresAuth: false }))).toEqual({ kind: 'allow' })
  })

  it('填写端和首页不需要登录', () => {
    expect(decide(input({ requiresAuth: false }))).toEqual({ kind: 'allow' })
  })

  it('登录后只跳回站内的工作区地址', () => {
    expect(safeNext('/app/s/3/edit')).toBe('/app/s/3/edit')
    expect(safeNext('https://evil.example/app')).toBe('/app')
    expect(safeNext('//evil.example')).toBe('/app')
    expect(safeNext('/f/abc')).toBe('/app')
    expect(safeNext(undefined)).toBe('/app')
    expect(safeNext(['/app/library'])).toBe('/app')
  })
})

describe('密码强度条', () => {
  it('按分数亮格子、换颜色', () => {
    expect(meterSegments(null)).toEqual(['empty', 'empty', 'empty', 'empty'])
    expect(meterSegments({ score: 0 })).toEqual(['danger', 'empty', 'empty', 'empty'])
    expect(meterSegments({ score: 1 })).toEqual(['danger', 'empty', 'empty', 'empty'])
    expect(meterSegments({ score: 2 })).toEqual(['warning', 'warning', 'empty', 'empty'])
    expect(meterSegments({ score: 4 })).toEqual(['success', 'success', 'success', 'success'])
  })

  it('至少“中”才能提交，没有结果时不能提交', () => {
    expect(acceptable(null)).toBe(false)
    expect(acceptable({ score: 1 })).toBe(false)
    expect(acceptable({ score: 2 })).toBe(true)
  })
})
