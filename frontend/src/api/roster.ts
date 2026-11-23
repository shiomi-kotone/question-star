import { http } from './http'

/** 名单上一个人（DST-11、12）。匿名问卷的名单时间只到天，outcome 为空。 */
export interface Invitee {
  id: number
  label: string
  contact: string | null
  attributes: Record<string, string>
  /** 个人码，个人链接是 /f/投放码/个人码。 */
  code: string
  status: InviteeStatus
  openedAt: string | null
  startedAt: string | null
  finishedAt: string | null
  outcome: 'submitted' | 'declined' | 'screened' | null
  reminders: number
  lastRemindedAt: string | null
}

export type InviteeStatus = 'pending' | 'opened' | 'started' | 'finished' | 'revoked'

export interface Roster {
  distributionId: number
  distributionCode: string
  /** 当前发布版本是匿名问卷：名单只记填完没有。 */
  anonymous: boolean
  /** 问卷声明的 invite 来源隐藏字段，名单里同名的列会带进答卷。 */
  inviteFields: string[]
  summary: { total: number; pending: number; opened: number; started: number; finished: number; revoked: number }
  invitees: Invitee[]
}

export interface RosterImportResult {
  added: number
  /** 名单里已经有的名字，没有重复导入。 */
  skipped: string[]
  /** 问卷里没有同名 invite 隐藏字段的列：会保存，但不会带进答卷。 */
  unusedColumns: string[]
  roster: Roster
}

export async function getRoster(distributionId: number) {
  return (await http.get<Roster>(`/distributions/${distributionId}/invitees`)).data
}

/** 名单有问题时是 422 IMPORT_INVALID，details 里按行列出 {line, message}，整批不导入。 */
export async function importRosterText(distributionId: number, text: string) {
  return (await http.post<RosterImportResult>(`/distributions/${distributionId}/invitees/text`, { text })).data
}

export async function importRosterExcel(distributionId: number, file: File) {
  const body = new FormData()
  body.append('file', file)
  return (await http.post<RosterImportResult>(`/distributions/${distributionId}/invitees/excel`, body)).data
}

/** 记一次提醒（DST-14）。不发信，只记次数和时间；已经填完、停用的人跳过。 */
export async function markReminded(distributionId: number, ids: number[]) {
  return (await http.post<Roster>(`/distributions/${distributionId}/invitees/remind`, { ids })).data
}

export async function revokeInvitee(id: number) {
  return (await http.post<Invitee>(`/invitees/${id}/revoke`)).data
}

export async function restoreInvitee(id: number) {
  return (await http.post<Invitee>(`/invitees/${id}/restore`)).data
}

/** 换一个个人码，旧链接立刻失效。 */
export async function resetInviteeCode(id: number) {
  return (await http.post<Invitee>(`/invitees/${id}/reset-code`)).data
}

/** 只能删除还没开始填的人（否则 409 INVITE_IN_USE）。 */
export async function deleteInvitee(id: number) {
  await http.delete(`/invitees/${id}`)
}
