import type { Account, AuthStatus } from '@/api/auth'

/**
 * 路由守卫的判断（ACC-01、ACC-02），不依赖组件和请求，便于单独测试。
 * 工作区（/app 开头）要登录；登录页、初始化页登录后再进就回工作区；管理员页只给管理员。
 */

export type Destination = { kind: 'allow' } | { kind: 'redirect'; path: string; query?: Record<string, string> }

export interface GuardInput {
  path: string
  fullPath: string
  requiresAuth: boolean
  requiresAdmin: boolean
  /** 登录页和初始化页：已登录时没有必要再进。 */
  guestOnly: boolean
  account: Account | null
  status: AuthStatus | null
}

/** 登录后跳回的地址只认站内的工作区路径，防止被带到外站。 */
export function safeNext(next: unknown): string {
  return typeof next === 'string' && next.startsWith('/app') && !next.startsWith('//') ? next : '/app'
}

export function decide(input: GuardInput): Destination {
  if (input.guestOnly) {
    return input.account ? { kind: 'redirect', path: '/app' } : { kind: 'allow' }
  }
  if (!input.requiresAuth) return { kind: 'allow' }
  if (!input.account) {
    if (input.status?.setupRequired) return { kind: 'redirect', path: '/setup' }
    return { kind: 'redirect', path: '/login', query: { next: input.fullPath } }
  }
  if (input.requiresAdmin && input.account.role !== 'admin') return { kind: 'redirect', path: '/app' }
  return { kind: 'allow' }
}

/** 角色的中文名。 */
export const ROLE_LABELS: Record<Account['role'], string> = { creator: '创建者', admin: '管理员' }
