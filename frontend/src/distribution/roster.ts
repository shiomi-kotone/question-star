import type { Invitee, InviteeStatus } from '@/api/roster'
import { formatDateTime } from '@/analysis/format'

/** 名单进度（DST-12）。 */
export const inviteeStatusLabels: Record<InviteeStatus, string> = {
  pending: '未打开',
  opened: '打开过',
  started: '填写中',
  finished: '已完成',
  revoked: '已停用',
}

export const outcomeLabels: Record<NonNullable<Invitee['outcome']>, string> = {
  submitted: '已提交',
  declined: '不同意参与',
  screened: '名额已满',
}

/** 还能提醒的人：没停用、没填完（和后端 InviteProgress.remindable 一致）。 */
export function remindable(invitee: Pick<Invitee, 'status'>): boolean {
  return invitee.status === 'pending' || invitee.status === 'opened' || invitee.status === 'started'
}

/** 个人链接：/f/投放码/个人码。 */
export function personalLink(origin: string, distributionCode: string, inviteCode: string): string {
  return `${origin}/f/${distributionCode}/${inviteCode}`
}

export const REMINDER_FIELDS = ['名字', '问卷', '链接', '截止'] as const

export const DEFAULT_REMINDER = '{名字}你好，问卷《{问卷}》还差你的一份，麻烦抽空填一下{截止}：{链接}\n这是只发给你的链接，请不要转给别人。'

export interface ReminderValues {
  name: string
  title: string
  link: string
  /** 截止时间（UTC），没设时为空。 */
  closesAt: string | null
}

/** 把模板里的 {名字}{问卷}{链接}{截止} 换成这个人的值；不认识的花括号原样留着。 */
export function fillReminder(template: string, values: ReminderValues): string {
  const deadline = values.closesAt ? `（${formatDateTime(values.closesAt)} 截止）` : ''
  const table: Record<string, string> = { 名字: values.name, 问卷: values.title, 链接: values.link, 截止: deadline }
  return template.replace(/\{([^{}]+)\}/g, (whole, key: string) => table[key] ?? whole)
}

/** 只认一看就是邮箱的联系方式；手机号之类的只能复制。 */
export function isEmail(contact: string | null | undefined): contact is string {
  return typeof contact === 'string' && /^[^\s@<>()"',;]+@[^\s@<>()"',;]+\.[^\s@<>()"',;]+$/.test(contact)
}

/** 在作者自己的邮件程序里打开一封写好的提醒（DST-14），系统不发信。 */
export function mailtoHref(to: string, subject: string, body: string): string {
  return `mailto:${to}?subject=${encodeURIComponent(subject)}&body=${encodeURIComponent(body)}`
}

/** 复制给表格或群聊用：每人一行“名字<Tab>个人链接”。 */
export function linkTable(invitees: Pick<Invitee, 'label' | 'code'>[], origin: string, distributionCode: string): string {
  return invitees.map((invitee) => `${invitee.label}\t${personalLink(origin, distributionCode, invitee.code)}`).join('\n')
}

/** 名单上的“上次提醒”。 */
export function reminderText(invitee: Pick<Invitee, 'reminders' | 'lastRemindedAt'>): string {
  if (invitee.reminders === 0 || !invitee.lastRemindedAt) return '没提醒过'
  return `提醒过 ${invitee.reminders} 次，上次 ${formatDateTime(invitee.lastRemindedAt)}`
}

/** 导入失败时服务端按行列出的问题。 */
export function importProblems(details: unknown): string[] {
  if (!Array.isArray(details)) return []
  return details.flatMap((detail) => {
    const entry = detail as { line?: unknown; message?: unknown }
    if (typeof entry.message !== 'string') return []
    return [typeof entry.line === 'number' && entry.line > 0 ? `第 ${entry.line} 行：${entry.message}` : entry.message]
  })
}
