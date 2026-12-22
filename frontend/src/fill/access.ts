import type { FormStatus } from '@/api/fill'
import type { ApiError } from '@/api/http'
import { formatDateTime } from '@/analysis/format'

/** 填写端打不开时的提示（DST-04～06）。opensAt 是 UTC，按本地时区显示。 */
export function closedMessage(status: FormStatus | undefined, opensAt?: string | null): string {
  switch (status) {
    case 'paused':
      return '这份问卷暂停收集了，请稍后再来。'
    case 'ended':
      return '这份问卷已经结束收集，感谢关注。'
    case 'not_started':
      return opensAt ? `这份问卷将于 ${formatDateTime(opensAt)} 开始收集，请到时再来。` : '这份问卷还没有开始收集，请稍后再来。'
    case 'full':
      return '这份问卷已经收满了，感谢关注。'
    case 'invite_required':
      return '这份问卷只请名单里的人填写，请打开发给你的个人链接。如果链接打不开，请联系发放问卷的人。'
    case 'invite_used':
      return '你已经填过这份问卷了，感谢参与。'
    default:
      return '这份问卷还没有发布。'
  }
}

/** 配额已满（DST-10）时给填写者看的话，不说是哪一类人。 */
export const QUOTA_FULL_MESSAGE = '和你情况相同的填写者名额已经满了，这次不用再填，感谢你的参与。'

/** 页面上的问卷和会话绑定的版本不同，已经换成会话的那一版（MGT-06）。 */
export const VERSION_CHANGED_MESSAGE = '这份问卷的内容和刚才显示的不同，已经更新。请看一遍上面的说明，再继续填写。'

/** 开始作答失败时怎么处理：换成关闭页、回到密码页，或者在原地提示。 */
export type StartFailure =
  | { kind: 'closed'; message: string; status?: FormStatus }
  | { kind: 'password' }
  | { kind: 'retry'; message: string }

export function startFailure(error: ApiError): StartFailure {
  switch (error.code) {
    case 'ALREADY_SUBMITTED':
      return { kind: 'closed', message: '这台设备已经提交过这份问卷了，感谢参与。' }
    case 'QUOTA_FULL':
      return { kind: 'closed', message: QUOTA_FULL_MESSAGE }
    case 'PASSWORD_REQUIRED':
      return { kind: 'password' }
    case 'RATE_LIMITED':
      return { kind: 'retry', message: '操作太频繁了，请过几分钟再试。' }
    case 'FORM_CLOSED': {
      const detail = error.details?.[0] as { status?: FormStatus } | undefined
      return { kind: 'closed', message: closedMessage(detail?.status), status: detail?.status }
    }
    default:
      return { kind: 'retry', message: error.message }
  }
}

/** 密码验证失败的提示。 */
export function verifyFailure(error: ApiError): string {
  if (error.code === 'PASSWORD_WRONG') return '密码不对，请再试一次。'
  if (error.code === 'RATE_LIMITED') return '密码错误次数太多，请过一会儿再试。'
  return error.message
}

interface StoredPass {
  token: string
  expiresAt: string
}

function passKey(code: string) {
  return `wenqu.pass.${code}`
}

/** 通行令牌只放在 sessionStorage：关掉标签页就忘掉；读不到或已过期时返回 null。 */
export function loadPass(code: string, now: Date = new Date()): string | null {
  try {
    const raw = sessionStorage.getItem(passKey(code))
    if (!raw) return null
    const stored = JSON.parse(raw) as StoredPass
    if (typeof stored.token !== 'string' || !(new Date(stored.expiresAt).getTime() > now.getTime())) {
      sessionStorage.removeItem(passKey(code))
      return null
    }
    return stored.token
  } catch {
    return null
  }
}

export function savePass(code: string, token: string, expiresAt: string) {
  try {
    sessionStorage.setItem(passKey(code), JSON.stringify({ token, expiresAt } satisfies StoredPass))
  } catch {
    // 存不了时令牌只留在内存里，刷新后要重新输入密码。
  }
}

export function forgetPass(code: string) {
  try {
    sessionStorage.removeItem(passKey(code))
  } catch {
    // 同上。
  }
}

/**
 * 透明声明（FIL-17）：个人链接（DST-12）记了什么。由服务端按问卷的匿名设置给出，作者改不了这句话。
 * 公开链接返回空字符串。
 */
export function rosterDisclosure(roster: 'anonymous' | 'linked' | null | undefined): string {
  if (roster === 'anonymous') return '这是发给你的个人链接。发放人只能看到你填完没有，看不到哪一份答卷是你的，名单上的时间只记到天'
  if (roster === 'linked') return '这是发给你的个人链接，发放人能把你的答卷和名单上的你对应起来'
  return ''
}
