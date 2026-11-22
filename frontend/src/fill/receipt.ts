/**
 * 回执码（FIL-14、FIL-15）在前端用到的纯函数。服务端是唯一判定者，这里的检查只用于提示。
 */
import type { SurveyDefinition } from '@/protocol/survey'

export interface ReceiptPolicy {
  enabled: boolean
  allowWithdraw: boolean
  withdrawDays: number
}

export const DEFAULT_WITHDRAW_DAYS = 7

/** 和后端 ReceiptPolicy.of 相同：settings.receipt 存在且 enabled 不为 false 时启用。 */
export function receiptPolicy(definition: SurveyDefinition | null | undefined): ReceiptPolicy {
  const receipt = definition?.settings?.receipt
  if (!receipt || receipt.enabled === false) return { enabled: false, allowWithdraw: false, withdrawDays: 0 }
  return {
    enabled: true,
    allowWithdraw: receipt.allowWithdraw !== false,
    withdrawDays: typeof receipt.withdrawDays === 'number' ? Math.max(0, Math.floor(receipt.withdrawDays)) : DEFAULT_WITHDRAW_DAYS,
  }
}

const SEPARATORS = /[\s\-－—–·]/g

/**
 * 把输入整理成 `词-词-词-数字`，只检查形状（六个汉字加两位数字），不检查词表，
 * 词表只在后端。形状不对时返回 null，用于在提交前给出提示。
 */
export function tidyReceipt(input: string): string | null {
  const compact = input
    .replace(SEPARATORS, '')
    .replace(/[０-９]/g, (digit) => String.fromCharCode(digit.charCodeAt(0) - 0xfee0))
  const match = /^(\p{Script=Han}{2})(\p{Script=Han}{2})(\p{Script=Han}{2})(\d{2})$/u.exec(compact)
  return match ? `${match[1]}-${match[2]}-${match[3]}-${match[4]}` : null
}

/** 完成页和弹窗上展示用：分隔符两侧留空，抄写时更容易分清。 */
export function displayReceipt(code: string): string {
  return code.split('-').join(' - ')
}

/** 透明声明（FIL-17）里关于回执码的一行，由实际设置生成。 */
export function receiptDisclosure(policy: ReceiptPolicy): string | null {
  if (!policy.enabled) return null
  const withdraw = policy.allowWithdraw ? `，并在提交后 ${policy.withdrawDays} 天内撤回答卷` : ''
  return `提交后你会得到一个回执码，凭它可以确认答卷已收到${withdraw}。服务端只保存它的哈希，不能用它找到你。`
}

/** 完成页上回执码下方的说明。 */
export function receiptDoneNote(policy: ReceiptPolicy): string {
  const withdraw = policy.allowWithdraw ? `，并在 ${policy.withdrawDays} 天内撤回` : ''
  return `凭回执码可以确认答卷已收到${withdraw}。服务端只保存它的哈希，我们不会再显示它，请截图或抄下来。`
}

export type ReceiptStatus = 'in_progress' | 'received' | 'withdrawn' | 'closed'

export const STATUS_LABEL: Record<ReceiptStatus, string> = {
  in_progress: '作答中',
  received: '已收到',
  withdrawn: '已撤回',
  closed: '已结束',
}

/** 本地时间，精确到分钟，例如“2026 年 11 月 23 日 10:05”。 */
export function formatMoment(iso: string | null | undefined): string {
  if (!iso) return ''
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return ''
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${date.getFullYear()} 年 ${date.getMonth() + 1} 月 ${date.getDate()} 日 ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

/** 本机保存的回执码，键为 wenqu.receipt.<投放短码>。存储不可用时静默失败。 */
export function receiptKey(formCode: string): string {
  return `wenqu.receipt.${formCode}`
}

export function loadReceipt(formCode: string): string | null {
  try {
    return localStorage.getItem(receiptKey(formCode))
  } catch {
    return null
  }
}

export function saveReceipt(formCode: string, code: string) {
  try {
    localStorage.setItem(receiptKey(formCode), code)
  } catch {
    // 存不下时只是换设备后需要手抄。
  }
}

export function forgetReceipt(formCode: string) {
  try {
    localStorage.removeItem(receiptKey(formCode))
  } catch {
    // 同上。
  }
}
