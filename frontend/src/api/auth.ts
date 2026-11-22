import { http } from './http'

/** 登录和账号（ACC-01、ACC-02、ACC-04）。会话令牌在 HttpOnly Cookie 里，页面脚本拿不到，也不需要拿。 */

export type Role = 'creator' | 'admin'

export interface Account {
  id: number
  username: string
  displayName: string
  role: Role
}

export interface AuthStatus {
  /** 本机用户还没设置密码：先初始化管理员账号，登录前建的问卷归它。 */
  setupRequired: boolean
  registrationOpen: boolean
}

export type PasswordLevel = 'weak' | 'medium' | 'strong' | 'very_strong'

/** 密码强度由后端 PasswordPolicy 判断（0～4 分，至少 2 分才能用），前端只显示。 */
export interface PasswordCheck {
  score: number
  level: PasswordLevel
  problems: string[]
}

export interface Credentials {
  username: string
  displayName?: string
  password: string
}

export interface ManagedUser {
  id: number
  username: string
  displayName: string
  role: Role
  disabled: boolean
  createdAt: string
  lastLoginAt: string | null
  /** 这个账号的问卷数（不含回收站）。管理员看不到问卷内容。 */
  surveys: number
}

export async function getAuthStatus() {
  return (await http.get<AuthStatus>('/auth/status')).data
}

export async function checkPasswordStrength(password: string, username: string) {
  return (await http.post<PasswordCheck>('/auth/password-strength', { password, username })).data
}

export async function setupAdmin(body: Credentials) {
  return (await http.post<Account>('/auth/setup', body)).data
}

export async function register(body: Credentials) {
  return (await http.post<Account>('/auth/register', body)).data
}

export async function login(username: string, password: string) {
  return (await http.post<Account>('/auth/login', { username, password })).data
}

export async function logout() {
  await http.post('/auth/logout')
}

export async function getAccount() {
  return (await http.get<Account>('/account')).data
}

export async function changePassword(oldPassword: string, newPassword: string) {
  await http.post('/account/password', { oldPassword, newPassword })
}

export async function listUsers() {
  return (await http.get<ManagedUser[]>('/admin/users')).data
}

export async function updateUser(id: number, patch: { role?: Role; disabled?: boolean }) {
  await http.patch(`/admin/users/${id}`, patch)
}
