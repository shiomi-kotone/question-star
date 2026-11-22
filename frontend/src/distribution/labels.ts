import type { Distribution, DistributionStatus } from '@/api/distributions'
import { formatDateTime } from '@/analysis/format'

/** 投放卡片上的状态标签，data-state 用来配色。 */
export const statusLabels: Record<DistributionStatus, string> = {
  open: '收集中',
  paused: '已暂停',
  not_started: '未开始',
  ended: '已截止',
  full: '已收满',
  not_published: '未发布',
}

/** 和 StatePill 共用配色的状态名。 */
export function statusTone(status: DistributionStatus): 'collecting' | 'paused' | 'ended' | 'draft' {
  if (status === 'open') return 'collecting'
  if (status === 'paused') return 'paused'
  if (status === 'not_started' || status === 'not_published') return 'draft'
  return 'ended'
}

/** “12 / 50”，没设上限时“12 / 不限”。 */
export function quotaText(collected: number, maxResponses: number | null): string {
  return `${collected} / ${maxResponses === null ? '不限' : maxResponses}`
}

export function scheduleText(opensAt: string | null, closesAt: string | null): string {
  if (!opensAt && !closesAt) return '随时可填'
  if (opensAt && closesAt) return `${formatDateTime(opensAt)} 至 ${formatDateTime(closesAt)}`
  return opensAt ? `${formatDateTime(opensAt)} 开始` : `${formatDateTime(closesAt)} 截止`
}

/** 状态是“暂停”时能恢复；其他开着的状态能暂停；关闭的投放两样都不行。 */
export function toggleAction(distribution: Pick<Distribution, 'state'>): 'pause' | 'resume' | null {
  if (distribution.state === 'open') return 'pause'
  if (distribution.state === 'paused') return 'resume'
  return null
}

/** UTC 的 ISO 时间 → datetime-local 输入框的本地时间值（到分钟）。 */
export function toLocalInput(iso: string | null): string {
  if (!iso) return ''
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return ''
  const pad = (part: number) => String(part).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`
}

/** datetime-local 的值按本地时区解释，转成 UTC 的 ISO 时间；空值为 null。 */
export function fromLocalInput(value: string): string | null {
  if (!value) return null
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? null : date.toISOString()
}

export interface SettingsForm {
  name: string
  opensAt: string
  closesAt: string
  maxResponses: string
  deviceLimit: boolean
  password: string
  clearPassword: boolean
}

export function settingsForm(distribution: Distribution): SettingsForm {
  return {
    name: distribution.name,
    opensAt: toLocalInput(distribution.opensAt),
    closesAt: toLocalInput(distribution.closesAt),
    maxResponses: distribution.maxResponses === null ? '' : String(distribution.maxResponses),
    deviceLimit: distribution.repeatLimit === 'device',
    password: '',
    clearPassword: false,
  }
}

/**
 * 表单 → PATCH 请求体，同时做提示性的检查（以后端校验为准）。返回错误文字或请求体。
 * 密码留空表示不改。
 */
export function settingsPatch(form: SettingsForm): { error: string } | { patch: Record<string, unknown> } {
  const name = form.name.trim()
  if (!name) return { error: '请填写链接名称。' }
  if ([...name].length > 100) return { error: '链接名称不能超过 100 个字。' }
  const opensAt = fromLocalInput(form.opensAt)
  const closesAt = fromLocalInput(form.closesAt)
  if (opensAt && closesAt && new Date(closesAt) <= new Date(opensAt)) return { error: '结束时间要晚于开始时间。' }
  let maxResponses: number | null = null
  if (form.maxResponses.trim()) {
    const value = Number(form.maxResponses)
    if (!Number.isInteger(value) || value < 1) return { error: '回收上限要是正整数，不限就留空。' }
    maxResponses = value
  }
  const patch: Record<string, unknown> = {
    name,
    opensAt,
    closesAt,
    maxResponses,
    repeatLimit: form.deviceLimit ? 'device' : 'none',
  }
  if (form.clearPassword) {
    patch.clearPassword = true
  } else if (form.password) {
    if ([...form.password].length < 4) return { error: '访问密码至少 4 个字。' }
    patch.password = form.password
  }
  return { patch }
}
