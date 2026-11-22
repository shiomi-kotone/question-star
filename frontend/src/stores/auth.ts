import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { getAccount, getAuthStatus, logout as logoutRequest, type Account, type AuthStatus } from '@/api/auth'
import type { ApiError } from '@/api/http'

/**
 * 当前登录的账号（ACC-01）。路由守卫进工作区前调用 ensure()：拿到账号就放行，401 时去登录页或初始化页。
 * 权限以后端为准，这里的 isAdmin 只用来决定显不显示“用户管理”入口。
 */
export const useAuthStore = defineStore('auth', () => {
  const account = ref<Account | null>(null)
  const status = ref<AuthStatus | null>(null)
  const checked = ref(false)

  const isAdmin = computed(() => account.value?.role === 'admin')

  /** 第一次进工作区时问一次后端；之后用缓存，401 时由 http 拦截器调用 forget()。 */
  async function ensure(): Promise<Account | null> {
    if (checked.value) return account.value
    try {
      account.value = await getAccount()
    } catch (cause) {
      if ((cause as ApiError).code !== 'UNAUTHENTICATED') throw cause
      account.value = null
    }
    checked.value = true
    return account.value
  }

  async function loadStatus(): Promise<AuthStatus> {
    status.value = await getAuthStatus()
    return status.value
  }

  function signedIn(next: Account) {
    account.value = next
    checked.value = true
    if (status.value) status.value = { ...status.value, setupRequired: false }
  }

  /** 会话失效（401）或退出后清掉本地的账号。 */
  function forget() {
    account.value = null
    checked.value = true
  }

  async function signOut() {
    try {
      await logoutRequest()
    } finally {
      forget()
    }
  }

  return { account, status, isAdmin, ensure, loadStatus, signedIn, forget, signOut }
})
